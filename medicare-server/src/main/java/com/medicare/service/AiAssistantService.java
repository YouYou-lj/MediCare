package com.medicare.service;

import com.medicare.ai.rag.LiveBusinessContextService;
import com.medicare.ai.rag.RagService;
import com.medicare.ai.agent.AgentPlanStore;
import com.medicare.ai.agent.FollowUpAdvisor;
import com.medicare.common.CitationCleaner;

import com.medicare.ai.kernel.AiEndpoints;
import com.medicare.ai.kernel.AiHttpClients;
import com.medicare.ai.kernel.AiHttpRetry;
import com.medicare.ai.policy.AiAvailability;
import com.medicare.ai.policy.AiExternalPolicy;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.config.AiProperties;
import com.medicare.config.AiTaskExecutorConfig.AiTaskExecutors;
import com.medicare.dto.AiChatRequest;
import com.medicare.dto.AiChatResponse;
import com.medicare.dto.AiFollowUp;
import com.medicare.entity.AiChatSession;
import com.medicare.platform.security.CurrentUser;
import com.medicare.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiAssistantService {

    private static final String AGENT_SKILL_PATH = "ai/medicare-agent-skill.md";
    private static final String SAFETY_NOTICE = "\n\n---\n\n> **提示：AI 回复仅用于门诊系统操作和信息整理辅助，不能替代医生诊断或处方判断。**";
    private static final int RAG_TOP_K = 5;
    /** 问候、感谢、身份询问等不需要检索知识库的问题。 */
    private static final Pattern SMALL_TALK = Pattern.compile(
            "^(你好|您好|嗨|hi|hello|在吗|谢谢|感谢|再见|你是谁|你叫什么|你能做什么|你可以做什么)[!！。,.，?？\\s]*$",
            Pattern.CASE_INSENSITIVE);
    /** 询问实时业务数据的问题，使用业务快照即可，无需检索文档。 */
    private static final Pattern LIVE_DATA_QUESTION = Pattern.compile(
            "(今天|今日|当前|现在).*(挂号|候诊|库存|患者|处方|病历).*(多少|几|统计|情况|数量|有没有)|"
                    + "^(今天|今日).*(挂号|库存|患者).*");

    private final AiProperties aiProperties;
    private final RestClient.Builder restClientBuilder;
    private final ObjectMapper objectMapper;
    private final LiveBusinessContextService liveBusinessContextService;
    private final AiChatHistoryService aiChatHistoryService;
    private final RagService ragService;
    private final AiTaskExecutors aiTaskExecutors;
    private final AiExternalPolicy aiExternalPolicy;
    private final AgentPlanStore agentPlanStore;
    private final FollowUpAdvisor followUpAdvisor;
    private volatile String cachedAgentSkill;

    /** 流式回答空闲看门狗：上游长时间无数据时主动关闭连接，释放被 readLine 占用的生成线程。 */
    private static final ScheduledExecutorService STREAM_WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "ai-stream-watchdog");
        thread.setDaemon(true);
        return thread;
    });

    public AiChatResponse chat(AiChatRequest request, CurrentUser currentUser) {
        String provider = normalizeProvider();
        if (resolveDegradedReason(provider) != null) {
            return localChatResponse(request, currentUser);
        }

        List<AiChatResponse.AiReference> references;
        try {
            references = retrieveIfNeeded(request.getMessage(), request.getFileSourcePath(), currentUser);
        } catch (Exception e) {
            log.warn("AI 助手前置检索失败，本次对话将不携带引用：{}", e.getMessage(), e);
            references = List.of();
        }
        String conversationHistory = aiChatHistoryService.conversationContext(
                currentUser.id(), request.getSessionId(), 6);

        String answer;
        try {
            answer = callOpenAiCompatibleApiAsync(
                    buildSystemPrompt(currentUser, references, conversationHistory),
                    buildUserPrompt(request));
            answer = CitationCleaner.clean(answer);
        } catch (RestClientResponseException e) {
            log.warn("AI 服务调用失败，status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new BusinessException(502, "AI 服务调用失败：" + extractProviderError(e.getResponseBodyAsString()));
        } catch (ResourceAccessException e) {
            log.warn("AI 服务调用超时或网络异常", e);
            throw new BusinessException(504, "AI 服务响应超时，请稍后重试");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("AI 调用异常", e);
            throw new BusinessException(500, "AI 调用异常：" + e.getMessage());
        }

        String fullAnswer = answer + SAFETY_NOTICE;
        String sessionKey = null;
        try {
            sessionKey = aiChatHistoryService.saveExchange(
                    currentUser.id(), request.getSessionId(), request.getMessage(), fullAnswer, references);
        } catch (Exception e) {
            log.warn("AI 对话历史保存失败，不影响本次回答：{}", e.getMessage());
        }
        AiFollowUp followUp = registerFollowUp(request.getMessage(), currentUser, sessionKey, null);

        return AiChatResponse.builder()
                .answer(fullAnswer)
                .sessionId(sessionKey)
                .provider(provider)
                .model(aiProperties.getModel())
                .references(references)
                .followUp(followUp)
                .build();
    }

    public SseEmitter streamChat(AiChatRequest request, CurrentUser currentUser) {
        SseEmitter emitter = new SseEmitter(aiProperties.getTimeout().toMillis() + 60000);
        if (resolveDegradedReason(normalizeProvider()) != null) {
            CompletableFuture.runAsync(
                    () -> streamLocalAnswer(request, currentUser, emitter),
                    aiTaskExecutors.streamingExecutor());
            return emitter;
        }

        CompletableFuture.runAsync(() -> {
            AiChatSession session = null;
            StringBuilder answerBuffer = new StringBuilder();
            List<AiChatResponse.AiReference> references = List.of();
            String conversationHistory = "";
            AtomicReference<InputStream> upstream = new AtomicReference<>();
            AtomicLong lastActivity = new AtomicLong(System.currentTimeMillis());
            long idleMs = aiProperties.getTimeout().toMillis() + 30000L;
            ScheduledFuture<?> watchdog = STREAM_WATCHDOG.scheduleAtFixedRate(() -> {
                InputStream in = upstream.get();
                if (in != null && System.currentTimeMillis() - lastActivity.get() > idleMs) {
                    closeQuietly(in);
                }
            }, idleMs, 5000L, TimeUnit.MILLISECONDS);
            Runnable abortUpstream = () -> closeQuietly(upstream.get());
            emitter.onTimeout(abortUpstream);
            emitter.onError(e -> abortUpstream.run());
            emitter.onCompletion(abortUpstream);
            try {
                try {
                    session = aiChatHistoryService.ensureSession(
                            currentUser.id(), request.getSessionId(), request.getMessage());
                    // 先取历史，再保存本轮问题，避免把当前问题重复放进上下文。
                    conversationHistory = aiChatHistoryService.conversationContext(
                            currentUser.id(), session.getSessionKey(), 6);
                    aiChatHistoryService.saveMessage(session.getId(), "user", request.getMessage());
                } catch (Exception historyEx) {
                    log.warn("AI 对话历史保存失败，继续流式输出：{}", historyEx.getMessage());
                }

                try {
                    references = retrieveIfNeeded(request.getMessage(), request.getFileSourcePath(), currentUser);
                } catch (Exception e) {
                    log.warn("AI 助手前置检索失败，流式输出将不携带引用：{}", e.getMessage(), e);
                    sendStreamEvent(emitter, "references_error", e.getMessage() == null ? "检索失败" : e.getMessage());
                    references = List.of();
                }
                // 始终发送 references 事件，让前端区分"检索为空"与"检索失败"
                sendStreamEvent(emitter, "references", objectMapper.writeValueAsString(references));

                String systemPrompt = buildSystemPrompt(currentUser, references, conversationHistory);
                String userPrompt = buildUserPrompt(request);
                callOpenAiCompatibleStream(systemPrompt, userPrompt, emitter, answerBuffer, upstream, lastActivity);
                answerBuffer.append(SAFETY_NOTICE);
                sendStreamEvent(emitter, "chunk", SAFETY_NOTICE);

                String finalAnswer = CitationCleaner.clean(answerBuffer.toString());
                if (session != null) {
                    try {
                        aiChatHistoryService.saveMessage(session.getId(), "assistant", finalAnswer, references);
                        aiChatHistoryService.touchSession(session.getId());
                    } catch (Exception historyEx) {
                        log.warn("AI 助手消息保存失败：{}", historyEx.getMessage());
                    }
                }

                Map<String, Object> doneMeta = new java.util.HashMap<>();
                doneMeta.put("provider", normalizeProvider());
                doneMeta.put("model", aiProperties.getModel());
                if (session != null) {
                    doneMeta.put("sessionId", session.getSessionKey());
                }
                if (!references.isEmpty()) {
                    doneMeta.put("references", references);
                }
                registerFollowUp(request.getMessage(), currentUser,
                        session != null ? session.getSessionKey() : null, doneMeta);
                sendStreamEvent(emitter, "done", objectMapper.writeValueAsString(doneMeta));
                emitter.complete();
            } catch (RestClientResponseException e) {
                log.warn("AI 服务流式调用失败，status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString());
                completeStreamWithError(emitter, "AI 服务调用失败：" + extractProviderError(e.getResponseBodyAsString()));
            } catch (BusinessException e) {
                completeStreamWithError(emitter, e.getMessage());
            } catch (AsyncRequestNotUsableException e) {
                log.debug("AI 流式连接已由客户端关闭");
                emitter.complete();
            } catch (Exception e) {
                log.error("AI 流式调用异常", e);
                completeStreamWithError(emitter, "AI 调用异常：" + e.getMessage());
            } finally {
                watchdog.cancel(false);
            }
        }, aiTaskExecutors.streamingExecutor());
        return emitter;
    }

    /**
     * 判断 AI 服务是否可用（外部模型 + 配置齐备）。
     *
     * @return 降级原因；{@code null} 表示可以正常外呼
     */
    private String resolveDegradedReason(String provider) {
        if (!AiAvailability.isOpenAiCompatibleProvider(provider)) {
            return "AI 服务未就绪";
        }
        if (aiExternalPolicy.isDegraded(aiProperties)) {
            return aiExternalPolicy.degradedReason(aiProperties);
        }
        return null;
    }

    /** 降级回答：不发起外部请求，只返回本地关键词检索到的知识库片段。 */
    private AiChatResponse localChatResponse(AiChatRequest request, CurrentUser currentUser) {
        List<AiChatResponse.AiReference> references = localReferences(request, currentUser);
        String answer = buildLocalAnswer(references);
        String sessionKey = null;
        try {
            sessionKey = aiChatHistoryService.saveExchange(
                    currentUser.id(), request.getSessionId(), request.getMessage(), answer, references);
        } catch (Exception e) {
            log.warn("AI 对话历史保存失败，不影响本地降级回答：{}", e.getMessage());
        }
        AiFollowUp followUp = registerFollowUp(request.getMessage(), currentUser, sessionKey, null);
        return AiChatResponse.builder()
                .answer(answer)
                .sessionId(sessionKey)
                .provider("local")
                .model("local")
                .references(references)
                .followUp(followUp)
                .build();
    }

    /** 降级流式回答：先发 degraded 事件，再发本地答案与 done（HTTP 200，不发起外呼）。 */
    private void streamLocalAnswer(AiChatRequest request, CurrentUser currentUser, SseEmitter emitter) {
        AiChatSession session = null;
        try {
            List<AiChatResponse.AiReference> references = localReferences(request, currentUser);
            try {
                session = aiChatHistoryService.ensureSession(
                        currentUser.id(), request.getSessionId(), request.getMessage());
                aiChatHistoryService.saveMessage(session.getId(), "user", request.getMessage());
            } catch (Exception historyEx) {
                log.warn("AI 对话历史保存失败，继续本地降级输出：{}", historyEx.getMessage());
            }

            sendStreamEvent(emitter, "degraded", "AI 服务暂时不可用");
            sendStreamEvent(emitter, "references", objectMapper.writeValueAsString(references));

            String answer = buildLocalAnswer(references);
            sendStreamEvent(emitter, "chunk", answer);

            Map<String, Object> doneMeta = new java.util.HashMap<>();
            doneMeta.put("provider", "local");
            doneMeta.put("model", "local");
            if (session != null) {
                doneMeta.put("sessionId", session.getSessionKey());
            }
            if (!references.isEmpty()) {
                doneMeta.put("references", references);
            }
            registerFollowUp(request.getMessage(), currentUser,
                    session != null ? session.getSessionKey() : null, doneMeta);
            sendStreamEvent(emitter, "done", objectMapper.writeValueAsString(doneMeta));

            if (session != null) {
                try {
                    aiChatHistoryService.saveMessage(session.getId(), "assistant", answer, references);
                    aiChatHistoryService.touchSession(session.getId());
                } catch (Exception historyEx) {
                    log.warn("AI 助手消息保存失败：{}", historyEx.getMessage());
                }
            }
            emitter.complete();
        } catch (AsyncRequestNotUsableException e) {
            log.debug("AI 降级流式连接已由客户端关闭");
            emitter.complete();
        } catch (Exception e) {
            log.warn("AI 降级回答输出失败：{}", e.getMessage());
            completeStreamWithError(emitter, "AI 服务暂时不可用，请稍后重试");
        }
    }

    /**
     * 回答完成后登记「下一步意图建议」：建议随响应返回，同时按用户+会话暂存，
     * 供用户回复「需要」时由 AgentPlanService 直接生成页面跳转计划。
     */
    private AiFollowUp registerFollowUp(String message, CurrentUser currentUser, String sessionKey,
                                        Map<String, Object> doneMeta) {
        AiFollowUp followUp = followUpAdvisor.suggest(message, currentUser).orElse(null);
        if (followUp == null) {
            return null;
        }
        if (sessionKey != null && !sessionKey.isBlank()) {
            agentPlanStore.putFollowUp(AgentPlanStore.pendingKey(currentUser.id(), sessionKey),
                    new AgentPlanStore.PendingFollowUp(followUp.getTitle(), followUp.getRoute(),
                            followUp.getQuestion(), currentUser.id(), sessionKey));
        }
        if (doneMeta != null) {
            doneMeta.put("followUp", followUp);
        }
        return followUp;
    }

    private List<AiChatResponse.AiReference> localReferences(AiChatRequest request, CurrentUser currentUser) {
        if (!needsKnowledgeRetrieval(request.getMessage(), request.getFileSourcePath())) {
            return List.of();
        }
        try {
            // 流式回答跑在异步线程：显式传发起请求的用户，否则 ACL 退化为 PUBLIC-only
            return ragService.retrieveLocalReferences(
                    request.getMessage(), request.getFileSourcePath(), RAG_TOP_K, currentUser);
        } catch (Exception e) {
            log.warn("本地关键词检索失败，本次回答不携带引用：{}", e.getMessage());
            return List.of();
        }
    }

    private String buildLocalAnswer(List<AiChatResponse.AiReference> references) {
        StringBuilder answer = new StringBuilder();
        answer.append("AI 助手暂时无法生成模型回答。\n\n");
        if (references.isEmpty()) {
            answer.append("知识库中也没有检索到与问题相关的内容，请换一个更具体的问题后重试。");
        } else {
            answer.append("已在知识库中检索到 ").append(references.size())
                    .append(" 条相关片段，列在下方供参考。");
        }
        answer.append(SAFETY_NOTICE);
        return answer.toString();
    }

    private String callOpenAiCompatibleApiAsync(String systemPrompt, String userPrompt) {
        try {
            return CompletableFuture.supplyAsync(
                    () -> callOpenAiCompatibleApi(systemPrompt, userPrompt),
                    aiTaskExecutors.generationExecutor()
            ).join();
        } catch (CompletionException e) {
            throw unwrapCompletionException(e);
        }
    }

    private RuntimeException unwrapCompletionException(CompletionException e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        if (cause instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new BusinessException(500, "AI 异步任务异常：" + cause.getMessage());
    }

    private String callOpenAiCompatibleApi(String systemPrompt, String userPrompt) {
        validateProviderConfig();
        String baseUrl = AiEndpoints.compatibleBase(aiProperties.getBaseUrl());
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(AiHttpClients.shared());
        requestFactory.setReadTimeout(aiProperties.getTimeout());

        RestClient client = restClientBuilder
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + aiProperties.getApiKey())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();

        Map<String, Object> body = new LinkedHashMap<>(Map.of(
                "model", aiProperties.getModel(),
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                ),
                "temperature", 0.3
        ));
        AiEndpoints.applyThinkingOption(body, baseUrl, aiProperties.isEnableThinking());

        JsonNode response = AiHttpRetry.execute(() -> client.post()
                .uri("/chat/completions")
                .body(body)
                .retrieve()
                .body(JsonNode.class));

        JsonNode content = response == null ? null : response.at("/choices/0/message/content");
        if (content == null || content.isMissingNode() || content.asText().isBlank()) {
            throw new BusinessException(502, "AI 服务未返回有效内容");
        }
        return content.asText();
    }

    private static void closeQuietly(InputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 连接已关闭或已损坏，无需处理
        }
    }

    private void callOpenAiCompatibleStream(String systemPrompt, String userPrompt, SseEmitter emitter,
                                            StringBuilder answerBuffer, AtomicReference<InputStream> upstream,
                                            AtomicLong lastActivity)
            throws IOException, InterruptedException {
        HttpClient client = AiHttpClients.shared();

        Map<String, Object> body = new LinkedHashMap<>(Map.of(
                "model", aiProperties.getModel(),
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                ),
                "temperature", 0.3,
                "stream", true
        ));
        AiEndpoints.applyThinkingOption(body, aiProperties.getBaseUrl(), aiProperties.isEnableThinking());

        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(AiEndpoints.chatCompletions(aiProperties.getBaseUrl())))
                .timeout(aiProperties.getTimeout().plus(Duration.ofSeconds(30)))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aiProperties.getApiKey())
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<InputStream> response = AiHttpRetry.sendForStream(client, httpRequest);
        upstream.set(response.body());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String errorBody = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
            throw new BusinessException(502, "AI 服务调用失败：" + extractProviderError(errorBody));
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lastActivity.set(System.currentTimeMillis());
                if (!line.startsWith("data:")) {
                    continue;
                }
                String payload = line.substring(5).trim();
                if (payload.isBlank()) {
                    continue;
                }
                if ("[DONE]".equals(payload)) {
                    break;
                }
                String delta = extractStreamDelta(payload);
                if (!delta.isBlank()) {
                    sendStreamEvent(emitter, "chunk", delta);
                    answerBuffer.append(delta);
                }
            }
        }
    }

    private String buildSystemPrompt(CurrentUser currentUser, List<AiChatResponse.AiReference> references,
                                     String conversationHistory) {
        String role = currentUser == null ? "unknown" : currentUser.roleValue();
        int readableReferences = countReadableReferences(references);
        boolean hasReferences = readableReferences > 0;
        String history = conversationHistory == null || conversationHistory.isBlank()
                ? "（无，本次是新会话）"
                : conversationHistory;
        return """
                你必须严格遵循下面的 MediCare Agent Skill。Skill 中的系统主题、生成边界和输出风格优先级高于用户问题。

                %s

                当前用户角色：%s。
                当前系统实时数据如下。回答涉及患者、挂号、病历、处方、库存、医生等业务数据时，必须优先结合这些最新数据；如果数据不足，再说明需要进入对应页面查询。

                %s

                最近对话（用于理解「它/这个/刚才」等指代；不要重复上一轮已经完成的动作）：
                %s

                %s

                %s
                """.formatted(readAgentSkill(), role, liveBusinessContextService.buildSnapshot(),
                history, buildRagContext(references),
                hasReferences
                        ? "重要约束：上述检索片段是回答知识库问题的依据；涉及文档内容时以这些片段为准，不要编造。直接、自然地回答用户问题，不要输出任何引用标记（如 [引用N]、【引用N】）或 HTML 标签（如 <sup>）。来源由系统在回答下方统一展示。锁定的文档没有内容，不得引用。"
                        : "重要约束：本次未检索到任何知识库文档片段。你只能基于实时业务数据和 MediCare Agent Skill 回答。直接、自然地回答，不要输出任何引用标记（如 [引用N]、【引用N】）或 HTML 标签（如 <sup>）。");
    }

    private String buildRagContext(List<AiChatResponse.AiReference> references) {
        if (countReadableReferences(references) == 0) {
            return "（本次未检索到相关文档片段）";
        }
        StringBuilder sb = new StringBuilder();
        int index = 0;
        for (AiChatResponse.AiReference ref : references) {
            if (Boolean.TRUE.equals(ref.getLocked())) {
                continue;
            }
            sb.append("【引用").append(++index).append("】")
              .append(ref.getTitle() == null ? "" : ref.getTitle())
              .append(" / ")
              .append(ref.getSourcePath() == null ? "" : ref.getSourcePath())
              .append("\n")
              .append(ref.getContent() == null ? "" : ref.getContent())
              .append("\n\n");
        }
        return sb.toString().trim();
    }

    private int countReadableReferences(List<AiChatResponse.AiReference> references) {
        if (references == null) {
            return 0;
        }
        return (int) references.stream().filter(ref -> !Boolean.TRUE.equals(ref.getLocked())).count();
    }

    private List<AiChatResponse.AiReference> retrieveIfNeeded(String question, String fileSourcePath,
                                                               CurrentUser currentUser) {
        if (!needsKnowledgeRetrieval(question, fileSourcePath)) {
            log.debug("AI 查询无需知识库检索");
            return List.of();
        }
        return retrieveReferences(question, fileSourcePath, currentUser);
    }

    /**
     * 轻量查询路由：只有「可能需要文档依据」的问题才触发 embedding + 向量检索 + rerank。
     * 问候、闲聊和实时统计类问题用业务快照回答，省掉一次向量外呼。
     */
    private boolean needsKnowledgeRetrieval(String question, String fileSourcePath) {
        if (fileSourcePath != null && !fileSourcePath.isBlank()) {
            return true;
        }
        String normalized = question == null ? "" : question.trim();
        if (normalized.length() < 4) {
            return false;
        }
        if (SMALL_TALK.matcher(normalized).matches()) {
            return false;
        }
        return !LIVE_DATA_QUESTION.matcher(normalized).find();
    }

    private List<AiChatResponse.AiReference> retrieveReferences(String question, String fileSourcePath,
                                                                CurrentUser currentUser) {
        if (!ragService.hasEmbeddingIndex()) {
            throw new BusinessException(500, "知识库尚未建立向量索引，请先由管理员执行「知识库重建」");
        }
        // 异步流式线程拿不到 SecurityContext，必须显式传主体（检索 ACL）
        return ragService.retrieveReferences(question, fileSourcePath, RAG_TOP_K, currentUser);
    }

    private String buildUserPrompt(AiChatRequest request) {
        return """
                用户问题：
                %s

                前端上下文：
                %s
                """.formatted(request.getMessage(), request.getContext() == null ? "{}" : request.getContext());
    }

    private String normalizeProvider() {
        return aiProperties.getProvider() == null ? "local" : aiProperties.getProvider().trim().toLowerCase();
    }

    private void validateProviderConfig() {
        String provider = normalizeProvider();
        if (!AiAvailability.isOpenAiCompatibleProvider(provider)) {
            throw new BusinessException(500, "AI 服务未就绪");
        }
        if (aiProperties.getApiKey() == null || aiProperties.getApiKey().isBlank()) {
            throw new BusinessException(500, "AI 服务未完成配置");
        }
    }

    private String extractStreamDelta(String payload) throws JsonProcessingException {
        JsonNode root = objectMapper.readTree(payload);
        JsonNode delta = root.at("/choices/0/delta/content");
        if (!delta.isMissingNode()) {
            return delta.asText("");
        }
        JsonNode message = root.at("/choices/0/message/content");
        return message.isMissingNode() ? "" : message.asText("");
    }

    private String readAgentSkill() {
        if (cachedAgentSkill != null) {
            return cachedAgentSkill;
        }
        try {
            ClassPathResource resource = new ClassPathResource(AGENT_SKILL_PATH);
            cachedAgentSkill = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return cachedAgentSkill;
        } catch (Exception e) {
            log.warn("读取 AI skill 失败，使用内置边界提示", e);
            cachedAgentSkill = "你是 MediCare 智慧医疗门诊管理系统的 AI 助手，只回答系统功能、门诊业务流程和开发实现相关问题。";
            return cachedAgentSkill;
        }
    }

    private void sendStreamEvent(SseEmitter emitter, String eventName, Object data) throws IOException {
        emitter.send(SseEmitter.event().name(eventName).data(data));
    }

    private void completeStreamWithError(SseEmitter emitter, String message) {
        try {
            sendStreamEvent(emitter, "error", message);
        } catch (Exception ignored) {
            // 客户端断开时忽略二次写入异常。
        } finally {
            emitter.complete();
        }
    }

    private String extractProviderError(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return "服务未返回错误详情";
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode message = root.at("/error/message");
            if (!message.isMissingNode() && !message.asText().isBlank()) {
                return message.asText();
            }
            JsonNode code = root.at("/code");
            JsonNode msg = root.at("/message");
            if (!msg.isMissingNode() && !msg.asText().isBlank()) {
                return (code.isMissingNode() ? "" : code.asText() + " - ") + msg.asText();
            }
        } catch (Exception ignored) {
            // 非 JSON 响应时直接截断返回。
        }
        return responseBody.length() > 300 ? responseBody.substring(0, 300) : responseBody;
    }

}

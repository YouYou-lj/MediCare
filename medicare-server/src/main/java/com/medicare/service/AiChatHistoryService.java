package com.medicare.service;

import com.medicare.ai.rag.RagService;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.dto.AiChatResponse;
import com.medicare.dto.ChatMessageResponse;
import com.medicare.dto.ChatSessionResponse;
import com.medicare.entity.AiChatMessage;
import com.medicare.entity.AiChatSession;
import com.medicare.exception.BusinessException;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.repository.AiChatMessageRepository;
import com.medicare.repository.AiChatSessionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 对话历史服务：会话管理、消息持久化、历史查询
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiChatHistoryService {

    private static final int TITLE_MAX_LENGTH = 50;
    /** UTF-8 字节上限，留出 TEXT 列 64KB 的余量。 */
    private static final int CONTENT_MAX_BYTES = 60000;
    private static final TypeReference<List<AiChatResponse.AiReference>> REFERENCE_LIST_TYPE = new TypeReference<>() {
    };
    private static final Pattern CITATION_PATTERN = Pattern.compile("\\[引用(\\d+)]");

    private final AiChatSessionRepository sessionRepository;
    private final AiChatMessageRepository messageRepository;
    private final ObjectMapper objectMapper;
    private final RagService ragService;
    private final CurrentUserProvider currentUserProvider;

    /**
     * 确保会话存在。如果 sessionKey 为空则新建；如果已存在则复用并可选更新标题。
     *
     * @return 会话实体
     */
    @Transactional
    public AiChatSession ensureSession(Long userId, String sessionKey, String titleHint) {
        if (userId == null) {
            throw new BusinessException(401, "用户未登录，无法保存对话历史");
        }

        String key = StringUtils.hasText(sessionKey) ? sessionKey.trim() : generateSessionKey();
        if (key.length() > 64) {
            key = generateSessionKey();
        }
        Optional<AiChatSession> optional = sessionRepository.findByUserIdAndSessionKey(userId, key);

        if (optional.isPresent()) {
            AiChatSession session = optional.get();
            if (!StringUtils.hasText(session.getTitle()) && StringUtils.hasText(titleHint)) {
                session.setTitle(truncateTitle(titleHint));
                sessionRepository.save(session);
            }
            return session;
        }

        // session_key 全局唯一：如果前端带来的 key 属于其他账号，重新生成，避免唯一键冲突/串号。
        if (sessionRepository.findBySessionKey(key).isPresent()) {
            key = generateSessionKey();
        }
        AiChatSession session = new AiChatSession();
        session.setSessionKey(key);
        session.setUserId(userId);
        session.setTitle(StringUtils.hasText(titleHint) ? truncateTitle(titleHint) : "新会话");
        return sessionRepository.save(session);
    }

    @Transactional
    public String saveExchange(Long userId, String sessionKey, String userMessage, String assistantMessage,
                               List<AiChatResponse.AiReference> references) {
        AiChatSession session = ensureSession(userId, sessionKey, userMessage);
        saveMessage(session.getId(), "user", userMessage);
        saveMessage(session.getId(), "assistant", assistantMessage, references);
        sessionRepository.touchUpdateTime(session.getId());
        return session.getSessionKey();
    }

    @Transactional
    public void saveMessage(Long sessionId, String role, String content) {
        saveMessage(sessionId, role, content, List.of());
    }

    @Transactional
    public void saveMessage(Long sessionId, String role, String content, List<AiChatResponse.AiReference> references) {
        if (sessionId == null || !StringUtils.hasText(content)) {
            return;
        }
        AiChatMessage message = new AiChatMessage();
        message.setSessionId(sessionId);
        message.setRole(role);
        message.setContent(truncateContent(content));
        message.setReferencesJson(serializeReferences(references));
        messageRepository.save(message);
    }

    /**
     * 给已有会话追加一条 assistant 消息；会话不属于用户时静默忽略，避免把结果写到他人历史。
     */
    @Transactional
    public void appendAssistant(Long userId, String sessionKey, String content) {
        if (userId == null || !StringUtils.hasText(sessionKey) || !StringUtils.hasText(content)) {
            return;
        }
        sessionRepository.findByUserIdAndSessionKey(userId, sessionKey.trim()).ifPresent(session -> {
            saveMessage(session.getId(), "assistant", content);
            sessionRepository.touchUpdateTime(session.getId());
        });
    }

    @Transactional
    public void touchSession(Long sessionId) {
        if (sessionId != null) {
            sessionRepository.touchUpdateTime(sessionId);
        }
    }

    /**
     * 分页查询当前用户的会话列表（按更新时间倒序，S12 分页契约）。
     */
    public PageResponse<ChatSessionResponse> listSessions(Long userId, PageQuery pageQuery) {
        PageQuery query = pageQuery == null ? PageQuery.defaults() : pageQuery;
        Page<AiChatSession> page = sessionRepository.findByUserIdOrderByUpdateTimeDesc(
                userId, PageRequest.of(query.page(), query.size()));
        List<ChatSessionResponse> sessions = page.getContent().stream()
                .map(this::toSessionResponse)
                .toList();
        return query.toResponse(sessions, page.getTotalElements());
    }

    /**
     * 分页查询指定会话的历史消息（校验归属用户；按创建时间正序，S12 分页契约）。
     * <p>
     * 旧消息没有 referencesJson 时按引用序号回捞知识库片段（原有兼容逻辑）；
     * 分页后「上一条 user 消息」可能不在本页，因此改为按 id 向前查，而不是只看本页。
     */
    public PageResponse<ChatMessageResponse> listMessages(Long sessionId, Long userId, PageQuery pageQuery) {
        if (sessionId == null || userId == null) {
            throw new BusinessException(400, "参数错误");
        }
        if (!sessionRepository.existsByIdAndUserId(sessionId, userId)) {
            throw new BusinessException(403, "无权访问该会话或会话不存在");
        }
        PageQuery query = pageQuery == null ? PageQuery.defaults() : pageQuery;
        Page<AiChatMessage> page = messageRepository.findBySessionIdOrderByCreateTimeAsc(
                sessionId, PageRequest.of(query.page(), query.size()));
        List<ChatMessageResponse> responses = new ArrayList<>(page.getNumberOfElements());

        for (AiChatMessage message : page.getContent()) {
            List<AiChatResponse.AiReference> references = deserializeReferences(message.getReferencesJson());
            if ("assistant".equals(message.getRole()) && references.isEmpty()) {
                references = recoverReferencesForLegacyMessage(sessionId, message);
            }
            responses.add(toMessageResponse(message, references));
        }

        return query.toResponse(responses, page.getTotalElements());
    }

    /**
     * 批量删除当前用户自己的会话；任意一条不属于当前用户时整批拒绝（避免静默删除失败）。
     *
     * @return 实际删除条数
     */
    /**
     * 最近几轮对话（不含当前尚未保存的问题），用于模型多轮上下文。
     * 只返回当前用户自己的会话；会话不存在时返回空串。
     */
    public String conversationContext(Long userId, String sessionKey, int limit) {
        if (userId == null || !StringUtils.hasText(sessionKey)) {
            return "";
        }
        Optional<AiChatSession> session = sessionRepository.findByUserIdAndSessionKey(userId, sessionKey.trim());
        if (session.isEmpty()) {
            return "";
        }
        int size = Math.max(1, Math.min(limit, 10));
        List<AiChatMessage> messages = new ArrayList<>(messageRepository
                .findBySessionIdOrderByCreateTimeDesc(session.get().getId(), PageRequest.of(0, size))
                .getContent());
        java.util.Collections.reverse(messages);
        StringBuilder context = new StringBuilder();
        for (AiChatMessage message : messages) {
            String content = message.getContent();
            if (!StringUtils.hasText(content)) {
                continue;
            }
            String role = "user".equals(message.getRole()) ? "用户" : "助手";
            context.append(role).append("：")
                    .append(abbreviate(content, 600))
                    .append('\n');
        }
        return context.toString().trim();
    }

    private static String abbreviate(String value, int maxLength) {
        String text = value.replaceAll("[\r\n]+", " ").trim();
        return text.length() > maxLength ? text.substring(0, maxLength) + "…" : text;
    }

    @Transactional
    public int deleteSessions(List<Long> sessionIds, Long userId) {
        if (sessionIds == null || sessionIds.isEmpty() || userId == null) {
            throw new BusinessException(400, "参数错误");
        }
        if (sessionIds.size() > 100) {
            throw new BusinessException(400, "一次最多删除 100 条会话");
        }
        List<Long> distinct = sessionIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        for (Long sessionId : distinct) {
            if (!sessionRepository.existsByIdAndUserId(sessionId, userId)) {
                throw new BusinessException(403, "无权删除会话 #" + sessionId + "，请刷新后重试");
            }
        }
        for (Long sessionId : distinct) {
            messageRepository.deleteBySessionId(sessionId);
            sessionRepository.deleteById(sessionId);
        }
        return distinct.size();
    }

    @Transactional
    public void deleteSession(Long sessionId, Long userId) {
        if (sessionId == null || userId == null) {
            throw new BusinessException(400, "参数错误");
        }
        if (!sessionRepository.existsByIdAndUserId(sessionId, userId)) {
            throw new BusinessException(403, "无权删除该会话或会话不存在");
        }
        messageRepository.deleteBySessionId(sessionId);
        sessionRepository.deleteById(sessionId);
    }

    private String generateSessionKey() {
        return "chat-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private String truncateContent(String content) {
        if (content == null || content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= CONTENT_MAX_BYTES) {
            return content;
        }
        int low = 0;
        int high = content.length();
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            int bytes = content.substring(0, mid)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (bytes <= CONTENT_MAX_BYTES) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return content.substring(0, low) + "…";
    }

    private String truncateTitle(String title) {
        if (title == null) {
            return "新会话";
        }
        String t = title.replace("\n", " ").trim();
        return t.length() > TITLE_MAX_LENGTH ? t.substring(0, TITLE_MAX_LENGTH) + "..." : t;
    }

    private ChatSessionResponse toSessionResponse(AiChatSession session) {
        return ChatSessionResponse.builder()
                .id(session.getId())
                .sessionKey(session.getSessionKey())
                .title(session.getTitle())
                .createTime(session.getCreateTime())
                .updateTime(session.getUpdateTime())
                .build();
    }

    private ChatMessageResponse toMessageResponse(AiChatMessage message, List<AiChatResponse.AiReference> references) {
        return ChatMessageResponse.builder()
                .id(message.getId())
                .role(message.getRole())
                .content(message.getContent())
                .references(references)
                .createTime(message.getCreateTime())
                .build();
    }

    private String serializeReferences(List<AiChatResponse.AiReference> references) {
        if (references == null || references.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(references);
        } catch (Exception e) {
            log.warn("AI 引用序列化失败：{}", e.getMessage());
            return null;
        }
    }

    private List<AiChatResponse.AiReference> deserializeReferences(String referencesJson) {
        if (!StringUtils.hasText(referencesJson)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(referencesJson, REFERENCE_LIST_TYPE);
        } catch (Exception e) {
            log.warn("AI 引用反序列化失败：{}", e.getMessage());
            return List.of();
        }
    }

    private List<AiChatResponse.AiReference> recoverReferencesForLegacyMessage(String question, String answer) {
        int maxCitationIndex = getMaxCitationIndex(answer);
        if (maxCitationIndex == 0) {
            return List.of();
        }
        try {
            return ragService.retrieveReferences(question, null, Math.max(5, maxCitationIndex),
                    currentUserProvider.current().orElse(null));
        } catch (Exception e) {
            log.warn("旧 AI 消息引用恢复失败：{}", e.getMessage());
            return List.of();
        }
    }

    /** 按消息 id 向前找最近一条 user 消息，再按 citation 序号回捞引用（跨分页安全）。 */
    private List<AiChatResponse.AiReference> recoverReferencesForLegacyMessage(Long sessionId, AiChatMessage message) {
        return messageRepository
                .findTopBySessionIdAndRoleAndIdLessThanOrderByIdDesc(sessionId, "user", message.getId())
                .map(previousQuestion -> recoverReferencesForLegacyMessage(previousQuestion.getContent(), message.getContent()))
                .orElseGet(List::of);
    }

    private int getMaxCitationIndex(String answer) {
        if (!StringUtils.hasText(answer)) {
            return 0;
        }
        Matcher matcher = CITATION_PATTERN.matcher(answer);
        int maxIndex = 0;
        while (matcher.find()) {
            maxIndex = Math.max(maxIndex, Integer.parseInt(matcher.group(1)));
        }
        return maxIndex;
    }
}

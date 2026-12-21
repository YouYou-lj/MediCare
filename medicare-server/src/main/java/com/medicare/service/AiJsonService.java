package com.medicare.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.ai.kernel.AiEndpoints;
import com.medicare.ai.kernel.AiHttpClients;
import com.medicare.ai.kernel.AiHttpRetry;
import com.medicare.ai.policy.AiExternalPolicy;
import com.medicare.config.AiProperties;
import com.medicare.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次性的 JSON 生成调用：给 Agent 规划与提醒生成使用。
 * 与对话流式接口分开，避免把流式解析逻辑耦合到结构化输出。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiJsonService {

    private final AiProperties aiProperties;
    private final AiExternalPolicy aiExternalPolicy;
    private final RestClient.Builder restClientBuilder;
    private final ObjectMapper objectMapper;

    public String completeJson(String systemPrompt, String userPrompt, int maxTokens) {
        if (aiExternalPolicy.isDegraded(aiProperties)) {
            throw new BusinessException(422, "AI 服务暂时不可用，无法生成结构化结果");
        }
        try {
            JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(AiHttpClients.shared());
            requestFactory.setReadTimeout(aiProperties.getTimeout());
            RestClient client = restClientBuilder
                    .baseUrl(AiEndpoints.compatibleBase(aiProperties.getBaseUrl()))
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
                    "temperature", 0,
                    "max_tokens", maxTokens
            ));
            AiEndpoints.applyThinkingOption(body, aiProperties.getBaseUrl(), aiProperties.isEnableThinking());
            JsonNode response = AiHttpRetry.execute(() -> client.post().uri("/chat/completions").body(body)
                    .retrieve().body(JsonNode.class));
            String content = response == null ? "" : response.at("/choices/0/message/content").asText("");
            return stripCodeFence(content);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("结构化生成失败：{}", e.getMessage());
            throw new BusinessException(502, "AI 结构化生成失败，请稍后重试");
        }
    }

    private String stripCodeFence(String content) {
        String text = content == null ? "" : content.trim();
        if (text.startsWith("```")) {
            int firstLine = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstLine >= 0 && lastFence > firstLine) {
                text = text.substring(firstLine + 1, lastFence).trim();
            }
        }
        return text;
    }

}

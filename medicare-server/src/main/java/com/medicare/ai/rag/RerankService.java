package com.medicare.ai.rag;

import com.medicare.ai.kernel.AiHttpClients;
import com.medicare.ai.policy.AiExternalPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.config.AiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 检索重排（DashScope 原生 rerank 接口）。
 *
 * <p>作用：向量检索先取回 {@code topK*2} 条候选，再用 rerank 模型按与问题的相关度重排，
 * 只把最相关的若干条交给大模型，减少无关上下文对答案的干扰。
 *
 * <p><b>失败即降级</b>：未启用、未配置 URL 或调用异常时返回 {@code null}，
 * 调用方保持原有顺序，绝不让重排故障影响问答可用性。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RerankService {

    private final AiProperties properties;
    private final AiExternalPolicy aiExternalPolicy;
    private final HttpClient httpClient = AiHttpClients.shared();
    private final ObjectMapper objectMapper = new ObjectMapper();

    public boolean isEnabled() {
        AiProperties.RerankProperties cfg = properties.getRerank();
        return aiExternalPolicy.isExternalEnabled()
                && cfg != null && cfg.isEnabled()
                && cfg.getUrl() != null && !cfg.getUrl().isBlank()
                && properties.getApiKey() != null && !properties.getApiKey().isBlank();
    }

    /**
     * @return 重排后的下标顺序；失败返回 {@code null}（调用方保持原序）
     */
    public List<Integer> rerank(String query, List<String> documents, int topN) {
        if (!isEnabled() || documents == null || documents.isEmpty()) {
            return null;
        }
        AiProperties.RerankProperties cfg = properties.getRerank();
        int limit = topN > 0 ? Math.min(topN, documents.size()) : documents.size();
        try {
            Map<String, Object> input = new LinkedHashMap<>();
            input.put("query", query);
            input.put("documents", documents);
            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("return_documents", false);
            parameters.put("top_n", limit);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", cfg.getModel());
            body.put("input", input);
            body.put("parameters", parameters);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(cfg.getUrl()))
                    .timeout(cfg.getTimeout())
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                log.warn("rerank 返回 {}，保持原序：{}", response.statusCode(), brief(response.body()));
                return null;
            }
            JsonNode results = objectMapper.readTree(response.body()).path("output").path("results");
            if (!results.isArray() || results.isEmpty()) {
                return null;
            }
            List<Integer> order = new ArrayList<>();
            for (JsonNode item : results) {
                int index = item.path("index").asInt(-1);
                if (index >= 0 && index < documents.size()) {
                    order.add(index);
                }
            }
            return order.isEmpty() ? null : order;
        } catch (Exception e) {
            log.warn("rerank 调用失败，保持原序：{}", e.toString());
            return null;
        }
    }

    private static String brief(String body) {
        if (body == null) return "";
        return body.length() <= 200 ? body : body.substring(0, 200) + "…";
    }
}

package com.medicare.platform.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 请求体规范化哈希 —— 同一业务请求必须得到同一个 SHA-256。
 * <p>
 * 规范化规则：对象键递归排序、数组保持顺序、数字去尾零、紧凑 JSON。这样前端字段顺序、
 * MySQL JSON 归一化都不会造成「同一请求不同 hash」；而 patientId/scheduleId 任一变化都会改变 hash，
 * 从而触发「同 Key 不同请求 → 409」。
 */
public final class RequestHasher {

    private static final ObjectMapper CANONICAL_MAPPER = new ObjectMapper();

    private RequestHasher() {
    }

    /** 计算请求体的规范化 SHA-256（hex 小写） */
    public static String hash(ObjectMapper objectMapper, Object requestPayload) {
        if (requestPayload == null) {
            throw new IllegalArgumentException("幂等请求体不能为空");
        }
        try {
            JsonNode canonical = sort(objectMapper.valueToTree(requestPayload));
            return sha256(CANONICAL_MAPPER.writeValueAsString(canonical));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("幂等请求体规范化失败", e);
        }
    }

    private static JsonNode sort(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = CANONICAL_MAPPER.createObjectNode();
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            Collections.sort(names);
            for (String name : names) {
                sorted.set(name, sort(node.get(name)));
            }
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = CANONICAL_MAPPER.createArrayNode();
            node.forEach(child -> array.add(sort(child)));
            return array;
        }
        if (node.isNumber()) {
            return TextNode.valueOf(node.decimalValue().stripTrailingZeros().toPlainString());
        }
        return node;
    }

    private static String sha256(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }
}

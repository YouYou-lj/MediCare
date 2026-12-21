package com.medicare.platform.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 审计哈希链 —— {@code hash = SHA-256(prevHash + 规范化字段)}（ADR-009 决策 4/5）。
 * <p>
 * <b>为什么要「规范化」：</b>
 * <ul>
 *   <li>{@code detail_json} 是 MySQL JSON 列，MySQL 会重排对象键、去掉多余空白、按数值语义
 *       重新格式化数字；若直接对写入时的字符串取哈希，回读后必然不一致。
 *       因此明细先解析为 JSON 树、递归按键名排序、数字统一 stripTrailingZeros 后重新紧凑序列化；</li>
 *   <li>{@code occurred_at} 落库精度是 {@code datetime(3)}，所以 {@link AuditRecorder} 在写库前把
 *       时间截断到毫秒，规范化时再统一用 ISO 格式输出。</li>
 * </ul>
 * 哈希覆盖除 {@code id}（写库后才产生）以外的全部业务列；{@code prev_hash} 串成链。
 * <p>
 * 并发写入时可能读到同一个前驱（链分叉）——ADR-009 明确哈希链是「可选、可证明未被篡改」的
 * 增强项，不是数据库层的强一致保证；本类只负责单链的正确性与校验。
 */
public final class AuditChain {

    private static final char FIELD_SEPARATOR = '|';
    private static final String NULL_TOKEN = "\\N";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private static final ObjectMapper CANONICAL_MAPPER = new ObjectMapper();

    private AuditChain() {
    }

    /** 计算本条事件哈希 */
    public static String hash(String prevHash, AuditEvent event) {
        return sha256(canonicalPayload(prevHash, event));
    }

    /**
     * 校验哈希链，返回首个断链事件的 id。
     * <p>
     * 「断链」包括：前驱哈希对不上、本条哈希被改写、事件缺失哈希。
     *
     * @param events 按写入顺序（id 升序）排列的事件
     * @return 首个断链位置的事件 id；整条链完整时返回空
     */
    public static Optional<Long> verify(List<AuditEvent> events) {
        String expectedPrevHash = null;
        for (AuditEvent event : events) {
            if (!Objects.equals(expectedPrevHash, event.getPrevHash())) {
                return Optional.ofNullable(event.getId());
            }
            String actualHash = event.getHash();
            if (actualHash == null || !actualHash.equals(hash(expectedPrevHash, event))) {
                return Optional.ofNullable(event.getId());
            }
            expectedPrevHash = actualHash;
        }
        return Optional.empty();
    }

    /** 规范化载荷：字段顺序固定、null 统一标记，明细走 JSON 规范化 */
    static String canonicalPayload(String prevHash, AuditEvent event) {
        List<String> parts = new ArrayList<>(13);
        parts.add(nullSafe(prevHash));
        parts.add(event.getOccurredAt() == null ? NULL_TOKEN : TIME_FORMAT.format(event.getOccurredAt()));
        parts.add(nullSafe(event.getActorUserId()));
        parts.add(nullSafe(event.getActorRole()));
        parts.add(nullSafe(event.getAction()));
        parts.add(nullSafe(event.getEntityType()));
        parts.add(nullSafe(event.getEntityId()));
        parts.add(nullSafe(event.getPatientId()));
        parts.add(nullSafe(event.getRequestId()));
        parts.add(nullSafe(event.getIp()));
        parts.add(nullSafe(event.getUserAgent()));
        parts.add(nullSafe(event.getOutcome()));
        parts.add(canonicalDetail(event.getDetailJson()));
        return String.join(String.valueOf(FIELD_SEPARATOR), parts);
    }

    /**
     * 明细 JSON 规范化：对象键递归排序、数字去尾零、紧凑输出。
     * 非法/空 JSON 退化为原文（仍参与哈希，不抛异常）。
     */
    static String canonicalDetail(String detailJson) {
        if (detailJson == null || detailJson.isBlank()) {
            return "";
        }
        try {
            JsonNode canonical = sort(CANONICAL_MAPPER.readTree(detailJson));
            return CANONICAL_MAPPER.writeValueAsString(canonical);
        } catch (Exception e) {
            return detailJson;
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
            // 12.50 与 12.5 / 100 与 1E+2 视为同一个值，避免 MySQL JSON 数字重格式化导致误判断链
            return TextNode.valueOf(node.decimalValue().stripTrailingZeros().toPlainString());
        }
        return node;
    }

    private static String nullSafe(Object value) {
        return value == null ? NULL_TOKEN : String.valueOf(value);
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

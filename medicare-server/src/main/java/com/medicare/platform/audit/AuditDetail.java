package com.medicare.platform.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 审计明细统一 builder —— 脱敏白名单在此集中强制，调用方即使误传原值也不会落库。
 * <p>
 * 规则（ADR-009 决策 3：detail_json 只存变更字段名与脱敏值，不存完整病历内容）：
 * <ul>
 *   <li>口令类字段（password/secret/token）：只记 {@value #MASK}，绝不记值；</li>
 *   <li>身份证 / 手机号：保留首尾的掩码；地址：整体 {@value #MASK}；</li>
 *   <li>病历正文类字段（主诉/现病史/既往史/体格检查/诊断/医嘱/过敏史）：只记 {@value #CHANGED}，绝不落文本；</li>
 *   <li>其余字段（名称、状态、ID、金额等）原样记录。</li>
 * </ul>
 * 字段名大小写、下划线/连字符不影响脱敏判定（{@code id_card} 与 {@code idCard} 等价）。
 */
public final class AuditDetail {

    /** 敏感值占位符 */
    public static final String MASK = "***";

    /** 「仅记录该字段被修改」占位符（病历正文类） */
    public static final String CHANGED = "已修改";

    /** 病历正文类字段（归一化后）——只记「已修改」 */
    private static final Set<String> MEDICAL_TEXT_FIELDS = Set.of(
            "chiefcomplaint", "presentillness", "pasthistory", "physicalexam",
            "diagnosis", "advice", "allergyinfo");

    /** 口令/凭证类字段（归一化后包含即命中） */
    private static final Set<String> SECRET_KEYWORDS = Set.of("password", "secret", "token", "credential");

    private final Map<String, Object> changes = new LinkedHashMap<>();

    private AuditDetail() {
    }

    /** 新建明细 builder */
    public static AuditDetail builder() {
        return new AuditDetail();
    }

    /**
     * 记录一个字段值；值会按字段名走脱敏白名单。
     *
     * @param field 字段名（JSON key，保持业务可读，如 {@code idCard}）
     * @param value 原始值；{@code null} 原样记录为 null
     */
    public AuditDetail put(String field, Object value) {
        requireFieldName(field);
        changes.put(field, sanitize(field, value));
        return this;
    }

    /**
     * 只记录「该字段被修改」，不传任何原值 —— 供口令、病历正文等不可落文本的字段使用。
     */
    public AuditDetail putChanged(String field) {
        requireFieldName(field);
        changes.put(field, isSecret(field) ? MASK : CHANGED);
        return this;
    }

    /**
     * 记录「变更前后值」：仅当值确实变化时写入 {@code fieldBefore} 与 {@code field} 两个键。
     * 两边的值都按基础字段名脱敏。
     */
    public AuditDetail putChange(String field, Object before, Object after) {
        requireFieldName(field);
        if (java.util.Objects.equals(before, after)) {
            return this;
        }
        changes.put(field + "Before", sanitize(field, before));
        changes.put(field, sanitize(field, after));
        return this;
    }

    /** 只读视图（顺序 = 插入顺序，保证 JSON 序列化稳定） */
    public Map<String, Object> asMap() {
        return Collections.unmodifiableMap(changes);
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    /** 序列化为 JSON（由 {@link AuditRecorder} 注入容器统一的 ObjectMapper） */
    public String toJson(ObjectMapper objectMapper) {
        try {
            return objectMapper.writeValueAsString(changes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("审计明细序列化失败", e);
        }
    }

    // ------------------------------------------------------------------ 脱敏

    static Object sanitize(String field, Object value) {
        if (value == null) {
            return null;
        }
        String normalized = normalize(field);
        if (isSecret(normalized)) {
            return MASK;
        }
        if (normalized.contains("idcard")) {
            return maskIdCard(String.valueOf(value));
        }
        if (normalized.contains("phone") || normalized.contains("mobile")) {
            return maskPhone(String.valueOf(value));
        }
        if (normalized.contains("address")) {
            return MASK;
        }
        if (isMedicalText(normalized)) {
            return CHANGED;
        }
        return value;
    }

    private static boolean isSecret(String field) {
        String normalized = normalize(field);
        return SECRET_KEYWORDS.stream().anyMatch(normalized::contains);
    }

    private static boolean isMedicalText(String normalizedField) {
        return MEDICAL_TEXT_FIELDS.stream().anyMatch(normalizedField::contains);
    }

    private static String normalize(String field) {
        return field.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    /** 身份证：前 6 位 + 8 个星号 + 后 4 位（太短则整体掩码） */
    private static String maskIdCard(String value) {
        return value.length() < 10 ? MASK : value.substring(0, 6) + "********" + value.substring(value.length() - 4);
    }

    /** 手机号：前 3 位 + 4 个星号 + 后 4 位（太短则整体掩码） */
    private static String maskPhone(String value) {
        return value.length() < 7 ? MASK : value.substring(0, 3) + "****" + value.substring(value.length() - 4);
    }

    private static void requireFieldName(String field) {
        if (field == null || field.isBlank()) {
            throw new IllegalArgumentException("审计明细字段名不能为空");
        }
    }
}

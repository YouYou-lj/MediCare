package com.medicare.knowledge.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * 知识库文档可见范围。
 * <p>
 * 判定收敛在 {@link KnowledgeAcl}：本枚举只表达「存什么值」，不承担授权。
 */
public enum KnowledgeScope {

    /** 所有登录用户可见（旧文档迁移默认值，保证升级前后可见数不变） */
    PUBLIC,

    /** 同科室可见：{@code department_id} 与访问者绑定医生的科室一致 */
    DEPARTMENT,

    /** 仅归属者可见（{@code owner_id}，旧数据由 {@code uploaded_by} 回填） */
    PRIVATE;

    /** 缺省范围；上传未显式指定时使用 */
    public static final KnowledgeScope DEFAULT = PUBLIC;

    /** 解析请求参数/数据库值；未知值返回空（调用方转 400，不猜） */
    public static Optional<KnowledgeScope> from(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(raw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}

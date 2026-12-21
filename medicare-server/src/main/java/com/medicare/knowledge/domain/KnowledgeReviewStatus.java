package com.medicare.knowledge.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * 知识库文档审核态（S11 / V7）。
 * <p>
 * v1.0 没有审核 UI，上传即 {@link #APPROVED}（F1 已知偏离）；但数据模型与检索过滤
 * 必须提前成立——{@link KnowledgeAcl#canRetrieve} 只放行 APPROVED，后续补审核流不用再改检索。
 */
public enum KnowledgeReviewStatus {

    /** 待审核：不进检索 */
    PENDING,

    /** 已通过：可进检索（旧文档迁移默认值） */
    APPROVED,

    /** 已拒绝：不进检索 */
    REJECTED;

    /** 缺省审核态 */
    public static final KnowledgeReviewStatus DEFAULT = APPROVED;

    /** 解析请求参数/数据库值；未知值返回空（调用方转 400） */
    public static Optional<KnowledgeReviewStatus> from(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(raw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public boolean approved() {
        return this == APPROVED;
    }
}

package com.medicare.knowledge.domain;

/**
 * 知识库文档 ACL —— <b>唯一的授权判定点</b>（S11）。
 * <p>
 * 列表 / 详情 / 预览 / 更新 / 删除 / 检索过滤都必须调用本类，禁止在 controller、
 * repository 或 Rag 检索代码里再写一遍 scope/owner/科室判断：
 * <ul>
 *   <li>{@link #canRead}：超管与管理员全量；owner 恒可见自己的文档；
 *       PUBLIC 登录可见；DEPARTMENT 需 {@code department_id} 相同；PRIVATE 仅 owner；</li>
 *   <li>{@link #canRetrieve}：读可见 <b>且</b> 审核态为 APPROVED——只有 APPROVED 进检索；</li>
 *   <li>{@link #canManage}：改/删沿用拆分前的角色语义（超管全量、管理员可管非系统文档、
 *       其他角色仅自己的非系统文档），系统文档对管理员只读。</li>
 * </ul>
 * 「系统文档」不是数据库列，仍由 sourcePath 形态派生（{@code RagService.isSystemSourcePath}），
 * 调用方必须传入同一个布尔值，避免两处口径漂移。
 */
public final class KnowledgeAcl {

    private KnowledgeAcl() {
    }

    /**
     * 读可见（列表/详情/预览/检索共用）。
     *
     * @param document  文档；{@code null} 视为不可见
     * @param principal 访问主体；{@code null} 视为不可见（fail-closed）
     */
    public static boolean canRead(KnowledgeDocument document, KnowledgeAclPrincipal principal) {
        if (document == null || principal == null) {
            return false;
        }
        if (principal.privileged()) {
            return true;
        }
        if ("RESTRICTED".equalsIgnoreCase(document.getSensitivity())) {
            return false;
        }
        if (isOwner(document, principal)) {
            return true;
        }
        KnowledgeScope scope = document.getScope() == null ? KnowledgeScope.DEFAULT : document.getScope();
        return switch (scope) {
            case PUBLIC -> true;
            case DEPARTMENT -> principal.departmentId() != null
                    && principal.departmentId().equals(document.getDepartmentId());
            case PRIVATE -> false;
        };
    }

    /** 检索可见：读可见且审核通过（S11 验收：未 APPROVED 不入检索） */
    public static boolean canRetrieve(KnowledgeDocument document, KnowledgeAclPrincipal principal) {
        if (!canRead(document, principal)) {
            return false;
        }
        KnowledgeReviewStatus review = document.getReviewStatus() == null
                ? KnowledgeReviewStatus.DEFAULT : document.getReviewStatus();
        return review.approved();
    }

    /**
     * 可管理（更新/删除）：与拆分前 controller 内联语义逐条等价。
     *
     * @param systemDocument 文档是否为系统内置（sourcePath 派生）
     */
    public static boolean canManage(KnowledgeDocument document,
                                    KnowledgeAclPrincipal principal,
                                    boolean systemDocument) {
        if (document == null || principal == null) {
            return false;
        }
        if (principal.superAdmin()) {
            return true;
        }
        if (principal.admin()) {
            return !systemDocument;
        }
        return !systemDocument && isOwner(document, principal);
    }

    private static boolean isOwner(KnowledgeDocument document, KnowledgeAclPrincipal principal) {
        if (principal.userId() == null) {
            return false;
        }
        // 旧数据 owner_id 由 V7 从 uploaded_by 回填；两者都空说明无归属（系统导入）。
        Long owner = document.getOwnerId() != null ? document.getOwnerId() : document.getUploadedBy();
        return owner != null && owner.equals(principal.userId());
    }
}

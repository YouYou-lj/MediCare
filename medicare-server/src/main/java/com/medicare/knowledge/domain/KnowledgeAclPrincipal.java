package com.medicare.knowledge.domain;

/**
 * 一次 ACL 判定所需的最小主体信息。
 * <p>
 * 由应用层把 {@code CurrentUser}（平台安全快照）与「绑定医生的科室」解析成它，
 * 领域层因此不依赖 Spring Security / 身份模块。
 * <p>
 * {@link #anonymous()} 表示<b>请求线程之外</b>（AI 流式回答用的异步线程）拿不到权威用户：
 * 只能放行 PUBLIC 文档，属于 fail-closed 的退化，不是匿名访问授权。
 *
 * @param userId       用户 id（owner 判定）
 * @param superAdmin   超级管理员（DB 标志位）
 * @param admin        管理员角色（可管理非系统文档）
 * @param departmentId 当前用户绑定医生的科室（无绑定为 null）
 */
public record KnowledgeAclPrincipal(
        Long userId,
        boolean superAdmin,
        boolean admin,
        Long departmentId
) {

    /** 任意管理员（超管或管理员角色）可读/可检索全量文档 */
    public boolean privileged() {
        return superAdmin || admin;
    }

    /** 无请求上下文：仅 PUBLIC 可见；owner/科室判定全部失效 */
    public static KnowledgeAclPrincipal anonymous() {
        return new KnowledgeAclPrincipal(null, false, false, null);
    }
}

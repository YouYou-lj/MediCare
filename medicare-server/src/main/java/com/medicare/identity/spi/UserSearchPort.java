package com.medicare.identity.spi;

import java.util.List;

/**
 * 用户搜索端口（AI 查询动作，仅管理员可用）。
 *
 * <p>只返回 {@link UserSummary}，不含口令；写操作不开放给 AI。
 */
public interface UserSearchPort {

    /** 按用户名/姓名/角色模糊查询，最多 limit 条。 */
    List<UserSummary> search(String keyword, int limit);
}

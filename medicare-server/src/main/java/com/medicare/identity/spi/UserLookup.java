package com.medicare.identity.spi;

import java.util.Optional;

/**
 * identity 对外只读查询端口：其它模块按 id/用户名查用户摘要。
 * <p>
 * 只暴露 {@link UserSummary}（无密码）；写操作（创建/改密/停用）不开放，
 * 由 identity 自己的 HTTP 接口负责。
 */
public interface UserLookup {

    Optional<UserSummary> byId(Long userId);

    Optional<UserSummary> byUsername(String username);
}

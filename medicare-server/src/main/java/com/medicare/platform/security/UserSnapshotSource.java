package com.medicare.platform.security;

import java.util.Optional;

/**
 * 用户快照端口（端口反转）：platform 只依赖本接口，identity 模块负责实现。
 * <p>
 * 只保留读：吊销版本 {@code sys_user.security_version} 的写路径由 identity 在业务事务内
 * 原子自增（{@code SysUserRepository.bumpSecurityVersion}），platform 不参与写 —— 读写分离后，
 * 多实例共享同一 DB 列即天然一致，重启也不会把版本归零。
 * <p>
 * 实现约定：按 userId 返回快照（含 status/securityVersion），不存在/已删除返回 empty；
 * 停用判定（status != 1）由 {@link CurrentUserProvider} 统一做 fail-closed。
 */
public interface UserSnapshotSource {

    Optional<UserSnapshot> load(long userId);
}

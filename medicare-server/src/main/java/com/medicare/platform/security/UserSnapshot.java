package com.medicare.platform.security;

/**
 * 身份快照 —— platform 端口的数据载体（platform 定义、identity 实现）。
 * <p>
 * 只含授权/展示必需字段，<b>不含密码</b>。{@code securityVersion} 是
 * {@code sys_user.security_version}（V8）的值：会话吊销版本随用户行走，多实例共享同一权威值。
 *
 * @param id              用户 id
 * @param username        登录名
 * @param realName        姓名
 * @param role            角色原始值（admin/doctor/pharmacist），由 provider 解析
 * @param superAdmin      超级管理员标志位
 * @param status          账号状态（1=启用）；provider 按 status==1 做 fail-closed
 * @param doctorId        绑定的医生档案 id（可空）
 * @param securityVersion 会话吊销版本（0=从未吊销）
 */
public record UserSnapshot(
        Long id,
        String username,
        String realName,
        String role,
        boolean superAdmin,
        Integer status,
        Long doctorId,
        long securityVersion
) {

    /**
     * 兼容构造（版本 0）：其它模块的切片测试只关心授权字段，直接构造快照时不必关心版本。
     * 版本是第 8 个参数，需要断言吊销语义的测试显式传入。
     */
    public UserSnapshot(Long id,
                        String username,
                        String realName,
                        String role,
                        boolean superAdmin,
                        Integer status,
                        Long doctorId) {
        this(id, username, realName, role, superAdmin, status, doctorId, 0L);
    }
}

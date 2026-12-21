package com.medicare.identity.spi;

/**
 * 对外用户摘要（跨模块只读视图）—— <b>不含 password</b>，避免口令经 SPI 泄露。
 *
 * @param id         用户 id
 * @param username   登录名
 * @param realName   姓名
 * @param role       角色原始值（admin/doctor/pharmacist）
 * @param superAdmin 超级管理员标志位
 * @param status     账号状态（1=启用）
 * @param doctorId   绑定的医生档案 id（可空）
 */
public record UserSummary(
        Long id,
        String username,
        String realName,
        String role,
        boolean superAdmin,
        Integer status,
        Long doctorId
) {
}

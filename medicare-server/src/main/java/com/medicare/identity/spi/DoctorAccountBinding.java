package com.medicare.identity.spi;

import java.util.Optional;

/**
 * 医生 ↔ 账号绑定端口（{@code sys_user.doctor_id}）。
 * <p>
 * masterdata 模块只依赖本端口完成绑定/解绑/查询，不再直接触碰 {@code sys_user} 实体或仓储；
 * 绑定合法性（账号存在、必须是医生角色、一对一冲突）由 identity 实现统一保证。
 */
public interface DoctorAccountBinding {

    /** 按医生档案查已绑定账号 id（一对一，至多一个） */
    Optional<Long> findAccountIdByDoctorId(Long doctorId);

    /** 该账号是否已绑定医生 */
    boolean isAccountBound(Long userId);

    /**
     * 绑定账号到医生。
     *
     * @throws com.medicare.exception.BusinessException 404 账号不存在；422 非医生角色；
     *         409 医生已绑定其他账号 / 账号已绑定其他医生
     */
    void bind(Long userId, Long doctorId);

    /** 解绑该医生当前账号（无绑定则 no-op） */
    void unbind(Long doctorId);
}

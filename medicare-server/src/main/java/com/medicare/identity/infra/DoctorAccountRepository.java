package com.medicare.identity.infra;

import com.medicare.identity.domain.SysUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * 医生 ↔ 账号绑定关系（{@code sys_user.doctor_id}）的读写入口。
 * <p>
 * 一对一约束在应用层校验（DB 建议加 {@code uk_sys_user_doctor_id} 唯一索引兜底）。
 * <p>
 * 仓储位于 identity 模块；masterdata 经 {@code identity.spi.DoctorAccountBinding}
 * 使用「绑定/解绑/按医生查账号」，不再直接触碰 {@code sys_user} 实体。
 */
public interface DoctorAccountRepository extends JpaRepository<SysUser, Long> {

    /** 按医生档案查已绑定账号（一对一，至多一个） */
    Optional<SysUser> findByDoctorId(Long doctorId);
}

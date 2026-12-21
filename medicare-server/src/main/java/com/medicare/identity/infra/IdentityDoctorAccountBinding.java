package com.medicare.identity.infra;

import com.medicare.exception.BusinessException;
import com.medicare.identity.domain.SysUser;
import com.medicare.identity.spi.DoctorAccountBinding;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * identity {@link DoctorAccountBinding} 端口实现（医生 ↔ {@code sys_user.doctor_id} 一对一）。
 * <p>
 * 校验既保留原 {@code DoctorService} 的分支与文案（404/422/409），
 * 又让 masterdata 不再 import {@code SysUser}/{@code DoctorAccountRepository}。
 */
@Component
@RequiredArgsConstructor
public class IdentityDoctorAccountBinding implements DoctorAccountBinding {

    private final DoctorAccountRepository doctorAccountRepository;
    private final SysUserRepository sysUserRepository;

    @Override
    public Optional<Long> findAccountIdByDoctorId(Long doctorId) {
        return doctorAccountRepository.findByDoctorId(doctorId).map(SysUser::getId);
    }

    @Override
    public boolean isAccountBound(Long userId) {
        return sysUserRepository.findById(userId)
                .map(account -> account.getDoctorId() != null)
                .orElse(false);
    }

    @Override
    @Transactional
    public void bind(Long userId, Long doctorId) {
        SysUser account = sysUserRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(404, "账号不存在"));
        if (!account.isDoctor()) {
            throw new BusinessException(422, "只能绑定医生角色账号");
        }
        doctorAccountRepository.findByDoctorId(doctorId)
                .filter(bound -> !bound.getId().equals(userId))
                .ifPresent(bound -> {
                    throw new BusinessException(409, "该医生已绑定其他账号");
                });
        if (account.getDoctorId() != null && !account.getDoctorId().equals(doctorId)) {
            throw new BusinessException(409, "该账号已绑定其他医生");
        }
        account.setDoctorId(doctorId);
        sysUserRepository.save(account);
    }

    @Override
    @Transactional
    public void unbind(Long doctorId) {
        doctorAccountRepository.findByDoctorId(doctorId).ifPresent(account -> {
            account.setDoctorId(null);
            sysUserRepository.save(account);
        });
    }
}

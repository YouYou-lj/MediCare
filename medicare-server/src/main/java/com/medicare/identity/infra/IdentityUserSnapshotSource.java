package com.medicare.identity.infra;

import com.medicare.identity.domain.SysUser;
import com.medicare.platform.security.UserSnapshot;
import com.medicare.platform.security.UserSnapshotSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * platform {@link UserSnapshotSource} 端口的 identity 实现（出站适配器）。
 * <p>
 * 只做实体 → 快照映射，含 {@code security_version}（V8 的吊销版本，identity 的领域数据）。
 * 停用判定、角色解析与缓存仍在 platform 侧。放在 infra 层：它是「实现 platform 端口」的适配器，
 * 不属于 app 用例层（app 层约定 *Service）。
 */
@Component
@RequiredArgsConstructor
public class IdentityUserSnapshotSource implements UserSnapshotSource {

    private final SysUserRepository sysUserRepository;

    @Override
    public Optional<UserSnapshot> load(long userId) {
        return sysUserRepository.findById(userId).map(IdentityUserSnapshotSource::toSnapshot);
    }

    private static UserSnapshot toSnapshot(SysUser user) {
        return new UserSnapshot(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getRole(),
                Boolean.TRUE.equals(user.getSuperAdmin()),
                user.getStatus(),
                user.getDoctorId(),
                user.getSecurityVersion());
    }
}

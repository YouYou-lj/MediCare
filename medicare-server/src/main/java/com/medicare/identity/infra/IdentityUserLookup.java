package com.medicare.identity.infra;

import com.medicare.identity.domain.SysUser;
import com.medicare.identity.spi.UserLookup;
import com.medicare.identity.spi.UserSearchPort;
import com.medicare.identity.spi.UserSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** identity {@link UserLookup}/{@link UserSearchPort} 端口实现：只返回无密码摘要。 */
@Component
@RequiredArgsConstructor
public class IdentityUserLookup implements UserLookup, UserSearchPort {

    private static final int MAX_LIMIT = 20;

    private final SysUserRepository sysUserRepository;

    @Override
    public Optional<UserSummary> byId(Long userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return sysUserRepository.findById(userId).map(IdentityUserLookup::toSummary);
    }

    @Override
    public Optional<UserSummary> byUsername(String username) {
        if (username == null) {
            return Optional.empty();
        }
        return sysUserRepository.findByUsername(username).map(IdentityUserLookup::toSummary);
    }

    @Override
    public List<UserSummary> search(String keyword, int limit) {
        int size = limit <= 0 ? 10 : Math.min(limit, MAX_LIMIT);
        String normalized = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<SysUser> users = sysUserRepository.findAll(PageRequest.of(0, 100,
                Sort.by(Sort.Direction.ASC, "id"))).getContent();
        return users.stream()
                .filter(user -> normalized.isEmpty()
                        || contains(user.getUsername(), normalized)
                        || contains(user.getRealName(), normalized)
                        || contains(user.getRole(), normalized))
                .limit(size)
                .map(IdentityUserLookup::toSummary)
                .toList();
    }

    private static boolean contains(String value, String normalizedKeyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalizedKeyword);
    }

    private static UserSummary toSummary(SysUser user) {
        return new UserSummary(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getRole(),
                Boolean.TRUE.equals(user.getSuperAdmin()),
                user.getStatus(),
                user.getDoctorId());
    }
}

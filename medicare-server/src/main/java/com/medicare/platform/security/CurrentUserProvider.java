package com.medicare.platform.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.medicare.exception.BusinessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * 权威用户提供者：会话里只存 {@code userId + securityVersion}，每次请求按 userId 重载用户。
 * <p>
 * 版本号以数据库 {@code sys_user.security_version}（V8）为权威：多副本共享同一值、进程重启不归零。
 * 账号状态/角色/口令变更由 identity 在业务事务内原子 +1，旧会话下一请求即 401。
 * <p>
 * Caffeine 缓存（{@value #CACHE_TTL_SECONDS}s）只用于降低 DB 压力：缓存值里带着版本，
 * 所以本节点变更后 {@link #invalidate(long)} 即可立即生效（不依赖 TTL）；其它节点最迟一个 TTL 收敛。
 */
@Component
public class CurrentUserProvider {

    /** 缓存有效期（秒）——ADR-003 要求停用/降权 ≤5 秒生效 */
    public static final long CACHE_TTL_SECONDS = 5;

    private static final long CACHE_MAX_SIZE = 10_000L;

    private final UserSnapshotSource snapshotSource;

    /** userId → 权威用户快照（含版本）；写入后 5 秒过期，保证外部改库也能在 TTL 内收敛 */
    private final Cache<Long, CurrentUser> cache;

    public CurrentUserProvider(UserSnapshotSource snapshotSource) {
        this.snapshotSource = snapshotSource;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(CACHE_TTL_SECONDS))
                .maximumSize(CACHE_MAX_SIZE)
                .build();
    }

    /**
     * 加载用户快照。
     * <p>
     * 返回 {@link Optional#empty()} 表示用户不存在或已被停用 —— 调用方必须按「未认证」处理（fail-closed）。
     */
    public Optional<CurrentUser> find(long userId) {
        CurrentUser cached = cache.getIfPresent(userId);
        if (cached != null) {
            return Optional.of(cached);
        }
        Optional<CurrentUser> loaded = loadFromDatabase(userId);
        loaded.ifPresent(user -> cache.put(userId, user));
        return loaded;
    }

    /** 当前请求的权威用户；未认证时抛 401（防御性兜底，正常应由安全过滤链先拦截） */
    public CurrentUser requireCurrent() {
        return current().orElseThrow(() -> new BusinessException(401, "未登录或登录已过期"));
    }

    /** 当前请求的权威用户（可能为空） */
    public Optional<CurrentUser> current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof CurrentUser currentUser) {
            return Optional.of(currentUser);
        }
        return Optional.empty();
    }

    /** 当前用户 id；匿名/未认证返回 null（供限流、防重复提交等切面生成 key） */
    public Long currentUserIdOrNull() {
        return current().map(CurrentUser::id).orElse(null);
    }

    /**
     * 丢弃本节点缓存，让下一次读取回源 DB。
     * <p>
     * 不提升版本：资料类变更只刷新展示字段；吊销类变更必须由 identity 先原子 +1
     * {@code sys_user.security_version}，否则其它节点看不到。
     */
    public void invalidate(long userId) {
        cache.invalidate(userId);
    }

    /**
     * 从 identity 端口加载权威快照；不存在或已停用 → empty（fail-closed）。
     * <p>
     * 只依赖 {@link UserSnapshotSource}，不 import 任何 identity 实体/仓储 —— platform 对 identity 零依赖。
     * 版本取自快照（DB 权威值），provider 不再自持任何版本状态。
     */
    private Optional<CurrentUser> loadFromDatabase(long userId) {
        return snapshotSource.load(userId)
                .filter(snapshot -> snapshot.status() != null && snapshot.status() == 1)
                .map(CurrentUser::from);
    }
}

package com.medicare.common;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

/**
 * 基于 Redis + Lua 的滑动窗口限流器。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimiter {

    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 滑动窗口限流 Lua 脚本。
     * KEYS[1]: 限流 key
     * ARGV[1]: 当前时间戳（毫秒）
     * ARGV[2]: 窗口起始时间戳（毫秒）
     * ARGV[3]: 窗口最大请求数
     * ARGV[4]: 过期时间（秒）
     * 成员使用 Redis 服务端时间（微秒），同一毫秒内的并发请求不会因成员相同而互相覆盖漏计。
     * 返回 1 表示允许通过，0 表示被限流。
     */
    private static final String SLIDE_WINDOW_SCRIPT =
            "redis.call('zremrangeByScore', KEYS[1], 0, ARGV[2]) " +
            "local current = redis.call('zcard', KEYS[1]) " +
            "if tonumber(current) < tonumber(ARGV[3]) then " +
            "    local t = redis.call('TIME') " +
            "    redis.call('zadd', KEYS[1], ARGV[1], t[1] .. '-' .. t[2]) " +
            "    redis.call('expire', KEYS[1], ARGV[4]) " +
            "    return 1 " +
            "else " +
            "    return 0 " +
            "end";

    /**
     * 判断是否允许通过。
     *
     * @param key     限流 key
     * @param limit   窗口最大请求数
     * @param window  窗口时长
     * @param unit    窗口单位
     * @return true 表示允许通过
     */
    public boolean allow(String key, int limit, long window, TimeUnit unit) {
        long windowMillis = unit.toMillis(window);
        long now = Instant.now().toEpochMilli();
        long windowStart = now - windowMillis;
        long expireSeconds = Math.max(unit.toSeconds(window), 1);

        try {
            DefaultRedisScript<Long> script = new DefaultRedisScript<>();
            script.setScriptText(SLIDE_WINDOW_SCRIPT);
            script.setResultType(Long.class);
            Long result = stringRedisTemplate.execute(script,
                    Collections.singletonList(key),
                    String.valueOf(now),
                    String.valueOf(windowStart),
                    String.valueOf(limit),
                    String.valueOf(expireSeconds));
            return Long.valueOf(1L).equals(result);
        } catch (Exception e) {
            // 安全优先：限流存储不可用时拒绝请求（失败关闭），避免绕过登录防爆破与写接口限流
            log.error("限流判断异常，按失败关闭处理: key={}", key, e);
            return false;
        }
    }
}

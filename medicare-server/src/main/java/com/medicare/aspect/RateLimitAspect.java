package com.medicare.aspect;

import com.medicare.annotation.RateLimit;
import com.medicare.common.RateLimiter;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.exception.RateLimitException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.concurrent.TimeUnit;
import java.util.Set;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * {@link RateLimit} 限流注解切面。
 */
@Aspect
@Component
@RequiredArgsConstructor
public class RateLimitAspect {

    private final RateLimiter rateLimiter;
    private final CurrentUserProvider currentUserProvider;

    /** 受信任反向代理地址（逗号分隔）。仅当直连对端是受信代理时才采纳 X-Forwarded-For / X-Real-IP */
    @Value("${medicare.rate-limit.trusted-proxies:}")
    private String trustedProxies = "";

    @Around("@within(rateLimit) || @annotation(rateLimit)")
    public Object around(ProceedingJoinPoint point, RateLimit rateLimit) throws Throwable {
        if (rateLimit == null) {
            return point.proceed();
        }

        String key = buildKey(rateLimit);
        boolean allowed = rateLimiter.allow(key, rateLimit.limit(), rateLimit.window(), rateLimit.unit());
        if (!allowed) {
            throw new RateLimitException(rateLimit.message());
        }
        return point.proceed();
    }

    private String buildKey(RateLimit rateLimit) {
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return rateLimit.prefix() + "default";
        }
        HttpServletRequest request = attributes.getRequest();
        String dimension;
        if (rateLimit.type() == RateLimit.Type.USER) {
            Long userId = currentUserProvider.currentUserIdOrNull();
            dimension = userId != null ? "u:" + userId : "ip:" + getClientIp(request);
        } else {
            dimension = "ip:" + getClientIp(request);
        }
        return rateLimit.prefix() + request.getRequestURI() + ":" + dimension;
    }

    private String getClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        Set<String> trusted = parseTrustedProxies();
        if (!trusted.contains(remoteAddr)) {
            // 直连客户端伪造的转发头一律忽略，使用 TCP 对端地址
            return remoteAddr;
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            // 从右向左跳过受信代理，取第一个不受信的地址；无合法地址则回退直连对端
            String[] hops = xff.split(",");
            for (int i = hops.length - 1; i >= 0; i--) {
                String hop = hops[i].trim();
                if (!isPlausibleIp(hop)) {
                    continue;
                }
                if (trusted.contains(hop)) {
                    continue;
                }
                return hop;
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (isPlausibleIp(realIp) && !trusted.contains(realIp.trim())) {
            return realIp.trim();
        }
        return remoteAddr;
    }

    private Set<String> parseTrustedProxies() {
        if (trustedProxies == null || trustedProxies.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(trustedProxies.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    private static boolean isPlausibleIp(String raw) {
        if (raw == null) {
            return false;
        }
        String ip = raw.trim();
        if (ip.isEmpty() || ip.length() > 45) {
            return false;
        }
        boolean ipv4 = ip.matches("[0-9a-fA-F:.]+") && ip.contains(".");
        boolean ipv6 = ip.matches("[0-9a-fA-F]{2,}:[0-9a-fA-F:]+");
        return ipv4 || ipv6;
    }
}

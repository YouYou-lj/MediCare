package com.medicare.platform.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 为每个请求确定 traceId，写入 MDC({@value #MDC_KEY}) 与响应头 {@value #HEADER}。
 * 透传 {@code X-Request-Id} 时只接受 {@code [A-Za-z0-9._-]{1,64}}（防日志注入），否则生成 UUID；
 * finally 清理 MDC，避免线程复用串号。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** 请求/响应头名称 */
    public static final String HEADER = "X-Request-Id";

    /** MDC 与日志 pattern 中的 key */
    public static final String MDC_KEY = "traceId";

    /** 允许透传的 traceId 形态；其他一律重新生成，避免换行/控制字符污染日志 */
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceId = resolveTraceId(request.getHeader(HEADER));
        MDC.put(MDC_KEY, traceId);
        response.setHeader(HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /** 读取当前请求的 traceId（非 web 线程或过滤器之前返回 null） */
    public static String currentTraceId() {
        return MDC.get(MDC_KEY);
    }

    /** 首选合法入参，否则生成新值 */
    static String resolveTraceId(String incoming) {
        if (incoming != null && SAFE_TRACE_ID.matcher(incoming).matches()) {
            return incoming;
        }
        return UUID.randomUUID().toString();
    }
}

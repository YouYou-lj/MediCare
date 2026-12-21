package com.medicare.platform.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * CSRF Token 响应头过滤器 —— 把当前请求的 CSRF token 以 {@value #HEADER} 响应头返回。
 * <p>
 * 为什么需要它：`XSRF-TOKEN` Cookie 设为 HttpOnly（防 XSS 读取），SPA 无法用 JS 读 Cookie；
 * 前端改为从任意响应头读取 token，再以同名请求头回传。跨域开发时由 local profile 的 CORS
 * `exposedHeaders` 放行该头。
 * <p>
 * 必须挂在 {@link org.springframework.security.web.csrf.CsrfFilter} 之后：此时 token 属性已就绪，
 * 调用 {@code getToken()} 会触发 cookie 生成/下发，且对匿名请求同样工作（登录前即可拿到 token）。
 */
public class CsrfTokenHeaderFilter extends OncePerRequestFilter {

    /** 请求头与响应头同名（Spring Security 默认的 headerName） */
    public static final String HEADER = "X-XSRF-TOKEN";

    /** CookieCsrfTokenRepository 默认的参数名，作为属性名兜底 */
    private static final String CSRF_PARAMETER_ATTRIBUTE = "_csrf";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        CsrfToken token = resolveToken(request);
        if (token != null && !response.isCommitted()) {
            response.setHeader(HEADER, token.getToken());
        }
        filterChain.doFilter(request, response);
    }

    private CsrfToken resolveToken(HttpServletRequest request) {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (token == null) {
            token = (CsrfToken) request.getAttribute(CSRF_PARAMETER_ATTRIBUTE);
        }
        return token;
    }
}

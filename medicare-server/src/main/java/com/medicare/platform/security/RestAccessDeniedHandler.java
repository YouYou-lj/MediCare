package com.medicare.platform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.platform.web.ErrorCode;
import com.medicare.platform.web.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 已认证但无权限 —— 返回 JSON 403（含 CSRF 校验失败场景）。
 * <p>
 * CSRF 失败统一提示「请求校验失败」，不暴露 token 细节；授权失败提示「无权访问该资源」。
 */
@Slf4j
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    public RestAccessDeniedHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void handle(HttpServletRequest request,
                       HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        boolean csrfFailure = accessDeniedException instanceof CsrfException;
        log.warn("访问被拒绝: {} {} csrfFailure={}", request.getMethod(), request.getRequestURI(), csrfFailure);
        write(response, csrfFailure ? "请求校验失败，请刷新页面后重试" : "无权访问该资源");
    }

    private void write(HttpServletResponse response, String message) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(ErrorCode.FORBIDDEN.httpStatus());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), Result.fail(ErrorCode.FORBIDDEN, message));
    }
}

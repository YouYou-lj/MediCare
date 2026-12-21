package com.medicare.platform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.platform.web.ErrorCode;
import com.medicare.platform.web.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import lombok.extern.slf4j.Slf4j;

/**
 * 未认证入口 —— 返回 JSON 401，绝不重定向到登录页（SPA 需要可编程的 401）。
 * <p>
 * 响应体与其它接口一致：{@code {code:401, message, data:null, traceId}}。
 */
@Slf4j
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    public RestAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        log.debug("未认证请求被拒绝: {} {}", request.getMethod(), request.getRequestURI());
        write(response, ErrorCode.UNAUTHORIZED, "未登录或登录已过期");
    }

    private void write(HttpServletResponse response, ErrorCode errorCode, String message) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(errorCode.httpStatus());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), Result.fail(errorCode, message));
    }
}

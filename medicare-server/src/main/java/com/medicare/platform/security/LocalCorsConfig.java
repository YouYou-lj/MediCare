package com.medicare.platform.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * CORS 配置 —— 仅 {@code local} profile 生效（ADR-003）。
 * <p>
 * 生产同源部署（nginx 同时服务 SPA 与 /api），不需要任何 CORS 头；
 * 本机开发时前端跑在 localhost 任意端口，需要带凭据的跨域。
 * 该 Bean 存在时 {@code http.cors()} 才会真正下发 CORS 头。
 */
@Configuration
@Profile("local")
public class LocalCorsConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(List.of(
                "http://localhost:*",
                "http://127.0.0.1:*",
                "http://[::1]:*"
        ));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        // 前端需要读取统一响应头里的 traceId 与 CSRF token
        configuration.setExposedHeaders(List.of("X-Request-Id", CsrfTokenHeaderFilter.HEADER));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }
}

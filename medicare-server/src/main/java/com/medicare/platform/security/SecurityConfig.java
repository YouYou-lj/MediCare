package com.medicare.platform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.security.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

/**
 * Spring Security 过滤链：deny-by-default。认证靠服务端会话 Cookie，授权靠方法级
 * {@code @PreAuthorize}；CSRF 用 {@code X-XSRF-TOKEN}（登录接口因尚无 token 而豁免）。
 * 白名单每新增一条都必须写理由并同步授权矩阵测试：
 * <ol>
 *   <li>{@code /api/auth/login}：登录入口，用户此时必然未认证；</li>
 *   <li>{@code /actuator/health}：容器/负载均衡健康检查（A2 镜像 healthcheck 依赖）；</li>
 *   <li>{@code /error}：Spring Boot 错误分发，若不豁免会把原始错误改写成 401，掩盖真实故障；</li>
 *   <li>静态资源与 SPA 入口：nginx 同源部署时由本服务兜底；不含任何业务数据。</li>
 * </ol>
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public RestAuthenticationEntryPoint restAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return new RestAuthenticationEntryPoint(objectMapper);
    }

    @Bean
    public RestAccessDeniedHandler restAccessDeniedHandler(ObjectMapper objectMapper) {
        return new RestAccessDeniedHandler(objectMapper);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CurrentUserProvider currentUserProvider,
            RestAuthenticationEntryPoint authenticationEntryPoint,
            RestAccessDeniedHandler accessDeniedHandler,
            @Value("${TLS_ENABLED:false}") boolean tlsEnabled) throws Exception {

        CookieCsrfTokenRepository csrfTokenRepository = new CookieCsrfTokenRepository();
        // XSRF-TOKEN Cookie 不允许 JS 读取（防 XSS）；前端从响应头 X-XSRF-TOKEN 取 token
        csrfTokenRepository.setCookieCustomizer(builder -> builder
                .path("/")
                .httpOnly(true)
                .sameSite("Lax")
                .secure(tlsEnabled));
        // 说明：Spring Security 6.2 的 CookieCsrfTokenRepository 最终调用 addCookie(jakarta Client Cookie)，
        // 该类型不携带 SameSite（库限制）；SameSite=Lax 由会话 Cookie 配置生效，
        // CSRF 的主要防护来自「自定义请求头 X-XSRF-TOKEN」——跨站无法伪造该头。

        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        // 使用原样 token（非 XOR 掩码），让 SPA 能直接回传响应头里的值
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        // 登录前不可能持有 token，仅对登录入口豁免；其余写请求一律校验
                        .ignoringRequestMatchers(new AntPathRequestMatcher("/api/auth/login", HttpMethod.POST.name())))
                // CORS 仅 local profile 提供 CorsConfigurationSource；生产同源部署不加 CORS 头
                .cors(Customizer.withDefaults())
                // 默认 SessionManagementFilter 会在「请求中途建立 Authentication」时执行
                // ChangeSessionIdAuthenticationStrategy，并把 SecurityContext 写进 Session：
                // 登录后的第一个请求会轮换会话 id（并发请求互相踢出），也违背
                // “Session 只存 userId + securityVersion”的设计。认证完全由
                // SessionAuthenticationFilter 负责，这里关闭默认会话管理。
                .sessionManagement(AbstractHttpConfigurer::disable)
                // 关掉重定向式登录/登出：401/403 全部走 JSON handler
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                // 不把 SecurityContext 写入 Session（Session 只留 userId + securityVersion）
                .securityContext(context -> context.requireExplicitSave(true))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(auth -> auth
                        // CORS 预检不带凭据，必须放行
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // 登录入口（理由见类注释）
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        // 健康检查（A2 镜像 healthcheck；actuator 依赖由 A 线按需引入）
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // 错误分发（否则原始 4xx/5xx 会被改写成 401）
                        .requestMatchers("/error").permitAll()
                        // 静态资源：CSS/JS/图片/favicon/webjars
                        .requestMatchers(PathRequest.toStaticResources().atCommonLocations()).permitAll()
                        // SPA 入口页（不含业务数据）
                        .requestMatchers("/", "/index.html", "/favicon.ico").permitAll()
                        // 其余一律要求认证；具体角色由 @PreAuthorize 决定
                        .anyRequest().authenticated())
                // 会话 → Authentication 的翻译（含吊销判定）
                .addFilterAfter(new SessionAuthenticationFilter(currentUserProvider), SecurityContextHolderFilter.class)
                // 把 CSRF token 暴露成响应头，供 SPA 读取
                .addFilterAfter(new CsrfTokenHeaderFilter(), CsrfFilter.class);

        return http.build();
    }
}

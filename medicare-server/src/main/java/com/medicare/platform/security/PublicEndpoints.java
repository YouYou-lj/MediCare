package com.medicare.platform.security;

import org.springframework.util.AntPathMatcher;

import java.util.List;

/**
 * 公开端点白名单 —— 与 {@link SecurityConfig} 中 {@code permitAll} 的请求匹配规则一一对应。
 * <p>
 * 用途：
 * <ol>
 *   <li>{@code AuthorizationMatrixTest} 自动枚举全部 handler，据此判定哪些 handler 允许匿名访问，
 *       其余 handler 必须带 {@code @PreAuthorize}；</li>
 *   <li>同一个测试会<b>双向</b>校验本清单与真实 {@code SecurityFilterChain} 的放行行为一致：
 *       白名单里的路径必须真的被放行，未列入白名单的 handler 匿名访问必须 401。
 *       任一侧漂移都会让 CI 红。</li>
 * </ol>
 * 新增公开端点必须同时改这里与 {@code SecurityConfig}，并写清理由 —— 没有理由的豁免不允许存在。
 */
public final class PublicEndpoints {

    /**
     * 一条公开端点。
     *
     * @param method  HTTP 方法；{@code null} 表示不限方法（等价于 {@code requestMatchers(String...)} 的语义）
     * @param pattern Ant 风格路径模式，与 {@code SecurityConfig} 里的写法逐字一致
     * @param reason  为什么允许匿名访问（必填，供评审与回归时核对）
     */
    public record Entry(String method, String pattern, String reason) {
    }

    /** 与 {@code SecurityConfig#securityFilterChain} 的 permitAll 规则逐条对应 */
    public static final List<Entry> ALL = List.of(
            // CORS 预检不携带凭据，必须放行
            new Entry("OPTIONS", "/**", "CORS 预检请求不携带凭据"),
            // 登录入口：此时用户必然未认证，且该路径是唯一被 CSRF 豁免的写接口
            new Entry("POST", "/api/auth/login", "登录入口：用户此时必然未认证"),
            // 容器/负载均衡健康检查（A2 镜像 healthcheck 依赖）
            new Entry(null, "/actuator/health", "容器/负载均衡健康检查"),
            new Entry(null, "/actuator/health/**", "健康检查子路径"),
            // Spring Boot 错误分发；不豁免会把原始 4xx/5xx 改写成 401
            new Entry(null, "/error", "Spring Boot 错误分发"),
            // 静态资源：SecurityConfig 用 PathRequest.toStaticResources().atCommonLocations()
            new Entry(null, "/css/**", "静态资源 CSS"),
            new Entry(null, "/js/**", "静态资源 JS"),
            new Entry(null, "/images/**", "静态资源图片"),
            new Entry(null, "/webjars/**", "静态资源 webjars"),
            new Entry(null, "/favicon.*", "站点图标"),
            new Entry(null, "/*/icon-*", "移动端图标（common locations 之一）"),
            // SPA 入口页：nginx 同源部署时由本服务兜底，不含任何业务数据
            new Entry(null, "/", "SPA 入口页（不含业务数据）"),
            new Entry(null, "/index.html", "SPA 入口页（不含业务数据）"),
            new Entry(null, "/favicon.ico", "站点图标")
    );

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private PublicEndpoints() {
        // 常量类禁止实例化
    }

    /**
     * 该 HTTP 方法 + 路径是否允许匿名访问（Ant 语义匹配）。
     * <p>
     * {@code httpMethod == null} 表示 handler 不限方法：此时只有「不限方法」的放行规则才能覆盖它，
     * 不能因为某一条更具体的方法规则（例如 OPTIONS {@code /**}）就误判为公开。
     */
    public static boolean isPublic(String httpMethod, String path) {
        for (Entry entry : ALL) {
            if (!MATCHER.match(entry.pattern(), path)) {
                continue;
            }
            if (entry.method() == null) {
                return true;
            }
            if (httpMethod != null && entry.method().equalsIgnoreCase(httpMethod)) {
                return true;
            }
        }
        return false;
    }
}

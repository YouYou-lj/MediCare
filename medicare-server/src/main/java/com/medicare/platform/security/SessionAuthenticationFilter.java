package com.medicare.platform.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * 会话认证过滤器 —— 把「Session 中的 userId + securityVersion」翻译成 Spring Security 的 Authentication。
 * <p>
 * 规则：
 * <ol>
 *   <li>Session 中没有 userId → 匿名放行，由后续授权规则决定 401；</li>
 *   <li>有 userId 但用户不存在/已停用，或 securityVersion 与会话不一致 → 立即吊销会话（invalidate）并匿名放行 → 401；</li>
 *   <li>版本一致 → 用数据库加载的权威用户建立 Authentication，权限来自 {@link CurrentUser#authorities()}。</li>
 * </ol>
 * 本过滤器不持久化 SecurityContext（{@code requireExplicitSave}），Session 里始终只有 userId + securityVersion。
 */
@Slf4j
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    /** Session 属性：用户 id */
    public static final String SESSION_USER_ID = "medicare.auth.userId";

    /** Session 属性：登录时的安全版本号 */
    public static final String SESSION_SECURITY_VERSION = "medicare.auth.securityVersion";

    private final CurrentUserProvider currentUserProvider;

    public SessionAuthenticationFilter(CurrentUserProvider currentUserProvider) {
        this.currentUserProvider = currentUserProvider;
    }

    /**
     * SSE（SseEmitter）完成时会触发一次 ASYNC 分派。默认 OncePerRequestFilter 跳过异步分派，
     * 导致 Spring Security 6 的 AuthorizationFilter 在异步分派时拿不到 SecurityContext，
     * 对已提交的流式响应抛 AccessDenied → 客户端收到 ERR_INCOMPLETE_CHUNKED_ENCODING。
     * 会话认证必须同样作用于 ASYNC/ERROR 分派。
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            authenticate(request, session);
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(HttpServletRequest request, HttpSession session) {
        Object rawUserId = session.getAttribute(SESSION_USER_ID);
        if (rawUserId == null) {
            return;
        }
        Object rawVersion = session.getAttribute(SESSION_SECURITY_VERSION);
        if (!(rawUserId instanceof Number userIdNumber) || !(rawVersion instanceof Number versionNumber)) {
            revoke(session, "会话字段不完整");
            return;
        }
        long userId = userIdNumber.longValue();
        long sessionVersion = versionNumber.longValue();

        Optional<CurrentUser> currentUser = currentUserProvider.find(userId);
        if (currentUser.isEmpty()) {
            revoke(session, "用户不存在或已停用 userId=" + userId);
            return;
        }
        if (currentUser.get().securityVersion() != sessionVersion) {
            revoke(session, "安全版本不一致 userId=" + userId);
            return;
        }

        CurrentUser user = currentUser.get();
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(user, null, user.authorities());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private void revoke(HttpSession session, String reason) {
        log.info("会话已吊销：{}", reason);
        SecurityContextHolder.clearContext();
        try {
            session.invalidate();
        } catch (IllegalStateException ignored) {
            // 会话已被并发请求销毁，忽略
        }
    }
}

package com.medicare.identity.api;

import com.medicare.annotation.RateLimit;
import com.medicare.identity.domain.SysUser;
import com.medicare.exception.BusinessException;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.security.SessionAuthenticationFilter;
import com.medicare.platform.web.Result;
import com.medicare.identity.app.SysUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证控制器 — 登录 / 登出 / 获取当前用户（ADR-003 会话式认证）。
 * <p>
 * 登录成功时 Session 只写入 {@code userId} 与 {@code securityVersion} 两个属性；
 * 角色、状态与吊销版本均由 {@link CurrentUserProvider} 每请求按 DB 重载（本地缓存 TTL 5s），
 * 因此停用/降权/改密后旧会话在下一请求即失效，多实例最迟一个 TTL 收敛。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "认证管理", description = "认证管理相关接口")
public class AuthController {

    private final SysUserService sysUserService;
    private final CurrentUserProvider currentUserProvider;

    /**
     * 登录 — 校验账密后建立会话。
     * <p>口令一律按 BCrypt 校验，由 {@link SysUserService#login} 负责；
     * 非 BCrypt 存储（含历史明文残留）一律登录失败，不做降级比较。
     */
    @PostMapping("/login")
    @RateLimit(limit = 10, window = 60, message = "登录尝试过于频繁，请稍后再试")
    @Operation(summary = "用户登录")
    public Result<SysUser> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        SysUser user = sysUserService.login(request.getUsername(), request.getPassword());
        // 会话里写的版本必须来自 DB 最新值：缓存可能还是别的节点 bump 之前的旧版本，
        // 那样用户「刚改完密码重新登录」后会在本节点缓存刷新时被当成旧会话踢掉。
        currentUserProvider.invalidate(user.getId());
        CurrentUser currentUser = currentUserProvider.find(user.getId())
                .orElseThrow(() -> new BusinessException(401, "账号已被禁用"));
        startSession(httpRequest, currentUser);
        // 返回脱敏副本：不能直接改缓存/托管实体，避免把密码清空写回缓存或持久化上下文
        return Result.ok(safeUser(user));
    }

    /** 登出 — 销毁会话并清空安全上下文 */
    @PostMapping("/logout")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "用户登出")
    public Result<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return Result.ok();
    }

    /**
     * 获取当前登录用户信息（前端刷新页面后恢复登录态）。
     * <p>未登录/会话已吊销时由安全过滤链返回 401；此处从数据库重读，保证信息最新。
     */
    @GetMapping("/current")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "获取当前登录用户信息")
    public Result<SysUser> current() {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        return Result.ok(safeUser(sysUserService.findById(currentUser.id())));
    }

    /** 返回给前端的用户副本：密码恒为空，其余字段与实体一致 */
    private static SysUser safeUser(SysUser user) {
        SysUser copy = new SysUser();
        copy.setId(user.getId());
        copy.setCode(user.getCode());
        copy.setUsername(user.getUsername());
        copy.setRealName(user.getRealName());
        copy.setRole(user.getRole());
        copy.setStatus(user.getStatus());
        copy.setSuperAdmin(user.getSuperAdmin());
        copy.setDoctorId(user.getDoctorId());
        copy.setCreateTime(user.getCreateTime());
        copy.setUpdateTime(user.getUpdateTime());
        copy.setPassword(null);
        return copy;
    }

    /**
     * 建立新会话：先销毁旧会话（防会话固定），再只写 userId + securityVersion。
     */
    private void startSession(HttpServletRequest request, CurrentUser currentUser) {
        HttpSession existing = request.getSession(false);
        if (existing != null) {
            existing.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute(SessionAuthenticationFilter.SESSION_USER_ID, currentUser.id());
        session.setAttribute(SessionAuthenticationFilter.SESSION_SECURITY_VERSION, currentUser.securityVersion());
    }
}

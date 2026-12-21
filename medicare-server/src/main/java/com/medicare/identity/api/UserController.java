package com.medicare.identity.api;

import com.medicare.identity.domain.SysUser;
import com.medicare.exception.BusinessException;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import com.medicare.platform.web.Result;
import com.medicare.identity.app.SysUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 用户管理控制器 — 系统用户 CRUD + 修改密码。
 * <p>
 * 用户角色：admin / doctor / pharmacist；创建时密码经 BCrypt 加密后存储；
 * 修改密码限制只能改自己的，需要验证旧密码。
 * <p>
 * 特权判断一律基于 {@code sys_user.super_admin} 数据库标志位（{@link SysUser#isSuperAdmin()}），
 * 不再使用 {@code id == 1L} 或用户名硬编码。
 */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "用户管理", description = "用户管理相关接口")
public class UserController {

    private final SysUserService sysUserService;
    private final CurrentUserProvider currentUserProvider;

    /** 用户分页列表 — 返回当前页用户（密码置空） */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "查询用户列表")
    public Result<PageResponse<SysUser>> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        PageResponse<SysUser> result = sysUserService.list(PageQuery.of(page, size));
        result.items().forEach(u -> u.setPassword(null));
        return Result.ok(result);
    }

    /** 创建用户 — 密码 BCrypt 加密 + 用户名唯一性校验；superAdmin 恒为 false（DTO 无该字段） */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "新增用户")
    public Result<SysUser> create(@Valid @RequestBody UserCreateRequest request) {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        SysUser user = toEntity(request);
        // 非超级管理员禁止创建管理员账号
        if (!currentUser.superAdmin() && SysUser.ROLE_ADMIN.equals(user.getRole())) {
            throw new BusinessException(403, "只有主管理员可以创建管理员账号");
        }
        SysUser created = sysUserService.create(user);
        created.setPassword(null);
        return Result.ok(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "更新用户")
    public Result<SysUser> update(@PathVariable Long id, @Valid @RequestBody UserUpdateRequest request) {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        SysUser user = toEntity(request);
        // 更新语义：未传 role 表示保持原角色（toEntity 的 create 默认 doctor 不能泄漏到 update）
        user.setRole(request.getRole());
        // 更新语义：未传 status（null）表示保持原状态；不能沿用 create 的默认启用 1
        user.setStatus(request.getStatus());
        String checkMsg = checkUserEditPermission(currentUser, id, user.getRole());
        if (checkMsg != null) {
            throw new BusinessException(403, checkMsg);
        }
        SysUser updated = sysUserService.update(id, user);
        updated.setPassword(null);
        return Result.ok(updated);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "删除用户")
    public Result<Void> delete(@PathVariable Long id) {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        String checkMsg = checkUserDeletePermission(currentUser, id);
        if (checkMsg != null) {
            throw new BusinessException(403, checkMsg);
        }
        sysUserService.delete(id);
        return Result.ok();
    }

    /** 校验当前用户是否有权修改目标用户 */
    private String checkUserEditPermission(CurrentUser currentUser, Long targetId, String newRole) {
        if (currentUser.superAdmin()) {
            return null; // 超级管理员可修改任意用户
        }
        SysUser target = sysUserService.findById(targetId);
        // 禁止修改超级管理员
        if (target.isSuperAdmin()) {
            return "无权修改主管理员";
        }
        // 管理员之间不能相互修改
        if (SysUser.ROLE_ADMIN.equals(target.getRole())) {
            return "无权修改其他管理员";
        }
        // 非超级管理员不能将普通用户提升为管理员
        if (SysUser.ROLE_ADMIN.equals(newRole) && !SysUser.ROLE_ADMIN.equals(target.getRole())) {
            return "只有主管理员可以将用户设置为管理员";
        }
        return null;
    }

    /** 校验当前用户是否有权删除目标用户 */
    private String checkUserDeletePermission(CurrentUser currentUser, Long targetId) {
        if (currentUser.superAdmin()) {
            return null; // 超级管理员可删除任意用户（超级管理员自身由 service 层拦截）
        }
        SysUser target = sysUserService.findById(targetId);
        if (target.isSuperAdmin()) {
            return "无权删除主管理员";
        }
        if (SysUser.ROLE_ADMIN.equals(target.getRole())) {
            return "无权删除其他管理员";
        }
        return null;
    }

    /** 修改密码 — 只能改自己的密码，需验证旧密码；成功后旧会话全部失效 */
    @PutMapping("/{id}/password")
    @Operation(summary = "修改密码")
    public Result<Void> changePassword(@PathVariable Long id,
                                       @Valid @RequestBody ChangePasswordRequest request) {
        CurrentUser currentUser = currentUserProvider.requireCurrent();
        // 只能改自己的密码
        if (!currentUser.id().equals(id)) {
            throw new BusinessException(403, "只能修改自己的密码");
        }
        sysUserService.changePassword(id, request.getOldPassword(), request.getNewPassword());
        return Result.ok();
    }

    /** 创建请求 → 实体：只映射 DTO 字段；id/code/superAdmin/createTime 一律保持服务端默认 */
    private static SysUser toEntity(UserCreateRequest request) {
        SysUser user = toEntity(request.getUsername(), request.getRealName(), request.getRole(),
                request.getStatus(), request.getDoctorId());
        user.setPassword(request.getPassword());
        return user;
    }

    /** 更新请求 → 实体：密码不在此处修改（走 /password 接口），superAdmin 不可写 */
    private static SysUser toEntity(UserUpdateRequest request) {
        return toEntity(request.getUsername(), request.getRealName(), request.getRole(),
                request.getStatus(), request.getDoctorId());
    }

    /** role/status 缺省值沿用实体默认（doctor / 1），保持改造前「未传即默认」的语义 */
    private static SysUser toEntity(String username, String realName, String role, Integer status, Long doctorId) {
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setRealName(realName);
        user.setRole(role == null ? SysUser.ROLE_DOCTOR : role);
        user.setStatus(status == null ? 1 : status);
        user.setDoctorId(doctorId);
        return user;
    }
}

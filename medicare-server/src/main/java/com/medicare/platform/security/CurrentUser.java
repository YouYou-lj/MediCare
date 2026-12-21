package com.medicare.platform.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 当前请求的权威用户快照 —— 由 {@link CurrentUserProvider} 从数据库加载，作为 SecurityContext 的 principal。
 * <p>
 * 只承载授权必需字段；{@code securityVersion} 是会话吊销的比较基准：
 * 会话里存的是登录时的版本，每次请求与快照版本比对，不一致即判定为已吊销。
 * <p>
 * {@code superAdmin} 来自 {@code sys_user.super_admin} 数据库标志位，取代历史 {@code id == 1L} 判断。
 *
 * @param id              用户 id
 * @param username        登录名
 * @param realName        姓名（展示用）
 * @param role            业务角色；未知角色为 {@code null}（fail-closed）
 * @param superAdmin      是否超级管理员（DB 标志位）
 * @param securityVersion 会话吊销版本号（来自 {@code sys_user.security_version} 的权威值）
 * @param doctorId        绑定的医生档案 id（可空）
 */
public record CurrentUser(
        Long id,
        String username,
        String realName,
        Role role,
        boolean superAdmin,
        long securityVersion,
        Long doctorId
) implements Serializable {

    /** 超级管理员权限名（由 DB 标志位派生，不是 role 列的值） */
    public static final String SUPER_ADMIN_AUTHORITY = "ROLE_SUPER_ADMIN";

    /**
     * 由身份快照构造请求期用户（端口反转后不依赖 identity 实体）。
     * <p>
     * 停用判定已在 {@link CurrentUserProvider} 完成；版本直接取快照里的 DB 权威值。
     * 这里只做角色解析与字段映射。
     */
    public static CurrentUser from(UserSnapshot snapshot) {
        return new CurrentUser(
                snapshot.id(),
                snapshot.username(),
                snapshot.realName(),
                Role.from(snapshot.role()).orElse(null),
                snapshot.superAdmin(),
                snapshot.securityVersion(),
                snapshot.doctorId()
        );
    }

    /** 授予 Spring Security 的权限：业务角色 + 可选的超级管理员 */
    public List<GrantedAuthority> authorities() {
        List<GrantedAuthority> authorities = new ArrayList<>(2);
        if (role != null) {
            authorities.add(new SimpleGrantedAuthority(role.authority()));
        }
        if (superAdmin) {
            authorities.add(new SimpleGrantedAuthority(SUPER_ADMIN_AUTHORITY));
        }
        return List.copyOf(authorities);
    }

    /** 角色字面量（写入提示词/日志时使用，未知角色返回 unknown） */
    public String roleValue() {
        return role == null ? "unknown" : role.value();
    }
}

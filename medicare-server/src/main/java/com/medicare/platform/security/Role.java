package com.medicare.platform.security;

import java.util.Optional;

/**
 * 业务角色。数据库存小写（admin/doctor/pharmacist…），Spring Security 用 ROLE_ 前缀。
 * 未知角色解析为 {@code null}，由调用方 fail-closed 处理。
 */
public enum Role {

    ADMIN("admin"),
    DOCTOR("doctor"),
    PHARMACIST("pharmacist");

    private final String value;

    Role(String value) {
        this.value = value;
    }

    /** 数据库中存储的角色字面量（用于 {@code sys_user.role} 比较与提示文案） */
    public String value() {
        return value;
    }

    /** Spring Security 权限名 */
    public String authority() {
        return "ROLE_" + name();
    }

    /** 解析数据库角色值；未知角色返回空（fail-closed：不授予任何业务角色权限） */
    public static Optional<Role> from(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        for (Role role : values()) {
            if (role.value.equalsIgnoreCase(raw.trim())) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }
}

package com.medicare.identity.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 系统用户实体
 */
@Data
@Entity
@Table(name = "sys_user")
public class SysUser implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_DOCTOR = "doctor";
    public static final String ROLE_PHARMACIST = "pharmacist";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 32, unique = true)
    private String code;

    @Column(nullable = false, length = 50, unique = true)
    private String username;

    @Column(nullable = false, length = 100)
    private String password;

    @Column(name = "real_name", length = 50)
    private String realName;

    @Column(length = 20)
    private String role = ROLE_DOCTOR;

    @Column(nullable = false)
    private Integer status = 1;

    /**
     * 超级管理员标志位（替代历史 {@code id == 1L} 的硬编码特权判断）。
     * <p>
     * 由数据库 {@code sys_user.super_admin} 维护，不通过任何接口开放修改。
     */
    @Column(name = "super_admin", nullable = false)
    private Boolean superAdmin = false;

    @Column(name = "doctor_id")
    private Long doctorId;

    /**
     * 会话吊销版本（V8 落库）：改密/停用/角色变更/删除时原子 +1，旧会话下一请求失效。
     * <p>
     * 只允许 {@code SysUserRepository.bumpSecurityVersion} 的原子 UPDATE 写入；
     * insertable/updatable=false 让 Hibernate 永不回写本列 —— 否则「读旧实体-保存」
     * 会把并发 bump 覆盖回旧值，多实例下等于吊销丢失。平台内部状态，不进 API 响应。
     */
    @JsonIgnore
    @Column(name = "security_version", nullable = false, insertable = false, updatable = false)
    private long securityVersion;

    @Column(name = "create_time", updatable = false, insertable = false)
    private LocalDateTime createTime;

    @Column(name = "update_time", insertable = false, updatable = false)
    private LocalDateTime updateTime;

    public boolean isAdmin() { return ROLE_ADMIN.equals(role); }
    public boolean isSuperAdmin() { return Boolean.TRUE.equals(superAdmin); }
    public boolean isDoctor() { return ROLE_DOCTOR.equals(role); }
    public boolean isPharmacist() { return ROLE_PHARMACIST.equals(role); }
}

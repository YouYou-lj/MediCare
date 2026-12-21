package com.medicare.platform.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 审计事件实体 —— 映射 {@code audit_event}（V3 迁移，只追加不改不删）。
 * <p>
 * 列类型严格按 {@code V3__audit_event.sql} 文件头的约定：
 * <ul>
 *   <li>{@code entity_id} 是 {@code varchar(64)}（多态：主键或业务编号），不是 bigint；</li>
 *   <li>{@code actor_user_id} / {@code patient_id} 是 bigint unsigned → {@link Long}；</li>
 *   <li>{@code occurred_at} 是 {@code datetime(3)} → {@link LocalDateTime}（写库前截断到毫秒）；</li>
 *   <li>{@code detail_json} 是 MySQL {@code JSON} → {@link String} + {@code @JdbcTypeCode(SqlTypes.JSON)}；</li>
 *   <li>{@code prev_hash} / {@code hash} 是 {@code varchar(64)}（不是 CHAR，CHAR 与 Hibernate validate 不等价）。</li>
 * </ul>
 * 不建外键：审计记录必须比被审计对象活得久（用户/患者删除后仍可追溯）。
 */
@Data
@Entity
@Table(name = "audit_event")
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 事件发生时间：写库前截断到毫秒，保证哈希链在「内存值 ↔ datetime(3) 回读值」之间可复算 */
    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    /** 操作人 sys_user.id；系统/匿名动作为空 */
    @Column(name = "actor_user_id")
    private Long actorUserId;

    /** 操作时角色快照：admin / doctor / pharmacist / system */
    @Column(name = "actor_role", length = 32)
    private String actorRole;

    /** 动作：LOGIN / PATIENT_DELETE / PRESCRIPTION_DISPENSE / ... */
    @Column(nullable = false, length = 64)
    private String action;

    /** 实体类型：patient / medical_record / prescription / ... */
    @Column(name = "entity_type", length = 64)
    private String entityType;

    /** 实体标识（主键或业务编号，多态字符串） */
    @Column(name = "entity_id", length = 64)
    private String entityId;

    /** 涉及患者 ID（PHI 追溯） */
    @Column(name = "patient_id")
    private Long patientId;

    /** 请求链路 ID（MDC traceId） */
    @Column(name = "request_id", length = 64)
    private String requestId;

    /** 客户端 IP（IPv4/IPv6） */
    @Column(length = 45)
    private String ip;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    /** 结果：SUCCESS / FAILURE / DENIED */
    @Column(nullable = false, length = 16)
    private String outcome = AuditOutcome.SUCCESS.name();

    /** 变更字段名与脱敏值（JSON；不存完整病历内容） */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "detail_json")
    private String detailJson;

    /** 前一条事件的哈希（SHA-256 hex） */
    @Column(name = "prev_hash", length = 64)
    private String prevHash;

    /** 本条事件哈希：SHA-256(prevHash + 规范化字段) */
    @Column(length = 64)
    private String hash;
}

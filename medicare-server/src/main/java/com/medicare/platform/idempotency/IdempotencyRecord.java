package com.medicare.platform.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 幂等键记录 —— 映射 {@code idempotency_key}（V6 迁移，只由 {@link IdempotencyService} 写入）。
 * <p>
 * 唯一性 = {@code (user_id, endpoint, client_key)}：不同用户/不同接口各自隔离，
 * 同一 Key 在唯一键上冲突时才进入「重放/重复请求」判定。
 * <ul>
 *   <li>{@code request_hash} 列是 {@code char(64)}（定长十六进制），实体用 {@code CHAR} 类型码匹配；</li>
 *   <li>{@code response_body} 是 JSON 列，存首次响应的完整 {@code Result} 信封（含原 traceId）；</li>
 *   <li>{@code created_at} 由数据库默认值填充（{@code insertable=false}）。</li>
 * </ul>
 */
@Data
@Entity
@Table(name = "idempotency_key")
public class IdempotencyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 发起人 sys_user.id */
    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 写接口标识：METHOD:/path（如 POST:/api/registrations） */
    @Column(nullable = false, length = 128)
    private String endpoint;

    /** 客户端 Idempotency-Key（8-64 位 [A-Za-z0-9_-]） */
    @Column(name = "client_key", nullable = false, length = 64)
    private String clientKey;

    /** 请求体规范化后的 SHA-256（hex） */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    /** PROCESSING / COMPLETED / FAILED（V6 列是 varchar(16)，用 VARCHAR 类型码覆盖 Hibernate 默认的 MySQL ENUM） */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private IdempotencyStatus status = IdempotencyStatus.PROCESSING;

    /** 首次响应的 HTTP 状态码（COMPLETED 时有值） */
    @Column(name = "response_status")
    private Integer responseStatus;

    /** 首次响应体（Result 信封 JSON），用于逐字节重放 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_body")
    private String responseBody;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    /** 幂等窗口截止时间（默认 24h；过期行视为不存在，可重新占坑） */
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
}

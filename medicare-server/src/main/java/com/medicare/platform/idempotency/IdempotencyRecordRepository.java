package com.medicare.platform.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 幂等键仓储。
 * <p>
 * 唯一键 {@code uk_idem_scope(user_id, endpoint, client_key)} 是「同一 Key 只能占坑一次」的
 * 数据库权威；并发占坑由 INSERT 撞唯一键来裁决，不依赖应用层锁。
 */
public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord> findByUserIdAndEndpointAndClientKey(Long userId, String endpoint, String clientKey);

    /**
     * 删除已过期幂等键（每日清理任务专用；条件只有 expires_at < now，不做全表删除）。
     *
     * @return 实际删除行数
     */
    @Modifying
    @Query("DELETE FROM IdempotencyRecord r WHERE r.expiresAt < :now")
    int deleteExpired(@Param("now") LocalDateTime now);
}

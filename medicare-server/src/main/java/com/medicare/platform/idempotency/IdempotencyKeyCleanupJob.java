package com.medicare.platform.idempotency;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 幂等键过期清理（每日 03:30）。
 * <p>
 * 只删除 {@code expires_at < now} 的行（独立 REQUIRES_NEW 事务，避免长事务/锁表）；
 * 日志输出删除条数，便于运维核对。可通过配置关闭：
 * {@code medicare.idempotency.cleanup-enabled=false}（默认 true）。
 * <p>
 * 注意：过期行在业务语义上本就「视为不存在」（重放判定会跳过），
 * 本任务只是回收空间，不参与正确性。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "medicare.idempotency.cleanup-enabled",
        havingValue = "true", matchIfMissing = true)
public class IdempotencyKeyCleanupJob {

    private final IdempotencyStore idempotencyStore;

    /** 每天 03:30 执行 */
    @Scheduled(cron = "0 30 3 * * *")
    public void purgeExpiredKeys() {
        int deleted = idempotencyStore.purgeExpired(LocalDateTime.now());
        log.info("幂等键过期清理完成：删除 {} 条（条件 expires_at < now）", deleted);
    }
}

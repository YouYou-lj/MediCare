package com.medicare.platform.idempotency;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 幂等键存储 —— 所有操作都跑在 {@code REQUIRES_NEW} 里，与业务事务完全解耦。
 * <p>
 * 关键点：<b>占坑必须 REQUIRES_NEW</b>。若与业务同事务，业务回滚会把占坑一起回滚，
 * 并发重放就会重复执行业务（例如重复挂号）；反之占坑先提交，业务失败才标记 FAILED，
 * 才能保证「同一 Key 一次只有一个执行者」。
 * <p>
 * 唯一键冲突（并发占坑）会让 {@link #claim} 抛出 {@code DataIntegrityViolationException}，
 * 由 {@link IdempotencyService} 读取已有记录决定重放/409；本类不吞异常。
 */
@Component
@RequiredArgsConstructor
public class IdempotencyStore {

    private final IdempotencyRecordRepository repository;

    /**
     * 占坑（INSERT 唯一键），成功后立即对其他事务可见。
     *
     * @throws org.springframework.dao.DataIntegrityViolationException 同一 (user, endpoint, key) 已被占用
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public IdempotencyRecord claim(Long userId, String endpoint, String clientKey,
                                   String requestHash, LocalDateTime expiresAt) {
        IdempotencyRecord record = new IdempotencyRecord();
        record.setUserId(userId);
        record.setEndpoint(endpoint);
        record.setClientKey(clientKey);
        record.setRequestHash(requestHash);
        record.setStatus(IdempotencyStatus.PROCESSING);
        record.setExpiresAt(expiresAt);
        return repository.saveAndFlush(record);
    }

    /** 首次执行成功：保存响应信封，供后续重放 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Long id, Integer responseStatus, String responseBody) {
        repository.findById(id).ifPresent(record -> {
            record.setStatus(IdempotencyStatus.COMPLETED);
            record.setResponseStatus(responseStatus);
            record.setResponseBody(responseBody);
            repository.saveAndFlush(record);
        });
    }

    /** 首次执行失败：标记 FAILED，允许客户端用同一 Key 重试 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(Long id) {
        repository.findById(id).ifPresent(record -> {
            record.setStatus(IdempotencyStatus.FAILED);
            repository.saveAndFlush(record);
        });
    }

    /** 读取已有记录（不存在=可占坑） */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<IdempotencyRecord> find(Long userId, String endpoint, String clientKey) {
        return repository.findByUserIdAndEndpointAndClientKey(userId, endpoint, clientKey);
    }

    /**
     * 删除已过期幂等键（独立事务，避免长事务；每日 03:30 由清理任务调用）。
     *
     * @return 实际删除行数
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int purgeExpired(LocalDateTime now) {
        return repository.deleteExpired(now);
    }

    /** 删除已完成/失败/过期的记录（重新占坑前调用） */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deleteById(Long id) {
        repository.deleteById(id);
    }
}

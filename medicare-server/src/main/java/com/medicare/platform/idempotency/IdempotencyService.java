package com.medicare.platform.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.exception.BusinessException;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.web.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * 写接口幂等 —— 用 {@code Idempotency-Key} 保证「同一请求只执行一次，重放返回首次结果」。
 * <p>
 * 语义（ADR-012 / 任务 D2）：
 * <ol>
 *   <li><b>占坑 REQUIRES_NEW</b>：INSERT 唯一键 {@code (user_id, endpoint, client_key)} 决定唯一执行者；
 *       占坑先提交，业务回滚不会把它一起回滚；</li>
 *   <li>占坑失败 → 读已有记录：
 *       <ul>
 *         <li>COMPLETED 且 request_hash 相同 → 原样返回首次响应（含原 traceId），加 {@value #REPLAY_HEADER}: true；</li>
 *         <li>COMPLETED 但 request_hash 不同 → 409「Idempotency-Key 已用于不同请求」；</li>
 *         <li>PROCESSING → 409「相同请求正在处理中，请稍后重试」；</li>
 *         <li>FAILED 或已过期 → 视为可重试，删除后重新占坑；</li>
 *       </ul></li>
 *   <li>业务成功 → 标记 COMPLETED 并保存 response_status/response_body；
 *       业务异常 → 标记 FAILED 后原样抛出（不吞异常）。</li>
 * </ol>
 * 重放返回首次响应的 {@code Result} 信封（含原 traceId）。注意 {@code response_body} 是 MySQL JSON 列，
 * 数据库会规范化键序/空白/数字表示（如 {@code 10.00} → {@code 10.0}），因此重放与首次是 **JSON 语义一致**
 * 而非逐字节一致；业务字段值（尤其 traceId）保持不变。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    /** 重放响应头：客户端据此区分「真正执行」与「命中幂等」 */
    public static final String REPLAY_HEADER = "Idempotent-Replay";

    /** 挂号接口的幂等域（METHOD:/path） */
    public static final String ENDPOINT_REGISTRATION = "POST:/api/registrations";

    /** 处方创建接口的幂等域 */
    public static final String ENDPOINT_PRESCRIPTION_CREATE = "POST:/api/prescriptions";

    /**
     * 药品入库的幂等域。
     * <p>路径里的药品 id 不进 endpoint（endpoint 是固定作用域），而是进请求体 hash：
     * 同一个 Idempotency-Key 换个药品提交会命中「不同请求」判定，而不是把 A 药的结果重放给 B 药。
     */
    public static final String ENDPOINT_MEDICINE_STOCK_IN = "POST:/api/medicines/{id}/stock-in";

    /** 药品出库的幂等域（与入库分开：同一 Key 可以分别用于一次入库和一次出库） */
    public static final String ENDPOINT_MEDICINE_STOCK_OUT = "POST:/api/medicines/{id}/stock-out";

    /** 幂等窗口：24 小时 */
    public static final Duration TTL = Duration.ofHours(24);

    /** 客户端 Key：8–64 位 [A-Za-z0-9_-] */
    private static final Pattern CLIENT_KEY_PATTERN = Pattern.compile("[A-Za-z0-9_-]{8,64}");

    /** 占坑竞争的最多尝试次数（正常一次成功；冲突时读已有记录或清理后重试一次） */
    private static final int MAX_CLAIM_ATTEMPTS = 2;

    private final IdempotencyStore store;
    private final CurrentUserProvider currentUserProvider;
    private final ObjectMapper objectMapper;

    /**
     * 执行一次幂等写操作。
     *
     * @param endpoint      接口标识：METHOD:/path
     * @param clientKey     客户端 Idempotency-Key（可为空？空值不应进到这里，见 controller 分支）
     * @param requestPayload 参与 hash 的请求体（字段顺序无关）
     * @param action        首次执行时的业务动作（返回统一 Result 信封）
     * @return 首次执行或重放的响应（JSON 字符串，Content-Type: application/json）
     */
    public ResponseEntity<String> execute(String endpoint, String clientKey, Object requestPayload,
                                          Supplier<Result<?>> action) {
        String key = requireValidClientKey(clientKey);
        Long userId = currentUserProvider.requireCurrent().id();
        String requestHash = RequestHasher.hash(objectMapper, requestPayload);
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);

        Optional<IdempotencyRecord> existing = store.find(userId, endpoint, key);
        if (existing.isPresent()) {
            ResponseEntity<String> replayed = tryResolve(existing.get(), requestHash, now);
            if (replayed != null) {
                return replayed;
            }
            // FAILED / 已过期：允许客户端重试，删除旧记录后重新占坑
            store.deleteById(existing.get().getId());
        }

        IdempotencyRecord claimed;
        ClaimResult claimResult = claim(userId, endpoint, key, requestHash, now);
        if (claimResult.replay() != null) {
            return claimResult.replay();
        }
        claimed = claimResult.record();
        Result<?> result;
        try {
            result = action.get();
        } catch (RuntimeException businessError) {
            // 仅业务动作失败才标记 FAILED 允许重试；成功后的收尾失败绝不能反过来允许重放重复执行
            try {
                store.markFailed(claimed.getId());
            } catch (RuntimeException markError) {
                log.error("幂等记录标记 FAILED 失败 id={}，业务异常仍原样抛出", claimed.getId(), markError);
            }
            throw businessError;
        }
        String responseBody;
        try {
            responseBody = serialize(result);
        } catch (RuntimeException serializeError) {
            safeMarkFailed(claimed.getId());
            throw serializeError;
        }
        try {
            store.complete(claimed.getId(), result.code(), responseBody);
        } catch (RuntimeException completeError) {
            // 业务已经成功：保留 PROCESSING（重试会得到 409 而不是重复执行），并照常把首次结果返回给本次调用方
            log.error("业务已成功但幂等记录完成失败，保留 PROCESSING 防止重放重复执行 id={}", claimed.getId(), completeError);
        }
        return response(result.code(), responseBody, false);
    }

    private void safeMarkFailed(Long id) {
        try {
            store.markFailed(id);
        } catch (RuntimeException markError) {
            log.error("幂等记录标记 FAILED 失败 id={}", id, markError);
        }
    }

    // ------------------------------------------------------------------ claim

    private ClaimResult claim(Long userId, String endpoint, String key, String requestHash, LocalDateTime now) {
        for (int attempt = 1; attempt <= MAX_CLAIM_ATTEMPTS; attempt++) {
            try {
                return new ClaimResult(store.claim(userId, endpoint, key, requestHash, now.plus(TTL)), null);
            } catch (DataIntegrityViolationException race) {
                // 并发占坑：唯一键裁决失败者，读赢家记录决定重放 / 409 / 清理重试
                IdempotencyRecord winner = store.find(userId, endpoint, key).orElse(null);
                if (winner == null) {
                    log.warn("幂等占坑冲突但读不到记录 endpoint={} key={} attempt={}", endpoint, key, attempt);
                    continue;
                }
                ResponseEntity<String> replayed = tryResolve(winner, requestHash, now);
                if (replayed != null) {
                    return new ClaimResult(null, replayed);
                }
                // 赢家是 FAILED 或已过期：清理后重试一次占坑
                store.deleteById(winner.getId());
            }
        }
        throw new BusinessException(409, "相同请求正在处理中，请稍后重试");
    }

    /** 占坑结果：要么拿到执行权（record），要么直接重放（replay） */
    private record ClaimResult(IdempotencyRecord record, ResponseEntity<String> replay) {
    }

    /**
     * 根据已有记录决定如何处理。
     *
     * @return 需要重放时返回响应；返回 {@code null} 表示该记录已不可用（FAILED/过期），可重新占坑
     * @throws BusinessException 409：Key 被不同请求复用 / 首次请求仍在处理中
     */
    private ResponseEntity<String> tryResolve(IdempotencyRecord record, String requestHash, LocalDateTime now) {
        // 1) 过期行视为不存在（任何状态都可重新占坑）
        if (record.getExpiresAt() == null || !record.getExpiresAt().isAfter(now)) {
            return null;
        }
        // 2) 同一 Key 只能对应同一请求：hash 不同绝不能复用首次结果
        if (!requestHash.equals(record.getRequestHash())) {
            throw new BusinessException(409, "Idempotency-Key 已用于不同请求");
        }
        if (record.getStatus() == IdempotencyStatus.PROCESSING) {
            throw new BusinessException(409, "相同请求正在处理中，请稍后重试");
        }
        if (record.getStatus() == IdempotencyStatus.COMPLETED) {
            int status = record.getResponseStatus() == null ? 200 : record.getResponseStatus();
            return response(status, record.getResponseBody(), true);
        }
        // FAILED：允许客户端用同一 Key 重试
        return null;
    }

    // ------------------------------------------------------------------ helpers

    private static String requireValidClientKey(String clientKey) {
        if (clientKey == null || !CLIENT_KEY_PATTERN.matcher(clientKey).matches()) {
            throw new BusinessException(400, "Idempotency-Key 格式不合法（8-64 位字母/数字/_/-）");
        }
        return clientKey;
    }

    private String serialize(Result<?> result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("幂等响应序列化失败", e);
        }
    }

    private static ResponseEntity<String> response(int status, String body, boolean replay) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON);
        if (replay) {
            builder.header(REPLAY_HEADER, "true");
        }
        return builder.body(body);
    }
}

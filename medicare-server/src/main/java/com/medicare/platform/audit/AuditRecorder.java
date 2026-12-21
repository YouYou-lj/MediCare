package com.medicare.platform.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicare.platform.security.CurrentUser;
import com.medicare.platform.security.CurrentUserProvider;
import com.medicare.platform.web.TraceIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 审计记录器 —— 业务写操作的唯一审计入口。
 * <p>
 * <b>同事务约定（ADR-009 决策 2）：</b>本类不做 {@code @Async}、不起了新事务（无
 * {@code REQUIRES_NEW}），{@code save} 直接加入调用方事务。业务方法必须标 {@code @Transactional}，
 * 这样「业务回滚 → 审计不落」「业务成功 → 审计必落」由数据库事务一次性保证。
 * <p>
 * 自动填充：
 * <ul>
 *   <li>{@code occurred_at}：当前时间（截断到毫秒，与 {@code datetime(3)} 对齐）；</li>
 *   <li>{@code actor_user_id}/{@code actor_role}：{@link CurrentUserProvider}；无登录上下文记 {@code system}；</li>
 *   <li>{@code request_id}：MDC 中的 traceId（{@link TraceIdFilter}）；</li>
 *   <li>{@code ip}/{@code user_agent}：当前 HTTP 请求（可缺失，例如定时任务）；</li>
 *   <li>{@code prev_hash}/{@code hash}：哈希链（{@link AuditChain}）。</li>
 * </ul>
 * 登录成功/失败必须留痕，但失败会抛异常；{@code login} 因此不包在事务里，失败审计先落库再抛出
 * （安全事件不能因为业务异常而丢）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditRecorder {

    /** 无登录上下文（系统任务、登录前）的操作人角色快照 */
    public static final String ACTOR_SYSTEM = "system";

    private static final int IP_MAX_LENGTH = 45;
    private static final int USER_AGENT_MAX_LENGTH = 500;
    private static final int REQUEST_ID_MAX_LENGTH = 64;

    private final AuditEventRepository auditEventRepository;
    private final CurrentUserProvider currentUserProvider;
    private final ObjectMapper objectMapper;

    /** 记录一个成功动作（无明细） */
    public AuditEvent record(String action, String entityType, String entityId) {
        return record(action, entityType, entityId, null, AuditDetail.builder());
    }

    /** 记录一个成功动作 */
    public AuditEvent record(String action, String entityType, String entityId, Long patientId, AuditDetail detail) {
        return record(action, entityType, entityId, patientId, AuditOutcome.SUCCESS, detail);
    }

    /** 记录一个动作（操作人取自当前登录上下文；无上下文记 system） */
    public AuditEvent record(String action, String entityType, String entityId, Long patientId,
                             AuditOutcome outcome, AuditDetail detail) {
        CurrentUser currentUser = currentUserProvider.current().orElse(null);
        Long actorUserId = currentUser == null ? null : currentUser.id();
        String actorRole = currentUser == null ? ACTOR_SYSTEM : currentUser.roleValue();
        return recordAs(actorUserId, actorRole, action, entityType, entityId, patientId, outcome, detail);
    }

    /**
     * 记录一个动作并显式指定操作人 —— 供登录等「认证上下文尚未建立」的场景使用。
     */
    public AuditEvent recordAs(Long actorUserId, String actorRole, String action, String entityType,
                               String entityId, Long patientId, AuditOutcome outcome, AuditDetail detail) {
        AuditEvent event = new AuditEvent();
        // 与 datetime(3) 对齐；否则内存里的纳秒与回读的毫秒不一致，哈希链会误判
        event.setOccurredAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        event.setActorUserId(actorUserId);
        event.setActorRole(trimToLength(actorRole, 32));
        event.setAction(action);
        event.setEntityType(entityType);
        event.setEntityId(trimToLength(entityId, 64));
        event.setPatientId(patientId);
        event.setRequestId(trimToLength(TraceIdFilter.currentTraceId(), REQUEST_ID_MAX_LENGTH));
        HttpServletRequest request = currentRequest();
        event.setIp(request == null ? null : trimToLength(request.getRemoteAddr(), IP_MAX_LENGTH));
        event.setUserAgent(request == null ? null
                : trimToLength(request.getHeader("User-Agent"), USER_AGENT_MAX_LENGTH));
        event.setOutcome((outcome == null ? AuditOutcome.SUCCESS : outcome).name());
        event.setDetailJson(detail == null || detail.isEmpty() ? null : detail.toJson(objectMapper));

        String prevHash = auditEventRepository.findTopByOrderByIdDesc()
                .map(AuditEvent::getHash)
                .orElse(null);
        event.setPrevHash(prevHash);
        event.setHash(AuditChain.hash(prevHash, event));

        AuditEvent saved = auditEventRepository.save(event);
        log.debug("审计事件已记录 action={} entity={}:{} outcome={}",
                action, entityType, entityId, event.getOutcome());
        return saved;
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        return null;
    }

    private static String trimToLength(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}

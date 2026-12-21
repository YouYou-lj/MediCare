package com.medicare.ai.agent;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.medicare.dto.AiAgentExecuteResponse;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

/**
 * AI 操作计划/执行结果/待确认上下文的短期缓存。
 *
 * <p>计划 10 分钟过期、绑定用户；同一 planId 的执行结果缓存 10 分钟，网络重试不会重复写库。
 * 待确认上下文用于「没有该规格，是否添加？」→ 用户答「需要」→ 生成可执行计划的闭环。
 */
@Component
public class AgentPlanStore {

    private final Cache<String, StoredPlan> plans = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build();

    private final Cache<String, ExecutionRecord> results = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build();

    private final Cache<String, PendingAction> pending = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build();

    /** 普通回答后的意图建议：等待用户回答「需要/不需要」以直接接管跳转。 */
    private final Cache<String, PendingFollowUp> followUps = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build();

    /** 正在执行中的计划占位：同一 planId 同时只允许一个执行请求。 */
    private final Cache<String, Boolean> inflight = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterWrite(Duration.ofMinutes(2))
            .build();

    public void putPlan(StoredPlan plan) {
        plans.put(plan.planId(), plan);
    }

    public StoredPlan getPlan(String planId) {
        return planId == null ? null : plans.getIfPresent(planId);
    }

    public StoredPlan removePlan(String planId) {
        return planId == null ? null : plans.asMap().remove(planId);
    }

    public void removePlanQuietly(String planId) {
        if (planId != null) {
            plans.invalidate(planId);
        }
    }

    /** 原子领取执行权；已被其他请求领取时返回 false。 */
    public boolean tryClaim(String planId) {
        return planId != null && inflight.asMap().putIfAbsent(planId, Boolean.TRUE) == null;
    }

    public void releaseClaim(String planId) {
        if (planId != null) {
            inflight.invalidate(planId);
        }
    }

    public void putResult(String planId, ExecutionRecord record) {
        results.put(planId, record);
    }

    public ExecutionRecord getResult(String planId) {
        return planId == null ? null : results.getIfPresent(planId);
    }

    public void putPending(String key, PendingAction action) {
        pending.put(key, action);
    }

    public PendingAction getPending(String key) {
        return key == null ? null : pending.getIfPresent(key);
    }

    public void clearPending(String key) {
        if (key != null) {
            pending.invalidate(key);
        }
    }

    public void putFollowUp(String key, PendingFollowUp followUp) {
        if (key != null && followUp != null) {
            followUps.put(key, followUp);
        }
    }

    public PendingFollowUp getFollowUp(String key) {
        return key == null ? null : followUps.getIfPresent(key);
    }

    public void clearFollowUp(String key) {
        if (key != null) {
            followUps.invalidate(key);
        }
    }

    public static String pendingKey(Long userId, String sessionId) {
        return (userId == null ? "anonymous" : userId) + ":" + (sessionId == null || sessionId.isBlank() ? "new" : sessionId);
    }

    /**
     * 已存储的可执行计划。
     *
     * @param params   动作参数（含解析后的 id；执行前仍会重新校验）
     * @param missing  缺失的必填参数标签（用于操作表单提示）
     * @param editableParams 允许执行时覆盖的参数名（表单中可编辑的字段）
     */
    public record StoredPlan(
            String planId,
            String actionId,
            String taskType,
            Long userId,
            String sessionId,
            Map<String, Object> params,
            java.util.List<String> missing,
            String summary,
            java.util.List<com.medicare.dto.MedicineCandidate> candidates,
            java.util.Set<String> editableParams
    ) {
    }

    public record ExecutionRecord(Long userId, AiAgentExecuteResponse response) {
    }

    public record PendingAction(
            String actionId,
            Map<String, Object> params,
            Long userId,
            String sessionId,
            String reason
    ) {
    }

    public record PendingFollowUp(String title, String route, String question, Long userId, String sessionId) {
    }
}

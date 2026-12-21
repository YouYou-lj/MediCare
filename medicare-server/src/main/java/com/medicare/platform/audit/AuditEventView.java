package com.medicare.platform.audit;

import java.time.LocalDateTime;

/**
 * 审计事件只读视图（detail 保留原始 JSON 文本，便于排查；不暴露实体）。
 */
public record AuditEventView(
        Long id,
        LocalDateTime occurredAt,
        Long actorUserId,
        String actorRole,
        String action,
        String entityType,
        String entityId,
        Long patientId,
        String requestId,
        String ip,
        String userAgent,
        String outcome,
        String detail,
        String prevHash,
        String hash
) {
}

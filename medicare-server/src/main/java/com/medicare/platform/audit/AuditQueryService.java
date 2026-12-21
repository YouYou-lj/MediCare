package com.medicare.platform.audit;

import com.medicare.platform.web.PageQuery;
import com.medicare.platform.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 审计只读查询（ADR-009：审计只追加、不提供 UPDATE/DELETE；本服务只读）。
 * <p>
 * 过滤条件全部可选，用 {@link Specification} 组合；排序固定
 * {@code occurred_at DESC, id DESC}（同一毫秒内按写入顺序倒序）。
 * 分页归一化（page 0-based、size 默认 20 上限 100）统一走 {@link PageQuery}，与其他集合接口一致。
 */
@Service
@RequiredArgsConstructor
public class AuditQueryService {

    private final AuditEventRepository auditEventRepository;

    @Transactional(readOnly = true)
    public PageResponse<AuditEventView> query(LocalDateTime from,
                                              LocalDateTime to,
                                              String action,
                                              Long actorUserId,
                                              String outcome,
                                              PageQuery query) {
        PageQuery pageQuery = query == null ? PageQuery.defaults() : query;

        Specification<AuditEvent> spec = (root, query1, cb) -> cb.conjunction();
        if (from != null) {
            spec = spec.and((root, query1, cb) -> cb.greaterThanOrEqualTo(root.get("occurredAt"), from));
        }
        if (to != null) {
            spec = spec.and((root, query1, cb) -> cb.lessThanOrEqualTo(root.get("occurredAt"), to));
        }
        if (action != null && !action.isBlank()) {
            spec = spec.and((root, query1, cb) -> cb.equal(root.get("action"), action));
        }
        if (actorUserId != null) {
            spec = spec.and((root, query1, cb) -> cb.equal(root.get("actorUserId"), actorUserId));
        }
        if (outcome != null && !outcome.isBlank()) {
            spec = spec.and((root, query1, cb) -> cb.equal(root.get("outcome"), outcome));
        }

        PageRequest pageRequest = PageRequest.of(pageQuery.page(), pageQuery.size(),
                Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id")));
        Page<AuditEvent> result = auditEventRepository.findAll(spec, pageRequest);
        return pageQuery.toResponse(
                result.getContent().stream().map(AuditQueryService::toView).toList(),
                result.getTotalElements());
    }

    private static AuditEventView toView(AuditEvent event) {
        return new AuditEventView(
                event.getId(),
                event.getOccurredAt(),
                event.getActorUserId(),
                event.getActorRole(),
                event.getAction(),
                event.getEntityType(),
                event.getEntityId(),
                event.getPatientId(),
                event.getRequestId(),
                event.getIp(),
                event.getUserAgent(),
                event.getOutcome(),
                event.getDetailJson(),
                event.getPrevHash(),
                event.getHash());
    }
}

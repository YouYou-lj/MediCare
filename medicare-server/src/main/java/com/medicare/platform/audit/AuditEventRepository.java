package com.medicare.platform.audit;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 审计事件仓储 —— 只暴露「追加」与「只读查询」。
 * <p>
 * 刻意不继承 {@code JpaRepository}/{@code CrudRepository}：那会把 {@code delete*}/{@code deleteAll}
 * 一并暴露给调用方，违背 ADR-009「审计只追加、不提供 UPDATE/DELETE」。
 * 需要的方法按名声明（Spring Data 的 selective exposure）。
 */
public interface AuditEventRepository extends Repository<AuditEvent, Long>, JpaSpecificationExecutor<AuditEvent> {

    /** 追加一条审计事件（同事务下加入调用方事务） */
    AuditEvent save(AuditEvent event);

    /** 最近一条事件：用于取前驱哈希 */
    Optional<AuditEvent> findTopByOrderByIdDesc();

    /** 全量按写入顺序（哈希链校验用；真实系统应按区间分页读取） */
    List<AuditEvent> findAllByOrderByIdAsc();

    /** 事件总数（集成测试/运维只读统计） */
    long count();
}

package com.medicare.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 挂号费价目实体 —— 映射 {@code fee_schedule}（V5 迁移）。
 * <p>
 * 维度：{@code department_id × reg_type}。{@code department_id = 0} 表示「全院默认」，
 * 不建外键（价目是配置数据，科室停用/改名不应连带删除历史价目；0 哨兵同时让
 * {@code UNIQUE(department_id, reg_type)} 生效——MySQL 唯一键不对 NULL 去重）。
 * <p>
 * 当前 {@code schedule} 没有号别字段，挂号一律取 {@code 普通} 价；{@code 专家} 行是预留数据。
 */
@Data
@Entity
@Table(name = "fee_schedule")
public class FeeSchedule {

    /** 全院默认价目的 department_id 哨兵值 */
    public static final long GLOBAL_DEPARTMENT_ID = 0L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 科室 ID：0=全院默认 */
    @Column(name = "department_id", nullable = false)
    private Long departmentId = GLOBAL_DEPARTMENT_ID;

    /** 号别：普通/专家（当前只使用「普通」） */
    @Column(name = "reg_type", nullable = false, length = 20)
    private String regType;

    /** 挂号费（元），decimal(10,2) */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    /** 状态：0-停用 1-启用 */
    @Column(nullable = false)
    private Integer status = 1;

    @Column(name = "create_time", updatable = false, insertable = false)
    private LocalDateTime createTime;

    @Column(name = "update_time", insertable = false, updatable = false)
    private LocalDateTime updateTime;
}

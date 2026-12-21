-- =============================================================================
-- V5__fee_schedule.sql — 挂号费价目表（C5 金额权威）
--
-- 生成日期：2026-10-28
-- 依据：SPEC §1.5（收费默认纳入）、医务计价「金额只能来自服务端配置」、
--       tasks/todo.md C5「消灭硬编码 BigDecimal.TEN」。
--
-- 设计要点：
--   * department_id = 0 表示「全院默认」。**不建外键**：价目是配置数据，
--     科室停用/改名不应连带删除历史价目；用 0 哨兵是为了让
--     UNIQUE(department_id, reg_type) 生效（MySQL 的唯一键对 NULL 不去重）。
--   * reg_type 为未来「号别」预留（普通/专家）；当前 schedule 表没有号别字段，
--     挂号一律按「普通」取价。等 schedule 支持号别后只需扩取值域，不用再改表。
--   * amount 用 DECIMAL(10,2)（与 medicine.price 一致）；应用层用 Money 值对象，
--     禁止 double。
--   * 只种「全院默认」两条：普通 10.00（= 改造前硬编码值，保证 P0 行为不变）、
--     专家 20.00（预留，当前无调用方）。登记项幂等：ON DUPLICATE KEY UPDATE 只刷金额，
--     不覆盖管理端后续调整的 status。
-- =============================================================================

CREATE TABLE `fee_schedule` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '价目ID',
  `department_id` bigint unsigned NOT NULL DEFAULT '0' COMMENT '科室ID：0=全院默认（不建外键）',
  `reg_type` varchar(20) NOT NULL DEFAULT '普通' COMMENT '号别：普通/专家',
  `amount` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '挂号费（元）',
  `status` int NOT NULL DEFAULT '1' COMMENT '状态：0-停用 1-启用',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_fee_schedule_scope` (`department_id`, `reg_type`),
  KEY `idx_fee_schedule_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='挂号费价目表：科室/全院 × 号别';

-- 幂等种子：全院默认价（普通 = 改造前硬编码的 10.00，保证既有行为不变）
INSERT INTO `fee_schedule` (`department_id`, `reg_type`, `amount`, `status`)
VALUES (0, '普通', 10.00, 1),
       (0, '专家', 20.00, 1) AS new
ON DUPLICATE KEY UPDATE `amount` = new.`amount`;

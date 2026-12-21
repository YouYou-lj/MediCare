-- =============================================================================
-- V9__medicine_last_stock_in_time.sql
--
-- 药品档案增加「最近入库时间」：
--   * 药品列表/详情/AI 查询直接展示入库时间，不需要每次再聚合 inventory_log；
--   * 写入点只有 MedicineService.stockIn（入库、AI 新增并首入、退药回补不覆盖采购入库时间）。
--
-- 回填历史数据：取该药品 inventory_log 中 type=1（采购入库）的最大 log_time。
-- 没有历史入库记录的药品保持 NULL，前端显示「-」。
-- =============================================================================

ALTER TABLE `medicine`
  ADD COLUMN `last_stock_in_time` datetime(3) DEFAULT NULL COMMENT '最近入库时间' AFTER `batch_no`;

UPDATE `medicine` m
  JOIN (
    SELECT `medicine_id`, MAX(`log_time`) AS `last_time`
    FROM `inventory_log`
    WHERE `type` = 1
    GROUP BY `medicine_id`
  ) l ON l.`medicine_id` = m.`id`
SET m.`last_stock_in_time` = l.`last_time`;

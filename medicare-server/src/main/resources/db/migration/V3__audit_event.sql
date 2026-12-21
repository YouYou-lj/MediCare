-- =============================================================================
-- V3__audit_event.sql — 追加式审计事件表
--
-- 生成日期：2026-10-28
-- 依据：docs/adr/0009-audit-trail.md（决策 1、4、5）
--
-- 设计要点：
--   * 只追加：不给 UPDATE/DELETE 接口；账号权限见 scripts/sql/01_accounts.sql
--   * 业务审计与业务变更**同事务**写入（业务回滚则审计不落）；
--     AI 出网审计用 @TransactionalEventListener(AFTER_COMMIT)
--   * detail_json 只存变更字段名与脱敏值，不存完整病历内容
--   * 不建外键：审计必须比被审计对象活得久（用户/患者删除后仍可追溯）
--   * prev_hash + hash：SHA-256 十六进制哈希链，可选启用（两列可空）
--
-- 列类型约定（给审计实体 lane）：
--   * entity_id 是 varchar(64)，不是 bigint —— 实体类型多态，既可存主键也可存业务编号
--     （PAT-000001 / REC-000001）。若实体侧写成 Long entityId，请改这里或改实体，二者必须一致。
--   * actor_user_id / patient_id 是 bigint unsigned → 实体用 Long
--   * occurred_at 是 datetime(3) → 实体用 LocalDateTime
--   * prev_hash / hash 是 varchar(64) 而非 char(64)：CHAR 与 String→VARCHAR 在
--     Hibernate validate 下不等价（SqlTypes.isVarcharType 不含 CHAR）
--   * detail_json 用 JSON 类型；实体建议 String + @JdbcTypeCode(SqlTypes.JSON) 或直接映射为 String
-- =============================================================================

CREATE TABLE `audit_event` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '事件ID',
  `occurred_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '事件发生时间',
  `actor_user_id` bigint unsigned DEFAULT NULL COMMENT '操作人 sys_user.id（系统/匿名动作为空）',
  `actor_role` varchar(32) DEFAULT NULL COMMENT '操作时角色快照：admin/doctor/pharmacist/system',
  `action` varchar(64) NOT NULL COMMENT '动作：LOGIN / PATIENT_DELETE / PRESCRIPTION_VOID / AI_EGRESS ...',
  `entity_type` varchar(64) DEFAULT NULL COMMENT '实体类型：patient/medical_record/prescription/...',
  `entity_id` varchar(64) DEFAULT NULL COMMENT '实体标识（主键或业务编号）',
  `patient_id` bigint unsigned DEFAULT NULL COMMENT '涉及患者ID（PHI 追溯）',
  `request_id` varchar(64) DEFAULT NULL COMMENT '请求链路ID',
  `ip` varchar(45) DEFAULT NULL COMMENT '客户端IP（IPv4/IPv6）',
  `user_agent` varchar(500) DEFAULT NULL COMMENT 'User-Agent',
  `outcome` varchar(16) NOT NULL DEFAULT 'SUCCESS' COMMENT '结果：SUCCESS / FAILURE / DENIED',
  `detail_json` json DEFAULT NULL COMMENT '变更字段名与脱敏值（不存完整病历）',
  `prev_hash` varchar(64) DEFAULT NULL COMMENT '前一条事件哈希（SHA-256 hex）',
  `hash` varchar(64) DEFAULT NULL COMMENT '本条事件哈希（SHA-256 hex）',
  PRIMARY KEY (`id`),
  KEY `idx_audit_occurred_at` (`occurred_at`),
  KEY `idx_audit_entity` (`entity_type`,`entity_id`),
  KEY `idx_audit_actor` (`actor_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='追加式审计事件表（只增不改不删，ADR-009）';

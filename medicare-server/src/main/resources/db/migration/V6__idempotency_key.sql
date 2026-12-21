-- =============================================================================
-- V6__idempotency_key.sql — 幂等键表（D2：替换「3 秒防重复提交」）
--
-- 生成日期：2026-10-28
-- 依据：tasks/todo.md D2「Idempotency-Key 落唯一表，重放返回首次结果」；
--       SPEC 幂等要求；ADR-012（随本迁移一起提交的设计说明）。
--
-- 设计要点：
--   * 唯一性 = (user_id, endpoint, client_key)：
--       - user_id 防止不同用户撞同一个 Key；
--       - endpoint 防止同一个 Key 被复用到其它写接口；
--       - client_key 是客户端传来的 Idempotency-Key（UUID，≤64 字符）。
--     不把三者拼成一个字符串列，避免长度/分隔符注入问题，也让唯一键可读。
--   * request_hash：请求体规范化后的 SHA-256。同 Key + 不同请求体 = 客户端错误（409），
--     绝不复用首次结果（否则会把「换号源重试」当成同一笔）。
--   * status：
--       PROCESSING —— 已占坑，业务还没结束（并发重放会拿到 409「正在处理」）；
--       COMPLETED  —— 首次请求成功，response_status/response_body 保存原始响应用于重放；
--       FAILED     —— 首次请求失败；允许客户端用同一 Key 重试（重新占坑）。
--   * expires_at：幂等窗口（默认 24h）。过期行不参与重放判定，可由运维任务清理；
--     本迁移只建索引，不做定时清理（避免在迁移里装事件调度）。
--   * response_body 用 JSON：与 V3 audit_event.detail_json 同风格，便于人工排查。
-- =============================================================================

CREATE TABLE `idempotency_key` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint unsigned NOT NULL COMMENT '发起人 sys_user.id',
  `endpoint` varchar(128) NOT NULL COMMENT '写接口：METHOD + path（如 POST:/api/registrations）',
  `client_key` varchar(64) NOT NULL COMMENT '客户端 Idempotency-Key（UUID）',
  `request_hash` char(64) NOT NULL COMMENT '请求体规范化后的 SHA-256（hex）',
  `status` varchar(16) NOT NULL DEFAULT 'PROCESSING' COMMENT 'PROCESSING/COMPLETED/FAILED',
  `response_status` int DEFAULT NULL COMMENT '首次响应的 HTTP 状态码（COMPLETED 时有值）',
  `response_body` json DEFAULT NULL COMMENT '首次响应体（Result 信封），用于重放',
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `expires_at` datetime(3) NOT NULL COMMENT '幂等窗口截止时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_idem_scope` (`user_id`, `endpoint`, `client_key`),
  KEY `idx_idem_expires` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='写接口幂等键（只由 IdempotencyService 写入）';

-- =============================================================================
-- V7__knowledge_acl.sql — S11 知识库文档 ACL（归属 / 可见范围 / 审核态 / 敏感级）
--
-- 依据：tasks/plan.md「V5」段范围决策 3；SPEC S11；tasks/todo.md S11。
--
-- 设计要点：
--   * scope：文档可见范围。PUBLIC=所有登录用户；DEPARTMENT=同科室；PRIVATE=仅 owner。
--     默认 PUBLIC，保证旧文档升级后「演示数据不消失」（迁移前后可见数不变）。
--   * owner_id：文档归属用户。旧数据用 uploaded_by 回填（历史语义里 uploaded_by 就是上传者/所有者）。
--   * department_id：DEPARTMENT 范围的科室；v1.0 上传时取上传者绑定医生的科室，无绑定则为 NULL。
--   * review_status：PENDING/APPROVED/REJECTED。v1.0 无审核 UI，上传即 APPROVED；
--     旧数据默认 APPROVED，只有 APPROVED 进入检索（S11 验收）。
--   * sensitivity：敏感级预留列（NORMAL 默认），v1.0 不参与判定，避免为了「有字段」而做半成品脱敏。
--
-- 约定：只加列/加索引，不改已有列；索引名显式指定，避免 Flyway 之外的漂移。
-- =============================================================================
ALTER TABLE `knowledge_document`
  ADD COLUMN `scope` varchar(20) NOT NULL DEFAULT 'PUBLIC' COMMENT '可见范围：PUBLIC/DEPARTMENT/PRIVATE',
  ADD COLUMN `owner_id` bigint DEFAULT NULL COMMENT '文档归属用户ID（旧数据由 uploaded_by 回填）',
  ADD COLUMN `department_id` bigint DEFAULT NULL COMMENT 'DEPARTMENT 范围所属科室ID',
  ADD COLUMN `review_status` varchar(20) NOT NULL DEFAULT 'APPROVED' COMMENT '审核态：PENDING/APPROVED/REJECTED（仅 APPROVED 入检索）',
  ADD COLUMN `sensitivity` varchar(20) NOT NULL DEFAULT 'NORMAL' COMMENT '敏感级（v1.0 仅留存，不参与判定）',
  ADD KEY `idx_knowledge_document_scope` (`scope`),
  ADD KEY `idx_knowledge_document_owner` (`owner_id`),
  ADD KEY `idx_knowledge_document_review_status` (`review_status`);

-- 旧文档归属：uploaded_by 是历史唯一的所有者字段；NULL 保持不变（系统导入文档可能没有上传者）。
UPDATE `knowledge_document`
   SET `owner_id` = `uploaded_by`
 WHERE `owner_id` IS NULL
   AND `uploaded_by` IS NOT NULL;

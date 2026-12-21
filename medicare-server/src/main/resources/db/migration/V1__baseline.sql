-- =============================================================================
-- V1__baseline.sql — MediCare 全量 schema 基线（Flyway 唯一建表来源）
--
-- 生成日期：2026-10-28（本次静态合并，未连库执行）
-- 合并来源（5 处指定 SQL + 1 处 dead 脚本 + 1 处运行时 DDL）：
--   1. sql/medicare.sql                        核心 11 张表（seed INSERT 已移出 → V2）
--   2. sql/migration_business_codes.sql        各业务表 code 编号列（UNIQUE）
--   3. sql/migration_registration_seq_no.sql   registration.seq_no NOT NULL + uk_reg_schedule_seq
--   4. sql/migration_sys_user_management.sql   sys_user.code 可空 + UNIQUE
--   5. sql/migration_v3.sql                    ai_chat_* / ai_recommendation / user_behavior_log
--   6. src/main/resources/db/migration_v2.sql  无人执行的 dead 脚本，已折入：
--                                              registration.doctor_id 的 idx_reg_doctor + fk_reg_doctor
--   7. config/DataMigrationRunner.java 的运行时 DDL：
--                                              knowledge_document / knowledge_chunk /
--                                              ai_chat_session / ai_chat_message（含 vector_id、
--                                              embedding_model、uploaded_by）
--   scripts/migration_vector_db.sql 与 scripts/migration_knowledge_uploaded_by.sql 只补充了
--   同样三列（vector_id / embedding_model / uploaded_by）与 embedding 删列，已由 6、7 覆盖。
--
-- 另：sys_user.super_admin 不在上述任何来源里，它来自 2026-10-28 并行 lane 新增的实体字段
--     （SysUser.superAdmin，Boolean NOT NULL），已按实体契约并入本基线。
--
-- 基线约定：
--   * 无库级切换语句、无建库语句、无删列语句；不依赖 FOREIGN_KEY_CHECKS=0
--     （表按外键依赖顺序创建：被引用表在前）
--   * 每张表统一 InnoDB + utf8mb4 / utf8mb4_unicode_ci
--   * 每张表显式声明主键；保留既有外键与索引定义
--   * 新增 medical_record.uk_mr_registration（一次挂号只有一份病历，支撑按挂号查病历）
--
-- 与历史脚本的有意差异（不改这些会导致 ddl-auto=validate 启动失败或业务写入失败）：
--   a. 所有 code 列一律可空：业务层是「先 insert 取 id、再 update 回填 code」两段式
--      （CodeUtils.generateCode(prefix, id)，见各 Service），NOT NULL 会让首次 INSERT 失败。
--      migration_business_codes.sql 的 NOT NULL 只在「已有数据回填」场景成立。
--      registration.code / sys_user.code 在原脚本里本就已放宽为 NULL，此处统一。
--   b. 状态、性别、类型等 Integer 字段一律用 int，不用 tinyint：
--      Hibernate 6.4 校验器 Dialect.equivalentTypes() → sameColumnType() 是按方言 DDL
--      类型名比较的（MySQLDialect: INTEGER="integer"、TINYINT="tinyint"），二者不等价，
--      校验会抛 "wrong column type ... found [tinyint (Types#TINYINT)], but expecting
--      [integer (Types#INTEGER)]"。实体侧是 Integer，故基线用 int。
--   c. knowledge_document.content_hash 用 varchar(64) 而非 char(64)：
--      CHAR 不在 SqlTypes.isVarcharType 集合内，与 String→VARCHAR 不等价，同样会校验失败。
--   d. 不含 knowledge_chunk.embedding（向量已迁 Qdrant，运行时脚本会删掉该列）。
--   e. 不再写 AUTO_INCREMENT=1/2：自增值由实际插入推进，V2 插入 id=1 后自然从 2 开始。
--   f. sys_user.super_admin 用 bit(1)：MySQLDialect.getPreferredSqlTypeCodeForBoolean()
--      返回 Types.BIT，Hibernate 期望的列类型码就是 BIT，与 Boolean 实体字段天然对齐。
-- =============================================================================

-- ============================================================
-- 1. department — 科室信息表
-- ============================================================
CREATE TABLE `department` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '科室ID',
  `code` varchar(32) DEFAULT NULL COMMENT '科室编号：DEP-000001',
  `name` varchar(50) NOT NULL COMMENT '科室名称',
  `location` varchar(100) DEFAULT NULL COMMENT '科室位置',
  `phone` varchar(20) DEFAULT NULL COMMENT '联系电话',
  `status` int NOT NULL DEFAULT '1' COMMENT '状态：0-停用 1-启用（Hibernate Integer→int）',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_department_name` (`name`),
  UNIQUE KEY `uk_department_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='科室信息表：存储医院科室基础信息';

-- ============================================================
-- 2. doctor — 医生信息表
-- ============================================================
CREATE TABLE `doctor` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '医生ID',
  `code` varchar(32) DEFAULT NULL COMMENT '医生编号：DOC-000001',
  `name` varchar(50) NOT NULL COMMENT '医生姓名',
  `department_id` bigint unsigned NOT NULL COMMENT '所属科室ID',
  `title` varchar(30) DEFAULT NULL COMMENT '职称（主任医师/副主任医师/主治医师/医师）',
  `status` int NOT NULL DEFAULT '1' COMMENT '状态：0-停用 1-在职',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_doctor_code` (`code`),
  KEY `idx_doctor_dept` (`department_id`),
  CONSTRAINT `fk_doctor_department` FOREIGN KEY (`department_id`) REFERENCES `department` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='医生信息表：存储医生资料及所属科室';

-- ============================================================
-- 3. patient — 患者信息表
-- ============================================================
CREATE TABLE `patient` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '患者ID',
  `code` varchar(32) DEFAULT NULL COMMENT '患者编号：PAT-000001',
  `id_card` varchar(18) NOT NULL COMMENT '身份证号',
  `name` varchar(50) NOT NULL COMMENT '患者姓名',
  `gender` int NOT NULL COMMENT '性别：0-女 1-男 2-其他',
  `birth_date` date DEFAULT NULL COMMENT '出生日期',
  `phone` varchar(20) DEFAULT NULL COMMENT '手机号',
  `address` varchar(200) DEFAULT NULL COMMENT '住址',
  `allergy_info` varchar(500) DEFAULT NULL COMMENT '过敏史',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_patient_id_card` (`id_card`),
  UNIQUE KEY `uk_patient_code` (`code`),
  KEY `idx_patient_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='患者信息表：存储患者基本信息与过敏史';

-- ============================================================
-- 4. schedule — 排班号源表
-- ============================================================
CREATE TABLE `schedule` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '排班ID',
  `code` varchar(32) DEFAULT NULL COMMENT '排班编号：SCH-000001',
  `doctor_id` bigint unsigned NOT NULL COMMENT '医生ID',
  `work_date` date NOT NULL COMMENT '出诊日期',
  `time_slot` varchar(20) NOT NULL COMMENT '时段（上午/下午/晚上）',
  `total_slots` int unsigned NOT NULL DEFAULT '0' COMMENT '总号源数',
  `remain_slots` int unsigned NOT NULL DEFAULT '0' COMMENT '剩余号源数',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_schedule_doctor_date_slot` (`doctor_id`,`work_date`,`time_slot`),
  UNIQUE KEY `uk_schedule_code` (`code`),
  KEY `idx_schedule_date` (`work_date`),
  CONSTRAINT `fk_schedule_doctor` FOREIGN KEY (`doctor_id`) REFERENCES `doctor` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='排班号源表：存储医生出诊排班与可预约号源';

-- ============================================================
-- 5. medicine — 药品信息表
-- ============================================================
CREATE TABLE `medicine` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '药品ID',
  `code` varchar(32) DEFAULT NULL COMMENT '药品编号：MED-000001',
  `name` varchar(100) NOT NULL COMMENT '药品名称',
  `spec` varchar(100) DEFAULT NULL COMMENT '规格',
  `unit` varchar(20) DEFAULT NULL COMMENT '单位（盒/瓶/支/片）',
  `stock` int unsigned NOT NULL DEFAULT '0' COMMENT '当前库存',
  `safety_stock` int unsigned NOT NULL DEFAULT '10' COMMENT '安全库存阈值',
  `expiry_date` date DEFAULT NULL COMMENT '有效期至',
  `batch_no` varchar(50) DEFAULT NULL COMMENT '生产批号',
  `pinyin_code` varchar(50) DEFAULT NULL COMMENT '拼音简码',
  `price` decimal(10,2) DEFAULT '0.00' COMMENT '零售价',
  `manufacturer` varchar(200) DEFAULT NULL COMMENT '生产厂家',
  `status` int NOT NULL DEFAULT '1' COMMENT '状态：0-停用 1-启用',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_medicine_name_spec` (`name`,`spec`),
  UNIQUE KEY `uk_medicine_code` (`code`),
  KEY `idx_medicine_pinyin` (`pinyin_code`),
  KEY `idx_medicine_expiry` (`expiry_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='药品信息表：存储药品基础信息、库存及价格';

-- ============================================================
-- 6. registration — 挂号信息表
-- ============================================================
CREATE TABLE `registration` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '挂号ID',
  `code` varchar(32) DEFAULT NULL COMMENT '挂号编号：REG-000001（两段式回填，可空）',
  `patient_id` bigint unsigned NOT NULL COMMENT '患者ID',
  `schedule_id` bigint unsigned NOT NULL COMMENT '排班ID',
  `doctor_id` bigint unsigned DEFAULT NULL COMMENT '医生ID',
  `reg_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '挂号时间',
  `status` int NOT NULL DEFAULT '0' COMMENT '状态：0-候诊 1-就诊中 2-已完成 3-已取消',
  `seq_no` int unsigned NOT NULL COMMENT '序号（按排班从 1 递增，固定不变）',
  `fee` decimal(10,2) DEFAULT '0.00' COMMENT '挂号费',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_reg_schedule_seq` (`schedule_id`,`seq_no`),
  UNIQUE KEY `uk_registration_code` (`code`),
  KEY `idx_reg_patient` (`patient_id`),
  KEY `idx_reg_schedule` (`schedule_id`),
  KEY `idx_reg_status` (`status`),
  KEY `idx_reg_doctor` (`doctor_id`),
  CONSTRAINT `fk_reg_patient` FOREIGN KEY (`patient_id`) REFERENCES `patient` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_reg_schedule` FOREIGN KEY (`schedule_id`) REFERENCES `schedule` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_reg_doctor` FOREIGN KEY (`doctor_id`) REFERENCES `doctor` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='挂号信息表：存储患者挂号记录及排队序号';

-- ============================================================
-- 7. medical_record — 病历信息表
-- ============================================================
CREATE TABLE `medical_record` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '病历ID',
  `code` varchar(32) DEFAULT NULL COMMENT '病历编号：REC-000001',
  `registration_id` bigint unsigned NOT NULL COMMENT '挂号ID',
  `patient_id` bigint unsigned NOT NULL COMMENT '患者ID',
  `doctor_id` bigint unsigned NOT NULL COMMENT '医生ID',
  `chief_complaint` varchar(500) DEFAULT NULL COMMENT '主诉',
  `present_illness` text COMMENT '现病史',
  `past_history` varchar(1000) DEFAULT NULL COMMENT '既往史',
  `physical_exam` varchar(1000) DEFAULT NULL COMMENT '体格检查',
  `diagnosis` varchar(500) DEFAULT NULL COMMENT '诊断',
  `advice` varchar(1000) DEFAULT NULL COMMENT '医嘱',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_medical_record_code` (`code`),
  UNIQUE KEY `uk_mr_registration` (`registration_id`),
  KEY `fk_mr_doctor` (`doctor_id`),
  KEY `idx_mr_patient_time` (`patient_id`,`create_time`),
  KEY `idx_mr_reg` (`registration_id`),
  CONSTRAINT `fk_mr_doctor` FOREIGN KEY (`doctor_id`) REFERENCES `doctor` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_mr_patient` FOREIGN KEY (`patient_id`) REFERENCES `patient` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_mr_registration` FOREIGN KEY (`registration_id`) REFERENCES `registration` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='病历信息表：存储患者就诊病历内容';

-- ============================================================
-- 8. prescription — 处方信息表
-- ============================================================
CREATE TABLE `prescription` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '处方ID',
  `code` varchar(32) DEFAULT NULL COMMENT '处方编号：PRE-000001',
  `record_id` bigint unsigned NOT NULL COMMENT '病历ID',
  `patient_id` bigint unsigned NOT NULL COMMENT '患者ID',
  `doctor_id` bigint unsigned NOT NULL COMMENT '医生ID',
  `total_amount` decimal(10,2) DEFAULT '0.00' COMMENT '处方总金额',
  `status` int NOT NULL DEFAULT '0' COMMENT '状态：0-待缴费 1-已缴费 2-已取药 3-已作废',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_prescription_code` (`code`),
  KEY `fk_presc_doctor` (`doctor_id`),
  KEY `idx_presc_record` (`record_id`),
  KEY `idx_presc_patient` (`patient_id`),
  CONSTRAINT `fk_presc_doctor` FOREIGN KEY (`doctor_id`) REFERENCES `doctor` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_presc_patient` FOREIGN KEY (`patient_id`) REFERENCES `patient` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_presc_record` FOREIGN KEY (`record_id`) REFERENCES `medical_record` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='处方信息表：存储处方状态及金额';

-- ============================================================
-- 9. prescription_item — 处方明细表
-- ============================================================
CREATE TABLE `prescription_item` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '明细ID',
  `code` varchar(32) DEFAULT NULL COMMENT '处方明细编号：PIT-000001',
  `prescription_id` bigint unsigned NOT NULL COMMENT '处方ID',
  `medicine_id` bigint unsigned NOT NULL COMMENT '药品ID',
  `quantity` int unsigned NOT NULL DEFAULT '1' COMMENT '数量',
  `dosage` varchar(200) DEFAULT NULL COMMENT '用法用量',
  `usage_desc` varchar(200) DEFAULT NULL COMMENT '用药说明',
  `unit_price` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '单价',
  `amount` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '金额',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_prescription_item_code` (`code`),
  KEY `fk_pi_medicine` (`medicine_id`),
  KEY `idx_pi_prescription` (`prescription_id`),
  CONSTRAINT `fk_pi_medicine` FOREIGN KEY (`medicine_id`) REFERENCES `medicine` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_pi_prescription` FOREIGN KEY (`prescription_id`) REFERENCES `prescription` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='处方明细表：存储处方药品明细、用法用量及金额';

-- ============================================================
-- 10. inventory_log — 库存变动日志表
-- ============================================================
CREATE TABLE `inventory_log` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `code` varchar(32) DEFAULT NULL COMMENT '库存日志编号：INV-000001',
  `medicine_id` bigint unsigned NOT NULL COMMENT '药品ID',
  `type` int NOT NULL COMMENT '类型：1-入库 2-出库 3-盘盈 4-盘亏',
  `quantity` int NOT NULL DEFAULT '0' COMMENT '数量（正数入库/负数出库）',
  `batch_no` varchar(50) DEFAULT NULL COMMENT '批号',
  `expiry_date` date DEFAULT NULL COMMENT '有效期',
  `operator` varchar(50) DEFAULT NULL COMMENT '操作人',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `log_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_inventory_log_code` (`code`),
  KEY `idx_invlog_medicine_time` (`medicine_id`,`log_time`),
  KEY `idx_invlog_time` (`log_time`),
  CONSTRAINT `fk_invlog_medicine` FOREIGN KEY (`medicine_id`) REFERENCES `medicine` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='库存变动日志表：记录药品入库、出库、盘盈、盘亏等库存变动';

-- ============================================================
-- 11. sys_user — 系统用户表
-- ============================================================
CREATE TABLE `sys_user` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `code` varchar(32) DEFAULT NULL COMMENT '用户编号：USR-000001（两段式回填，可空）',
  `username` varchar(50) NOT NULL COMMENT '登录账号',
  `password` varchar(100) NOT NULL COMMENT '密码（BCrypt 密文）',
  `real_name` varchar(50) DEFAULT NULL COMMENT '真实姓名',
  `role` varchar(20) DEFAULT 'doctor' COMMENT '角色：admin/administrator/doctor/pharmacist',
  `status` int NOT NULL DEFAULT '1' COMMENT '状态：0-禁用 1-启用',
  `super_admin` bit(1) NOT NULL DEFAULT b'0' COMMENT '超级管理员标志：1-是 0-否（仅数据库维护，不开放接口修改）',
  `doctor_id` bigint unsigned DEFAULT NULL COMMENT '关联医生ID（医生角色时）',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_user_doctor_id` (`doctor_id`),
  UNIQUE KEY `uk_sys_user_username` (`username`),
  UNIQUE KEY `uk_sys_user_code` (`code`),
  KEY `idx_sys_user_doctor` (`doctor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统用户表：存储登录账号、角色及关联医生信息';

-- ============================================================
-- 12. knowledge_document — 知识库文档表（原运行时 DDL）
-- ============================================================
CREATE TABLE `knowledge_document` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '文档ID',
  `title` varchar(500) NOT NULL COMMENT '文档标题',
  `source_type` varchar(50) NOT NULL COMMENT '来源类型：system / upload / assistant-upload',
  `source_path` varchar(500) NOT NULL COMMENT '来源路径（唯一）',
  `content_hash` varchar(64) NOT NULL COMMENT '内容哈希（SHA-256 hex）',
  `chunk_count` int NOT NULL DEFAULT '0' COMMENT '分块数',
  `status` int NOT NULL DEFAULT '1' COMMENT '状态：0-停用 1-启用',
  `uploaded_by` bigint DEFAULT NULL COMMENT '文档上传用户ID',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_knowledge_document_source_path` (`source_path`),
  KEY `idx_knowledge_document_type` (`source_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识库文档表：存储入库文档元数据';

-- ============================================================
-- 13. knowledge_chunk — 知识库分块表（原运行时 DDL）
-- ============================================================
CREATE TABLE `knowledge_chunk` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '分块ID',
  `document_id` bigint unsigned NOT NULL COMMENT '所属文档ID',
  `chunk_index` int NOT NULL COMMENT '文档内分块序号',
  `title` varchar(500) NOT NULL COMMENT '分块标题',
  `content` longtext NOT NULL COMMENT '分块正文',
  `keywords` varchar(1000) DEFAULT NULL COMMENT '关键词',
  `vector_id` varchar(64) DEFAULT NULL COMMENT 'Qdrant 向量记录 UUID（唯一）',
  `embedding_model` varchar(100) DEFAULT NULL COMMENT '向量模型标识',
  `source_path` varchar(500) NOT NULL COMMENT '来源路径',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `idx_knowledge_chunk_vector_id` (`vector_id`),
  KEY `idx_knowledge_chunk_document` (`document_id`),
  KEY `idx_knowledge_chunk_embedding_model` (`embedding_model`),
  KEY `idx_knowledge_chunk_source_path` (`source_path`(191)),
  FULLTEXT KEY `ft_knowledge_chunk_content` (`title`,`content`,`keywords`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识库分块表：存储检索分块与向量映射';

-- ============================================================
-- 14. ai_chat_session — AI 对话会话表
-- ============================================================
CREATE TABLE `ai_chat_session` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '会话ID',
  `session_key` varchar(64) NOT NULL COMMENT '前端会话标识（唯一）',
  `user_id` bigint unsigned NOT NULL COMMENT '所属用户ID',
  `title` varchar(200) DEFAULT NULL COMMENT '会话标题（首条消息摘要）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_session_key` (`session_key`),
  KEY `idx_ai_session_user` (`user_id`,`update_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 对话会话表';

-- ============================================================
-- 15. ai_chat_message — AI 对话消息表
-- ============================================================
CREATE TABLE `ai_chat_message` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `session_id` bigint unsigned NOT NULL COMMENT '所属会话ID',
  `role` varchar(20) NOT NULL COMMENT '消息角色：user / assistant',
  `content` text NOT NULL COMMENT '消息内容',
  `references_json` longtext DEFAULT NULL COMMENT 'AI 回复引用来源JSON',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_ai_msg_session` (`session_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 对话消息表';

-- ============================================================
-- 16. ai_recommendation — AI 个性化推荐表（migration_v3，当前无实体）
-- ============================================================
CREATE TABLE `ai_recommendation` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '推荐ID',
  `user_id` bigint unsigned NOT NULL COMMENT '目标用户ID',
  `role` varchar(30) NOT NULL COMMENT '目标角色',
  `type` varchar(50) NOT NULL COMMENT '推荐类型：stock / waiting / expiring / peak / template',
  `title` varchar(200) NOT NULL COMMENT '推荐标题',
  `reason` varchar(500) DEFAULT NULL COMMENT '推荐理由',
  `priority` varchar(20) DEFAULT 'normal' COMMENT '优先级：high / normal / low',
  `target_route` varchar(200) DEFAULT NULL COMMENT '跳转路由',
  `status` int NOT NULL DEFAULT '0' COMMENT '状态：0-未处理 1-已处理',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_ai_rec_user` (`user_id`,`status`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 个性化推荐表';

-- ============================================================
-- 17. user_behavior_log — 用户行为日志表（migration_v3，当前无实体）
-- ============================================================
CREATE TABLE `user_behavior_log` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `user_id` bigint unsigned DEFAULT NULL COMMENT '用户ID',
  `username` varchar(50) DEFAULT NULL COMMENT '用户名',
  `role` varchar(30) DEFAULT NULL COMMENT '角色',
  `event_type` varchar(50) NOT NULL COMMENT '事件类型：page_view / search / business / ai / error',
  `event_name` varchar(100) NOT NULL COMMENT '事件名称',
  `target_type` varchar(50) DEFAULT NULL COMMENT '对象类型',
  `target_id` bigint DEFAULT NULL COMMENT '对象ID',
  `route` varchar(200) DEFAULT NULL COMMENT '当前路由',
  `detail_json` json DEFAULT NULL COMMENT '扩展详情',
  `ip` varchar(64) DEFAULT NULL COMMENT 'IP 地址',
  `user_agent` varchar(500) DEFAULT NULL COMMENT 'User-Agent',
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_behavior_user_time` (`user_id`,`create_time`),
  KEY `idx_behavior_event_time` (`event_name`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户行为日志表';

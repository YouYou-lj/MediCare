-- =============================================================================
-- V4__seed_demo_data.sql — P0 演示主数据（科室 / 医生 / 药品 / 未来 7 天排班）
--
-- 生成日期：2026-10-28
-- 依赖：V1__baseline.sql（department / doctor / medicine / schedule）
--
-- 范围约定：
--   * 只种「主数据」：4 个科室、8 名医生、24 种药品、每名医生未来 7 天的号源。
--   * 不写任何患者 PII（patient / registration / medical_record / prescription 一律不种），
--     也不种 sys_user（医生登录账号由管理员按需创建，避免把口令散落在迁移里）。
--   * 不写死自增 id：department_id 通过科室 code 子查询取得；排班 code 由医生 code +
--     日期 + 时段拼出，不依赖自增 id，避免与已有数据撞主键。
--
-- 幂等约定（重复执行不产生重复行）：
--   * 科室 / 医生 / 药品：每行都是
--       INSERT INTO ... SELECT ... FROM DUAL
--       WHERE NOT EXISTS (SELECT 1 FROM ... WHERE code = '...')
--     以业务 code 作为幂等键；药品另受 uk_medicine_name_spec 约束，不会种出同名同规格。
--   * 排班：以 (doctor_id, work_date, time_slot)（对应 uk_schedule_doctor_date_slot）
--     做 NOT EXISTS 判断，同一自然日内重复执行不会新增行。
--   * 跨日重跑时，CURDATE() 前移，会为「新出现的未来日期」补号源 —— 这属于预期行为
--     （演示数据按执行当天滚动），不是重复行；Flyway 正常只会执行一次 V4。
--
-- 日期 / 时区说明：
--   * 排班日期使用 CURDATE() .. CURDATE()+6，依赖数据库会话时区。
--   * 生产/容器 MySQL 的 default-time-zone 是 +08:00（compose.yaml），Flyway 的 JDBC 连接
--     若未显式设置 serverTimezone，也会使用服务端 +08:00；若某环境按 UTC 执行迁移，
--     在 00:00–08:00（Asia/Shanghai）之间 CURDATE() 会比上海日期早一天。
--     当前演示环境在上午执行，且前端/浏览器都按 Asia/Shanghai 展示，无影响；
--     如未来需要严格对齐上海日期，应在 Flyway 连接串显式设置 serverTimezone=Asia/Shanghai。
-- =============================================================================

-- ============================================================
-- 1. 科室（4 个）
-- ============================================================
INSERT INTO `department` (`code`, `name`, `location`, `phone`, `status`)
SELECT 'DEP-001', '内科', '门诊楼二层', '010-88001001', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `department` WHERE `code` = 'DEP-001');

INSERT INTO `department` (`code`, `name`, `location`, `phone`, `status`)
SELECT 'DEP-002', '外科', '门诊楼三层', '010-88001002', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `department` WHERE `code` = 'DEP-002');

INSERT INTO `department` (`code`, `name`, `location`, `phone`, `status`)
SELECT 'DEP-003', '儿科', '门诊楼一层', '010-88001003', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `department` WHERE `code` = 'DEP-003');

INSERT INTO `department` (`code`, `name`, `location`, `phone`, `status`)
SELECT 'DEP-004', '妇产科', '门诊楼四层', '010-88001004', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `department` WHERE `code` = 'DEP-004');

-- ============================================================
-- 2. 医生（8 名，每科 2 名）
--    department_id 一律通过科室 code 子查询获取，不写死 id
-- ============================================================
INSERT INTO `doctor` (`code`, `name`, `department_id`, `title`, `status`)
SELECT 'DOC-000001', '张建国', (SELECT `id` FROM `department` WHERE `code` = 'DEP-001'), '主任医师', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `doctor` WHERE `code` = 'DOC-000001');

INSERT INTO `doctor` (`code`, `name`, `department_id`, `title`, `status`)
SELECT 'DOC-000002', '李雪梅', (SELECT `id` FROM `department` WHERE `code` = 'DEP-001'), '主治医师', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `doctor` WHERE `code` = 'DOC-000002');

INSERT INTO `doctor` (`code`, `name`, `department_id`, `title`, `status`)
SELECT 'DOC-000003', '王强', (SELECT `id` FROM `department` WHERE `code` = 'DEP-002'), '主任医师', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `doctor` WHERE `code` = 'DOC-000003');

INSERT INTO `doctor` (`code`, `name`, `department_id`, `title`, `status`)
SELECT 'DOC-000004', '陈静', (SELECT `id` FROM `department` WHERE `code` = 'DEP-002'), '副主任医师', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `doctor` WHERE `code` = 'DOC-000004');

INSERT INTO `doctor` (`code`, `name`, `department_id`, `title`, `status`)
SELECT 'DOC-000005', '刘晓东', (SELECT `id` FROM `department` WHERE `code` = 'DEP-003'), '主任医师', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `doctor` WHERE `code` = 'DOC-000005');

INSERT INTO `doctor` (`code`, `name`, `department_id`, `title`, `status`)
SELECT 'DOC-000006', '赵敏', (SELECT `id` FROM `department` WHERE `code` = 'DEP-003'), '主治医师', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `doctor` WHERE `code` = 'DOC-000006');

INSERT INTO `doctor` (`code`, `name`, `department_id`, `title`, `status`)
SELECT 'DOC-000007', '孙丽华', (SELECT `id` FROM `department` WHERE `code` = 'DEP-004'), '主任医师', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `doctor` WHERE `code` = 'DOC-000007');

INSERT INTO `doctor` (`code`, `name`, `department_id`, `title`, `status`)
SELECT 'DOC-000008', '周慧', (SELECT `id` FROM `department` WHERE `code` = 'DEP-004'), '副主任医师', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `doctor` WHERE `code` = 'DOC-000008');

-- ============================================================
-- 3. 药品（24 种，真实通用名 + 规格 + 单位 + 零售价 + 库存 + 安全库存 + 拼音码）
--    价格 decimal(10,2)，库存/安全库存 int unsigned。
--    其中维生素B1片为低库存示例（stock 8 < safety_stock 10），供仪表盘预警演示。
-- ============================================================
INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000001', '阿莫西林胶囊', '0.25g*24粒', '盒', 120, 30, 'AMXLJN', 18.50, '华北制药股份有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000001');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000002', '头孢克肟分散片', '0.1g*6片', '盒', 90, 20, 'TBKWFSP', 32.80, '广州白云山制药股份有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000002');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000003', '对乙酰氨基酚片', '0.5g*20片', '盒', 150, 40, 'DYXAJFP', 8.60, '哈药集团制药总厂', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000003');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000004', '布洛芬缓释胶囊', '0.3g*20粒', '盒', 100, 30, 'BLFHSJN', 16.80, '中美天津史克制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000004');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000005', '阿司匹林肠溶片', '100mg*30片', '盒', 80, 20, 'ASPLCYP', 12.50, '拜耳医药保健有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000005');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000006', '氯雷他定片', '10mg*10片', '盒', 60, 15, 'LLTDP', 15.90, '西安杨森制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000006');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000007', '盐酸氨溴索口服溶液', '100ml', '瓶', 50, 10, 'YSAXSKFRY', 22.00, '上海勃林格殷格翰药业有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000007');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000008', '蒙脱石散', '3g*10袋', '盒', 70, 15, 'MTSS', 18.00, '博福-益普生（天津）制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000008');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000009', '奥美拉唑肠溶胶囊', '20mg*14粒', '盒', 110, 25, 'AMLZCYJN', 25.60, '阿斯利康制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000009');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000010', '泮托拉唑钠肠溶片', '40mg*7片', '盒', 40, 10, 'PTLZNCYP', 28.40, '杭州中美华东制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000010');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000011', '二甲双胍片', '0.5g*20片', '盒', 160, 40, 'EJSGP', 9.80, '中美上海施贵宝制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000011');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000012', '阿卡波糖片', '50mg*30片', '盒', 45, 10, 'AKBTP', 46.00, '拜耳医药保健有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000012');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000013', '硝苯地平控释片', '30mg*7片', '盒', 75, 20, 'XBDPKSP', 19.90, '拜耳医药保健有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000013');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000014', '苯磺酸氨氯地平片', '5mg*7片', '盒', 55, 15, 'BHSALDPP', 21.50, '辉瑞制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000014');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000015', '缬沙坦胶囊', '80mg*7粒', '盒', 65, 15, 'XSTJN', 33.00, '北京诺华制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000015');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000016', '阿托伐他汀钙片', '20mg*7片', '盒', 35, 10, 'ATFTTGP', 42.00, '辉瑞制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000016');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000017', '瑞舒伐他汀钙片', '10mg*7片', '盒', 30, 10, 'RSFTTGP', 38.00, '阿斯利康制药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000017');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000018', '氯化钠注射液', '0.9% 500ml', '瓶', 200, 50, 'LHNZSY', 3.50, '石家庄四药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000018');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000019', '葡萄糖注射液', '5% 500ml', '瓶', 200, 50, 'PTTZSY', 4.20, '石家庄四药有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000019');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000020', '维生素C片', '100mg*100片', '瓶', 180, 50, 'WSSCP', 6.50, '华中药业股份有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000020');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000021', '维生素B1片', '10mg*100片', '瓶', 8, 10, 'WSSB1P', 5.80, '华中药业股份有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000021');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000022', '复方甘草片', '100片', '瓶', 90, 20, 'FFGCP', 7.90, '北京双鹤药业股份有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000022');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000023', '藿香正气水', '10ml*10支', '盒', 60, 15, 'HXZQS', 13.60, '太极集团重庆涪陵制药厂有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000023');

INSERT INTO `medicine` (`code`, `name`, `spec`, `unit`, `stock`, `safety_stock`, `pinyin_code`, `price`, `manufacturer`, `status`)
SELECT 'MED-000024', '云南白药气雾剂', '85g', '瓶', 25, 8, 'YNBYQWJ', 29.90, '云南白药集团股份有限公司', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `medicine` WHERE `code` = 'MED-000024');

-- ============================================================
-- 4. 排班（8 名医生 × 未来 7 天 × 上午/下午 = 112 个号源）
--    * work_date = CURDATE() + 0..6
--    * 上午 total_slots=20，下午 total_slots=15；remain_slots = total_slots
--    * code 形如 SCH-000001-20261028-AM（医生序号 + 日期 + 时段），可读且唯一
--    * NOT EXISTS 以 (doctor_id, work_date, time_slot) 为准，与唯一键
--      uk_schedule_doctor_date_slot 对齐，同一自然日内重复执行不会新增
-- ============================================================
INSERT INTO `schedule` (`code`, `doctor_id`, `work_date`, `time_slot`, `total_slots`, `remain_slots`)
SELECT CONCAT('SCH-',
              SUBSTRING(d.`code`, 5),
              '-',
              DATE_FORMAT(DATE_ADD(CURDATE(), INTERVAL dseq.`day_offset` DAY), '%Y%m%d'),
              '-',
              sslot.`slot_code`),
       d.`id`,
       DATE_ADD(CURDATE(), INTERVAL dseq.`day_offset` DAY),
       sslot.`time_slot`,
       sslot.`total_slots`,
       sslot.`total_slots`
FROM `doctor` d
CROSS JOIN (
    SELECT 0 AS `day_offset`
    UNION ALL SELECT 1
    UNION ALL SELECT 2
    UNION ALL SELECT 3
    UNION ALL SELECT 4
    UNION ALL SELECT 5
    UNION ALL SELECT 6
) dseq
CROSS JOIN (
    SELECT '上午' AS `time_slot`, 'AM' AS `slot_code`, 20 AS `total_slots`
    UNION ALL
    SELECT '下午', 'PM', 15
) sslot
WHERE d.`code` IN ('DOC-000001', 'DOC-000002', 'DOC-000003', 'DOC-000004',
                  'DOC-000005', 'DOC-000006', 'DOC-000007', 'DOC-000008')
  AND NOT EXISTS (
      SELECT 1
      FROM `schedule` s
      WHERE s.`doctor_id` = d.`id`
        AND s.`work_date` = DATE_ADD(CURDATE(), INTERVAL dseq.`day_offset` DAY)
        AND s.`time_slot` = sslot.`time_slot`
  );

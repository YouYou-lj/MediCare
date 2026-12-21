-- =============================================================================
-- V2__seed_admin.sql — 唯一初始管理员账号
--
-- 生成日期：2026-10-28
-- 依赖：V1__baseline.sql（sys_user）
--
-- 只有这一行数据；其余业务数据一律不预置。
-- admin 是超级管理员：super_admin = b'1'（对应实体 SysUser.superAdmin）。
-- 密码为 BCrypt 密文（cost 10），由 spring-security-crypto 6.2.4 的
-- BCryptPasswordEncoder#encode 实际生成并 matches() 校验通过，非手工拼写。
-- 一次性明文密码**不在本文件**，只写在 docs/ops/first-login.md（仅开发环境）。
--
-- 不要在此处添加明文回退逻辑：DataMigrationRunner 的「明文→BCrypt 迁移」已废弃，
-- 基线里的密码从一开始就是 $2a$ 格式，无需运行时再迁移。
-- =============================================================================

INSERT INTO `sys_user` (`id`, `code`, `username`, `password`, `real_name`, `role`, `status`, `super_admin`, `doctor_id`)
VALUES (1, 'USR-000001', 'admin', '$2a$10$GDTfKu/xAiu/CI0AvJBD/e33fRPpCyz65sitpwmIW5NVlgmj5JGSO', '管理员', 'admin', 1, b'1', NULL);

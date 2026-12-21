-- =============================================================================
-- V8__security_version.sql — PROD1：会话吊销版本落库（跨实例生效）
--
-- 为什么落库：原实现是 platform 内存 ConcurrentHashMap —— 多副本时 A 节点改密/停用，
-- B 节点看不到版本变化；进程重启版本归零，旧会话反而重新「有效」。
--
-- 并发约定：本列只允许原子自增
--   UPDATE sys_user SET security_version = security_version + 1 WHERE id = ?
-- 实体侧对应列标记 insertable/updatable=false，杜绝「读旧实体-写回」覆盖并发 bump。
--
-- 默认 0：存量用户视为从未吊销；新用户由 DB 默认值给出，无需业务代码赋值。
-- =============================================================================

ALTER TABLE `sys_user`
  ADD COLUMN `security_version` bigint NOT NULL DEFAULT 0
  COMMENT '会话吊销版本：改密/停用/角色变更/删除时原子 +1，旧会话下一请求失效';

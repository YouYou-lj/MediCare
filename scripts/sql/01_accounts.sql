-- =============================================================================
-- 01_accounts.sql — MySQL 8.4 账号与最小权限初始化（root 执行，幂等）
--
-- 前置条件：
--   * medicare 库已存在（由 compose 的 MYSQL_DATABASE 创建）
--   * V1–V3 已由 db-migrate 容器执行完毕（本脚本要 REVOKE 的 audit_event 来自 V3）
--
-- 两个账号的分工（ADR-004 决策 6：运行时只有 DML，DDL 只给迁移账号）：
--   medicare_migrate   ALL ON medicare.*                                → db-migrate 容器执行 Flyway
--   medicare_app       SELECT/INSERT/UPDATE/DELETE ON medicare.*        → 应用运行时（无 DDL 权限）
--
-- 密码不硬编码随机值：`.env` 里 MYSQL_APP_PASSWORD / MYSQL_MIGRATE_PASSWORD 由
-- scripts/dev-env.sh 随机生成，必须在**同一个 mysql 会话**里注入，例如：
--
--   { echo "SET @app_password='${MYSQL_APP_PASSWORD}';";
--     echo "SET @migrate_password='${MYSQL_MIGRATE_PASSWORD}';";
--     cat scripts/sql/01_accounts.sql; } | mysql -uroot -p"$MYSQL_ROOT_PASSWORD"
--
-- 未注入时回落到开发默认值（仅限本机开发；生产必须注入）。
-- mysql 的 initdb.d 无法直接读环境变量，故用会话变量 + PREPARE
-- （MySQL 8.4 允许 CREATE USER / ALTER USER 作为 prepared statement）。
-- =============================================================================

SET @app_password     = IFNULL(@app_password,     'medicare_app_dev_only_change_me');
SET @migrate_password = IFNULL(@migrate_password, 'medicare_migrate_dev_only_change_me');

-- -----------------------------------------------------------------------------
-- medicare_app —— 应用运行时账号（DML only）
-- -----------------------------------------------------------------------------
SET @sql = CONCAT('CREATE USER IF NOT EXISTS ''medicare_app''@''%'' IDENTIFIED BY ''', @app_password, '''');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 已存在时也要收敛到当前 .env 的密码（reset --db 后旧密码会失效）
SET @sql = CONCAT('ALTER USER ''medicare_app''@''%'' IDENTIFIED BY ''', @app_password, '''');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

GRANT SELECT, INSERT, UPDATE, DELETE ON `medicare`.* TO 'medicare_app'@'%';

-- -----------------------------------------------------------------------------
-- medicare_migrate —— 迁移账号（Flyway 需要 CREATE/ALTER/INDEX/REFERENCES 等）
-- -----------------------------------------------------------------------------
SET @sql = CONCAT('CREATE USER IF NOT EXISTS ''medicare_migrate''@''%'' IDENTIFIED BY ''', @migrate_password, '''');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = CONCAT('ALTER USER ''medicare_migrate''@''%'' IDENTIFIED BY ''', @migrate_password, '''');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

GRANT ALL PRIVILEGES ON `medicare`.* TO 'medicare_migrate'@'%';

-- -----------------------------------------------------------------------------
-- 审计表只允许追加：应用账号不得 UPDATE / DELETE
-- IF EXISTS（MySQL 8.0.30+）让「本来就没有这条表级授权」只告警、不报 ERROR 1141。
-- -----------------------------------------------------------------------------
REVOKE IF EXISTS UPDATE, DELETE ON `medicare`.`audit_event` FROM 'medicare_app'@'%';

-- ⚠️ 已知限制（务必读，别被上一行骗了）：
--   MySQL 的权限是各层级取并集，REVOKE 只能删掉**同一层级**的授权记录，
--   无法从 `GRANT ... ON medicare.*` 里单独扣掉某张表的权限。
--   所以上面这条 REVOKE 在 medicare_app 只有库级 DML 时是 no-op（只发 warning）。
--   要真正实现 ADR-009「只增不改不删」，需二选一（由安全 lane 决策，本脚本未擅自改变授权模型）：
--     A. 改为按表授权：对除 audit_event 外的每张表 GRANT SELECT,INSERT,UPDATE,DELETE，
--        对 audit_event 只 GRANT SELECT,INSERT（代价：每次新增表都要同步补授权）；
--     B. 在 audit_event 上加 BEFORE UPDATE / BEFORE DELETE 触发器
--        SIGNAL SQLSTATE '45000'（对所有账号生效，含 root）。
--   代码侧纪律（不提供 UPDATE/DELETE 接口）见 ADR-009。

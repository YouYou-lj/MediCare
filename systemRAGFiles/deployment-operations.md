# 部署与运维手册

> **所属系统**: MediCare 智慧医疗门诊管理系统
> **文档类型**: RAG 检索文档 — 部署运维
> **相关文件**: `compose.yaml`、`scripts/dev-env.sh`、`docs/ops/local-dev.md`、`docs/design/environment-isolation.md`

---

## 1. 环境要求

### 1.1 开发环境

| 组件 | 版本 / 说明 |
|------|-------------|
| 操作系统 | macOS（Apple Silicon）或 Linux |
| Docker | Docker Desktop，或由 `scripts/dev-env.sh` 管理的项目内 Lima VM |
| JDK | 17+（仅 IDE / 宿主直跑后端时需要；构建与测试走项目内 Maven） |
| Node.js | >= 22.13（仅前端开发 / 构建需要） |
| 磁盘 | 建议预留 20 GiB 以上 |

工具链（limactl / docker / docker-compose / maven）由 `scripts/dev-env.sh init` 下载并做 sha256 校验后
落到 `.tools/`；Maven 仓库、npm 缓存、密钥、数据库卷全部固定在仓库内（`.tools/`、`.cache/`、`.data/`），
不写宿主 `~/.m2`、`~/.npm`、`~/.docker`、`~/.lima`。

### 1.2 生产环境

| 组件 | 建议配置 |
|------|----------|
| 操作系统 | Linux（x86_64 / arm64） |
| Docker Engine + Compose | 支持 `--profile` 与 healthcheck |
| MySQL | 8.4，字符集 utf8mb4，数据卷持久化 |
| Valkey | 8（Redis 协议），持久化 AOF |
| Qdrant | 1.15.5，向量数据卷持久化 |
| 内存 | 后端 >= 2 GB；前端仅为静态资源，无特殊要求 |
| 反向代理 | 可选；交付形态自带 nginx 同源网关 |

镜像 tag 钉版本（MySQL 8.4 / Valkey 8 / Qdrant 1.15.5），不要使用 `latest`。

---

## 2. 服务与端口

| 服务 | 宿主端口 | Compose profile | 说明 |
|------|----------|-----------------|------|
| mysql | 13306 | infra/dev/app/ci | 库名 `medicare`，utf8mb4，时区 `Asia/Shanghai` |
| valkey | 16379 | infra/dev/app/ci | 会话 / 缓存 / 限流，Redis 协议 |
| qdrant | 16333 / 16334 | infra/dev/app/ci | HTTP / gRPC，RAG 向量库 |
| adminer | 18081 | infra/dev | MySQL Web 管理界面 |
| db-init-accounts | — | infra/dev/app/ci | 一次性：创建 `medicare_app` / `medicare_migrate` 账号 |
| db-migrate | — | infra/dev/app/ci | 一次性：Flyway 迁移，成功退出后 app 才启动 |
| backend | 18080 | app/ci | Spring Boot，非 root（10001），只读根文件系统 |
| web | 18000 | app/ci | nginx：托管前端构建产物 + 反代 `/api` |

所有宿主端口只绑定 `127.0.0.1`；端口基数 `MEDICARE_PORT_BASE`（默认 10000），整体平移只改这一个变量。

---

## 3. 数据层启动与数据库迁移

### 3.1 初始化与启动

```bash
./scripts/dev-env.sh init      # 一次性：下载工具链、生成密钥、采集宿主基线
./scripts/dev-env.sh up        # 启动 MySQL / Valkey / Qdrant，并执行迁移
./scripts/dev-env.sh doctor    # 10 项隔离与健康检查
```

- 三个 MySQL 密钥（root / app / migrate）由 `init` 随机生成并写入 `.data/secrets/env.local`（权限 600，不入库）。
- `up` 会等待 `db-init-accounts` 与 `db-migrate` 两个一次性容器成功退出，并打印 `schema @ V8`。
- 数据库连接串、账号与端口通过环境变量注入 compose，不写死在代码里。

### 3.2 迁移

迁移由 **Flyway** 管理：脚本位于 `medicare-server/src/main/resources/db/migration/`，
**只增不改**；应用以 `ddl-auto: validate` 启动，schema 与实体漂移会直接启动失败。

| 版本 | 内容 |
|---|---|
| V1 | 基线：核心业务表 |
| V2 | 唯一初始管理员 `admin` |
| V3 | 审计事件表 |
| V4 | 演示主数据（科室 / 医生 / 药品 / 未来 7 天排班；不种患者与用户） |
| V5 | 收费项目与价格（`fee_schedule`，仅应收计价） |
| V6 | 幂等键表 |
| V7 | 知识库文档 ACL（`scope/owner_id/department_id/review_status/sensitivity`） |
| V8 | `sys_user.security_version`（跨实例会话吊销） |

空库重建（会清空业务数据）：

```bash
./scripts/dev-env.sh reset --db --yes
./scripts/dev-env.sh up
```

### 3.3 账号权限

`db-init-accounts` 创建两个账号：`medicare_app`（应用运行期连库）与 `medicare_migrate`（Flyway 迁移）。
生产环境应复核两者的授权范围，应用账号不需要 DDL 权限。

---

## 4. 交付形态部署（app profile）

### 4.1 构建与启动

```bash
./scripts/dev-env.sh up
set -a; . .data/secrets/env.local; set +a       # 直接跑 docker compose 前载入密钥
docker compose --profile app build backend web
docker compose --profile app up -d backend web
```

启动顺序由 compose 保证：`db-migrate` 成功退出 → `backend` healthy → `web` 启动。
验证：

```bash
curl -s http://127.0.0.1:18080/actuator/health      # {"status":"UP"}
curl -s http://127.0.0.1:18000/healthz              # ok
```

浏览器访问 `http://127.0.0.1:18000`（nginx 同源网关，`/api` 反代到 backend）。
前后端同源，生产环境不需要 CORS，Session Cookie 也是同站。

### 4.2 运行期加固

- backend 以非 root 用户（uid 10001）运行，根文件系统只读，仅 `/tmp` 为 tmpfs；
- 数据与上传通过命名卷/绑定挂载：`/app/systemRAGFiles`（系统知识库语料）、`/app/system-uploads`、
  `/app/data`（上传文件）；开发期 `systemRAGFiles` 可写，生产建议换只读卷；
- 健康检查：backend `GET /actuator/health`，web `GET /healthz`；
- 日志 `json-file` 轮转（10 MB × 3）。

### 4.3 生产配置建议

| 配置项 | 建议 |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod`（镜像默认） |
| `TLS_ENABLED` | 由入口反向代理终止 TLS 时保持 `false`，并只监听内网 |
| `AI_EXTERNAL_ENABLED` | 默认 `false`；确认合规后再开启 |
| `AI_API_KEY` / `AI_BASE_URL` | 由 secret manager 注入，不写入镜像与仓库 |
| `springdoc` | 生产可关闭 Swagger UI |

---

## 5. 开发形态

| 方式 | 命令 | 说明 |
|---|---|---|
| 后端容器 | `docker compose --profile app up -d backend` | 18080；改 Java 代码需重建镜像 |
| 宿主直跑后端 | `./scripts/dev-backend.sh` | 18082，profile=local，连容器的 mysql/valkey/qdrant |
| 前端 Vite | `./scripts/dev-web.sh` | 5173，`/api` 代理到 18080；可用 `MEDICARE_BACKEND_URL` 指向 18082 |

前端首次运行需安装依赖（缓存固定在 `.cache/npm`）：

```bash
cd medicare-web
export NPM_CONFIG_CACHE=$PWD/../.cache/npm
npm ci
```

`npm run dev` 由 Vite 提供 HMR；生产构建 `npm run build` 输出 `dist/`，由 web 镜像内的 nginx 托管。

---

## 6. 账号与首次登录

### 6.1 初始账号

| 用户名 | 角色 | 说明 |
|--------|------|------|
| `admin` | admin（`super_admin=1`） | 唯一初始账号（V2 种子）；初始口令见 `docs/ops/first-login.md`（DEV ONLY） |

首次登录后立即改密（`PUT /api/users/1/password`），旧会话随之失效。生产管理员口令必须由 secret manager
注入并轮换，禁止使用开发环境的一次性口令。

### 6.2 开发角色账号

开发库需要医生 / 药剂师角色时：

```bash
./scripts/dev/seed-dev-users.sh --dry-run
./scripts/dev/seed-dev-users.sh
```

脚本幂等创建 `doctor1`（role=doctor，绑定 `DOC-000001`）与 `pharmacist1`（role=pharmacist）；
默认口令只存在于脚本内（DEV ONLY），可用 `MEDICARE_DEV_DOCTOR_PASSWORD` /
`MEDICARE_DEV_PHARMACIST_PASSWORD` 覆盖；目标环境带 `prod` 标记时拒绝执行。

### 6.3 登录限制

登录接口限流 60 秒 10 次；写请求必须带 `X-XSRF-TOKEN`（从 `/api/auth/current` 响应头获取），
否则返回 403（文案为「请求校验失败，请刷新页面后重试」）。

---

## 7. AI 与知识库

### 7.1 运行模式与降级

`ai.external.enabled`（环境变量 `AI_EXTERNAL_ENABLED`）默认 `false`，`application.yml`、`compose.yaml`、
`.env.example` 三处默认值一致。

| 状态 | 条件 | `mode` | 行为 |
|---|---|---|---|
| 外发可用 | `AI_EXTERNAL_ENABLED=true` + `AI_API_KEY` 非空 + `AI_BASE_URL` 可达 | `external` | 真实外呼 |
| 运维关闭（默认） | `AI_EXTERNAL_ENABLED=false` | `local` | 纯本地关键词检索 |
| 无 Key | `AI_EXTERNAL_ENABLED=true` 但 `AI_API_KEY` 为空 | `local` | 纯本地关键词检索 |

关闭态：`POST /api/ai/chat` 返回 200 且 `provider=local`；流式先发 `degraded` 事件；
知识库上传 / 重建等必须 embedding 的写操作返回 422 + 可读原因（绝不 500、绝不静默外呼）。

探针：`GET /api/ai/status` 返回 `{mode, provider, model, externalEnabled, apiKeyConfigured, reason}`。

### 7.2 开启外发

在 `.data/secrets/env.local` 配置 `AI_API_KEY` / `AI_BASE_URL`（接口为 OpenAI 兼容，默认百炼 / DashScope），
再显式开启：

```bash
export AI_EXTERNAL_ENABLED=true
docker compose --profile app up -d backend
```

### 7.3 知识库

- 系统文档来自 `systemRAGFiles/`，修改后需重新生成 `systemRAGFiles/manifest.sha256`；
- 用户文档由管理员上传（md/txt/html/pdf/doc/docx/pptx），v1.0 上传即 `APPROVED`（无审核 UI，已知偏离）；
- 仅 `APPROVED` 文档进入检索；ACL 依据 `scope` / `owner_id` / `department_id` 判定，越权 403；
- 重建索引：`POST /api/ai/rag/reindex`（仅 SUPER_ADMIN；外发关闭 / 无 Key 时 422）。

---

## 8. 常见问题排查

### 8.1 后端启动失败 / 不 healthy

1. `docker compose --profile app ps` 看 `db-migrate` 是否成功退出、backend 是否 healthy；
2. `docker compose --profile app logs backend --tail 200` 看首个异常；
3. 常见根因：MySQL 未 healthy、`ddl-auto: validate` 与 schema 漂移（需重新迁移）、密钥未注入。

### 8.2 Flyway 校验失败 / schema 漂移

迁移只增不改，出现版本冲突或 checksum 不一致时，先用 `./scripts/dev-env.sh status` 确认当前版本；
开发库可直接 `reset --db --yes` 后重建。生产库禁止直接删卷，先备份并评估手工迁移。

### 8.3 前端 403（写请求）

写请求缺少 `X-XSRF-TOKEN` 或 Cookie 不同源。确认通过 `http://127.0.0.1:18000` 访问（同源网关），
或本地 Vite 代理地址正确。

### 8.4 登录 429

登录限流 60 秒 10 次。等待一分钟后重试，不要并发跑多个 E2E。

### 8.5 AI 上传/重建返回 422

默认外发关闭或缺少 Key，属预期降级。按 7.2 配置密钥并显式开启 `AI_EXTERNAL_ENABLED=true`；
普通问答在本地模式下仍返回 200。

### 8.6 端口冲突

所有端口 = `MEDICARE_PORT_BASE` + 服务默认端口。改变基数即可整体平移，例如：

```bash
MEDICARE_PORT_BASE=20000 ./scripts/dev-env.sh up
```

### 8.7 网关页面还是旧版本

web 镜像是构建产物：改前端后需 `docker compose --profile app build web && docker compose --profile app up -d web`；
开发态用 `./scripts/dev-web.sh`（Vite HMR）不受影响。

---

## 9. 备份与恢复

### 9.1 备份

```bash
./scripts/ops/backup-db.sh                 # 逻辑备份到 .data/backups/medicare-<ts>.sql.gz
./scripts/ops/backup-db.sh --encrypt       # 同时 AES256 加密（需 BACKUP_PASSPHRASE）
```

备份包含：`mysqldump --single-transaction` 全库（含 routines/triggers/events）、上传文件目录，
以及 `MANIFEST`（git 提交、各产物 sha256、每张表行数）。口令只从 `.data/secrets/env.local` 读取，
不进入命令行参数。

### 9.2 恢复演练

```bash
./scripts/acceptance/restore-drill.sh --fresh-backup
```

演练会新建 `medicare_drill` 库并恢复，逐表比对行数与 `CHECKSUM TABLE`、校验 admin 口令哈希，
再用真实后端镜像起临时实例做一次真实登录，最后销毁演练库与临时容器；不触碰源库。

---

## 10. 升级与回滚

升级步骤：

1. 备份数据库与上传文件（9.1）；
2. 拉取新代码，`docker compose --profile app build backend web`；
3. `docker compose --profile app up -d`（Flyway 自动前向迁移）；
4. 验证 `/actuator/health`、`/healthz`、登录与主流程。

回滚：Flyway 不提供 down 迁移，回滚 = 部署上一个镜像 tag + 用升级前备份恢复数据库；
升级前必须确认备份可恢复（可先跑 restore-drill）。

---

## 11. 技术栈版本清单

| 依赖/组件 | 版本 | 用途 |
|-----------|------|------|
| Spring Boot | 3.2.5 | 后端框架 |
| Java | 17（运行镜像 JDK 21） | 编程语言 |
| Hibernate | 6.4.x | ORM 框架 |
| MySQL Connector | 8.3.0 | 数据库驱动 |
| Spring Security | 6.2.x | 认证 / 授权 / CSRF |
| SpringDoc OpenAPI | 2.5.0 | API 文档 |
| PDFBox | 2.0.31 | PDF 解析 |
| Apache POI | 5.2.5 | Office 文档解析 |
| Flyway（db-migrate 容器） | 9.22.3 | 数据库迁移 |
| Vue | 3.5 | 前端框架 |
| TypeScript | 5.9 | 类型系统 |
| Vite | 7.x | 构建工具 |
| Element Plus | 2.x | UI 组件库 |
| ECharts | 6.x | 图表库 |
| Pinia | 2.x | 状态管理 |
| Axios | 1.x | HTTP 客户端 |
| Node.js | >= 22.13 | 前端构建 / E2E |

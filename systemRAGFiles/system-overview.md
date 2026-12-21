# MediCare 系统概述与整体架构

> **所属系统**: MediCare 智慧医疗门诊管理系统
> **文档类型**: RAG 检索文档 — 系统级概述
> **版本**: v1.0.0

---

## 1. 系统简介

MediCare 是面向单机构门诊的智慧医疗信息管理系统，采用**前后端分离**架构，覆盖患者管理、
挂号预约、医生工作站、病历管理、处方管理、药品库存等核心业务。系统内置 AI 助手与知识库检索，
支持管理员上传文档并基于向量检索问答。

v1.0.0 的两条范围决策：

- **不含门诊收费**：只记录处方应收金额（服务端计价），现金线下收取；无收费单、日结、票据号，
  也不做「未收费不得发药」。
- **AI 外发默认关闭**：`ai.external.enabled=false` 为默认值，运行期不发起任何外部模型调用，
  降级为本地关键词检索；需要真实模型时显式开启。

---

## 2. 技术栈总览

| 层级 | 技术选型 | 版本 |
|------|----------|------|
| 后端框架 | Spring Boot | 3.2.5 |
| 后端语言 | Java（编译目标 17；运行镜像 JDK 21） | 17 |
| 持久层 | Spring Data JPA + Hibernate | 6.4.x |
| 数据库 | MySQL | 8.4 |
| 缓存 / 会话 | Valkey（Redis 协议） | 8 |
| 向量库 | Qdrant | 1.15.5 |
| 安全 | Spring Security（Session + CSRF） | 6.2.x |
| API 文档 | SpringDoc OpenAPI (Swagger UI) | 2.5.0 |
| 数据库迁移 | Flyway | V1–V8 |
| 文档解析 | Apache PDFBox + Apache POI | 2.0.31 / 5.2.5 |
| 前端框架 | Vue / TypeScript | 3.5 / 5.9 |
| UI 组件库 | Element Plus | 2.x |
| 构建工具 | Vite / Node.js | 7.x / >= 22.13 |
| 图表库 | ECharts | 6.x |
| 状态管理 | Pinia | 2.x |
| 路由 | Vue Router | 4.x |
| HTTP 客户端 | Axios | 1.x |
| AI 服务 | OpenAI 兼容接口（默认阿里云百炼 / DashScope） | 可配置 |

---

## 3. 项目目录结构

```text
MediCare/
├── medicare-server/                  # 后端（Spring Boot 3 + Maven）
│   ├── src/main/java/com/medicare/
│   │   ├── MediCareApplication.java   # 启动类
│   │   ├── platform/                  # 结果/分页契约、Security、审计、幂等、金额
│   │   ├── identity/                  # 用户、角色、会话与吊销
│   │   ├── masterdata/                # 科室、医生、排班号源、药品目录与价格
│   │   ├── clinical/                  # 患者、挂号、病历、处方
│   │   ├── pharmacy/                  # 库存、出入库、发药扣减、流水
│   │   ├── knowledge/                 # 知识库文档、分块、检索、文档 ACL
│   │   ├── reporting/                 # 仪表盘只读聚合
│   │   └── ai/                        # AI 外发策略（默认关闭）
│   ├── src/main/resources/
│   │   ├── application.yml            # 主配置（AI 外发默认 false）
│   │   ├── application-{local,prod}.yml
│   │   ├── ai/                        # AI 助手提示词等资源
│   │   └── db/migration/              # Flyway 迁移 V1–V8（只增不改）
│   └── pom.xml
│
├── medicare-web/                     # 前端（Vue 3 + TypeScript + Vite）
│   ├── src/
│   │   ├── api/                       # 各模块 API 封装
│   │   ├── app/                       # 路由、布局与应用入口
│   │   ├── components/                # 公共组件（AI 助手浮窗等）
│   │   ├── shared/                    # 分页/表格/API 类型等共享层
│   │   ├── stores/                    # Pinia 状态
│   │   └── views/                     # 页面视图
│   ├── e2e/                           # Playwright E2E
│   └── package.json
│
├── scripts/                          # 环境 / 开发 / 验收脚本
│   ├── dev-env.sh                     # 唯一环境入口（init/up/doctor/…）
│   ├── dev-backend.sh、dev-web.sh     # 宿主直跑后端 / Vite 前端
│   ├── dev/seed-dev-users.sh          # 开发角色账号种子（doctor1/pharmacist1）
│   ├── acceptance/                    # E2E、冒烟、性能、备份恢复、文档校验、安全扫描
│   └── ops/backup-db.sh               # 逻辑备份 + 上传文件备份
│
├── systemRAGFiles/                   # 系统知识库语料（RAG 检索文档）
│   └── manifest.sha256                # 内容哈希清单（docs-check 校验）
├── docs/                             # ADR、设计、审计、运维文档
├── deploy/                           # 环境部署资产
├── compose.yaml                      # 容器编排（infra/dev/app/ci profiles）
├── SPEC.md                           # 规格书
└── CAPABILITY-MAP.md                 # 模块边界与依赖方向
```

---

## 4. 核心功能模块

| 模块 | 页面路径 | 主要角色 | 后端入口 |
|------|----------|----------|----------|
| 登录 | `/login` | 未登录 | `AuthController` |
| 首页仪表盘 | `/dashboard` | admin/doctor/pharmacist | `DashboardController` |
| 患者管理 | `/patients` | admin/doctor | `PatientController` |
| 基础数据 | `/basic-data` | admin/doctor | `DepartmentController`、`DoctorController`、`UserController`、`ScheduleController` |
| 挂号预约 | `/registration` | admin/doctor | `RegistrationController` |
| 医生工作站 | `/workstation` | admin/doctor | `MedicalRecordController`（候诊队列） |
| 病历管理 | `/medical-records` | admin/doctor | `MedicalRecordController` |
| 药品库存 | `/pharmacy` | admin/doctor/pharmacist | `MedicineController` |
| 处方管理 | `/prescriptions` | admin/doctor/pharmacist | `PrescriptionController` |
| 系统设置 | `/settings` | admin/doctor/pharmacist | `UserController` |
| 知识库上传 | `/knowledge-upload` | admin | `KnowledgeController` |
| 知识库管理 | `/knowledge-manage` | admin | `KnowledgeController` |
| AI 助手浮窗 | 全局悬浮 | 所有登录用户 | `AiController` |

接口返回统一 `Result<T>`；集合接口统一 `PageResponse{items,page,size,total,totalPages}`
（`page` 从 0 起、`size` 默认 20 上限 100）。

---

## 5. 系统角色

| 角色标识 | 角色名称 | 可访问模块 |
|----------|----------|------------|
| `admin` | 系统管理员 | 全部模块（`super_admin=1` 为超级管理员） |
| `doctor` | 医生 | 仪表盘、患者管理、基础数据、医生工作站、病历、药品库存、处方、设置 |
| `pharmacist` | 药剂师 | 仪表盘、药品库存、处方、设置 |

角色存 `sys_user.role`，由 Spring Security 的 `@PreAuthorize` 与前端路由守卫共同控制；
未知角色 fail-closed（不授予业务权限）。

---

## 6. 账号

| 用户名 | 角色 | 说明 |
|--------|------|------|
| `admin` | admin | 唯一初始账号（V2 种子），初始口令见 `docs/ops/first-login.md`（DEV ONLY，首次登录立即改密） |
| `doctor1` | doctor | 开发库角色账号，由 `scripts/dev/seed-dev-users.sh` 幂等创建（DEV ONLY） |
| `pharmacist1` | pharmacist | 同上 |

生产环境的管理员口令必须由 secret manager 注入并在首次登录后轮换。

---

## 7. 服务端口

| 服务 | 宿主端口 | 说明 |
|------|----------|------|
| MySQL | 13306 | 容器 `mysql`，库名 `medicare` |
| Valkey（Redis 协议） | 16379 | 容器 `valkey`，会话 / 缓存 / 限流 |
| Qdrant HTTP / gRPC | 16333 / 16334 | 容器 `qdrant`，RAG 向量库 |
| Adminer | 18081 | 容器 `adminer`（开发用） |
| backend（交付形态） | 18080 | 容器 `backend` |
| web 同源网关 | 18000 | 容器 `web`（nginx，托管 SPA + 反代 `/api`） |
| backend（宿主直跑） | 18082 | `scripts/dev-backend.sh` |
| Vite dev server | 5173 | `scripts/dev-web.sh` |

默认端口基数 `MEDICARE_PORT_BASE=10000`，所有宿主端口只绑定 `127.0.0.1`。

---

## 8. 关键设计约束

- 认证方式：基于 **HttpSession** 的 Session-Cookie 认证；写请求（POST/PUT/DELETE）需带 `X-XSRF-TOKEN`。
- 权限控制：Spring Security 过滤链 + `@PreAuthorize` + `Role`；`super_admin` 代替硬编码 `id == 1L`。
- 会话吊销：`sys_user.security_version` 落库（V8），`CurrentUserProvider` 以 DB 为权威（5 秒缓存 + 本节点主动失效）。
- 数据库迁移：Flyway 管理（`db/migration/`，只增不改），应用以 `ddl-auto: validate` 启动校验 schema。
- 金额：处方金额由服务端用 `Money` 计算，前端只展示；v1.0 只表达应收，不含收费（ADR-015）。
- 幂等：处方创建、药品入/出库接受可选 `Idempotency-Key`（ADR-013 语义：同 key 同 body 重放首次结果，
  不同 body 409）。
- 审计：关键写操作写 `audit_event`，可选 SHA-256 哈希链（`prev_hash` + `hash`）。
- AI 集成：OpenAI 兼容接口，密钥只从环境变量注入；`ai.external.enabled` 默认 `false`，
  关闭态 chat 返回 200 + `provider=local`，必须 embedding 的管理写操作返回 422 且原因可读。
- RAG 知识库：系统文档来自 `systemRAGFiles/`，用户文档由管理员上传；仅 `review_status=APPROVED`
  的文档进入检索；ACL 依据 `scope` / `owner_id` / `department_id` 判定（V7）。
- 文档解析：支持 PDF、Word（.doc/.docx）、PowerPoint（.ppt/.pptx）、Markdown、HTML、纯文本等。

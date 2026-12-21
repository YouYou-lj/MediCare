# MediCare 智慧门诊管理系统

![version](https://img.shields.io/badge/version-1.0-0f766e)
![Java](https://img.shields.io/badge/Java-17-2f6f9f)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.5-6db33f)
![Vue](https://img.shields.io/badge/Vue-3.5-42b883)
![MySQL](https://img.shields.io/badge/MySQL-8.4-4479a1)

[English](README.md) | 简体中文

MediCare 是面向单机构门诊的业务系统，覆盖患者建档、挂号、接诊、病历、处方、发药和药品库存。前后端分为两个独立服务，一条 Docker Compose 命令即可构建并启动整套系统。系统支持管理员、医生、药剂师三类角色。

V1.0 不包含收费模块。处方保存服务端计算的应收金额，实际收款在线下完成。外部 AI 模型默认关闭；开启之前，AI 助手只使用本地知识检索。

## 界面

| 登录 | 门诊概览 |
| --- | --- |
| ![登录](docs/images/login.png) | ![门诊概览](docs/images/dashboard.png) |

| 医生工作站 | 药品库存 |
| --- | --- |
| ![医生工作站](docs/images/workstation.png) | ![药品库存](docs/images/pharmacy.png) |

| 挂号预约 | AI 助手 |
| --- | --- |
| ![挂号预约](docs/images/registration.png) | ![AI 助手](docs/images/ai-assistant.png) |

## 功能

| 模块 | 能力 | 角色 |
| --- | --- | --- |
| 门诊概览 | 今日挂号、候诊队列、库存预警、近 7 日趋势、快捷入口 | 全部 |
| 患者管理 | 患者建档、查询、编辑，按角色控制写权限 | 管理员、医生 |
| 挂号预约 | 按科室、医生、日期和时段查询号源，挂号、退号并释放号源 | 管理员、医生 |
| 医生工作站 | 候诊队列、叫号、书写病历、完成就诊 | 医生 |
| 病历管理 | 查询病历、续诊，每次挂号对应一份病历 | 管理员、医生 |
| 处方管理 | 开方并由服务端计价，发药、退药、作废 | 医生、药剂师 |
| 药品库存 | 药品目录、入库、出库、库存预警、库存流水 | 管理员、药剂师 |
| 基础数据 | 科室、医生、排班、用户维护 | 管理员 |
| AI 助手 | 混合检索问答、会话历史、按角色生成工作提醒，回答后给出操作建议，用户确认后跳转到对应页面 | 全部 |
| AI 受控操作 | 通过目录配置药品与库存操作、患者建档与修改、处方发药退药作废、叫号与退号、页面导航。执行前展示结果卡和可编辑表单 | 按角色与页面权限匹配 |
| 知识库 | 上传、索引和检索文档，按文档归属与可见范围控制访问 | 管理员 |
| 医学知识 | 高血压、2 型糖尿病的门诊随访与健康教育资料，来源为 WHO 公开内容，不构成诊疗建议 | 全部 |

## 技术栈

| 分层 | 技术 |
| --- | --- |
| 后端 | Spring Boot 3.2.5、Spring Security（Session + CSRF）、Spring Data JPA、Flyway |
| 数据 | MySQL 8.4、Valkey 8、Qdrant 1.15.5 |
| 前端 | Vue 3.5、TypeScript 5.9、Element Plus 2.14、ECharts 6、Pinia、Vite 7 |
| 网关与部署 | Nginx 托管静态资源并反代 `/api`，前后端均使用多阶段 Docker 构建 |
| 本地运行 | Docker Compose v2，编排 MySQL、Valkey、Qdrant、一次性账号初始化容器、Flyway 迁移容器、后端与 Web 网关 |

## 项目框架

后端是模块化单体。每个业务模块通过 `api` 和 `spi` 包向其他模块提供接口，领域模型、应用服务和基础设施实现留在模块内部。`medicare-server/src/main/java/com/medicare/` 下的主要包如下：

```text
platform/     统一结果与分页类型、安全、审计、幂等、金额
identity/     用户、角色、会话吊销
masterdata/   科室、医生、排班、药品目录与价格
clinical/     患者、挂号、病历、处方
pharmacy/     库存、出入库、发药扣减、库存流水
knowledge/    文档、分块、检索、文档 ACL
reporting/    仪表盘只读聚合
ai/           AI 可用性判断、Agent 内核、受控操作、RAG 适配
```

前端是 Vue 3 单页应用，源码位于 `medicare-web/src/`：

```text
views/        挂号、医生工作站、药房、设置等功能页面
components/   通用界面组件
shared/       API 客户端、共享组合式函数与共享组件
stores/       Pinia 状态管理
styles/       全局样式与设计变量
router/       前端路由与导航守卫
```

运行时，Nginx 托管前端构建产物，并把 `/api` 转发到同源的后端服务。后端启动时只校验数据库结构，数据库迁移由独立的 Flyway 容器执行。MySQL 保存业务数据，Valkey 保存会话与缓存，Qdrant 保存知识检索使用的向量。

### 目录结构

```text
.
├── compose.yaml                 完整的 Docker Compose 编排
├── .env.example                 端口、镜像和可选的 AI 配置
├── scripts/
│   ├── docker-start.sh          一键启动脚本
│   └── sql/01_accounts.sql      Compose 启动时执行的数据库账号初始化脚本
├── medicare-server/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/medicare/   后端业务模块
│       └── resources/           配置、数据库迁移、AI 资源
├── medicare-web/
│   ├── Dockerfile
│   ├── nginx.conf
│   ├── package.json
│   └── src/                     Vue 应用源码
├── systemRAGFiles/              AI 助手内置知识文档
└── docs/images/                 README 使用的界面截图
```

## 克隆方式

需要 Git、Docker Engine 或 Docker Desktop（Compose v2）以及 Bash（macOS、Linux 或 WSL）。启动脚本还会用到 `curl`，以及 `openssl` 或 `od`。首次启动需要下载镜像并构建前后端，通常要几分钟。

```bash
git clone https://github.com/YouYou-lj/MediCare.git
cd MediCare
```

## Docker 一键启动

```bash
./scripts/docker-start.sh
```

脚本按顺序做三件事：

1. 如果 `.env` 不存在，从 `.env.example` 复制一份，并生成随机的 MySQL root、应用账号和迁移账号密码。
2. 下载 MySQL Connector/J 8.3.0 到 `.data/drivers/mysql-connector-j-8.3.0.jar`，校验 SHA-256。Flyway 迁移容器需要这个驱动。
3. 执行 `docker compose --profile app up -d --build`。

容器就绪后访问 <http://127.0.0.1:18000>。首次启动请等待迁移容器执行完成，运行 `docker compose --profile app ps` 可以查看各服务状态。

### 初始账号

| 用户名 | 密码 | 角色 |
| --- | --- | --- |
| `admin` | `MediCare@Dev2026` | 管理员 |

该账号仅供本地使用，首次登录后请修改密码。

### 端口

所有映射到宿主机的端口都只绑定 `127.0.0.1`。

| 服务 | 默认宿主端口 |
| --- | --- |
| Web 网关 | 18000 |
| 后端 API | 18080 |
| MySQL | 13306 |
| Valkey | 16379 |
| Qdrant HTTP / gRPC | 16333 / 16334 |

如果端口已被占用，修改 `.env` 中对应的值，再运行一次 `./scripts/docker-start.sh`。

### 停止与清理

```bash
# 停止应用容器，保留数据卷
docker compose --profile app down

# 停止容器，并删除 MySQL、Valkey、Qdrant 和上传文件的数据卷
docker compose --profile app down -v
```

`.env` 和 `.data/` 已写入 `.gitignore`，不会被提交。

## AI 配置

`.env.example` 默认设置 `AI_EXTERNAL_ENABLED=false`，助手不会调用外部模型。需要接入模型服务时，在 `.env` 中加入以下配置，然后重新运行 `./scripts/docker-start.sh`：

```dotenv
AI_EXTERNAL_ENABLED=true
AI_BASE_URL=https://<你的模型地址>/compatible-mode/v1
AI_API_KEY=<你的 API Key>
AI_MODEL=deepseek-v4.1-flash-1214
AI_ENABLE_THINKING=false
```

`AI_BASE_URL` 支持 OpenAI 兼容接口。阿里云 MaaS 地址会被后端统一规范到 `/compatible-mode/v1`。API Key 只保存在 `.env` 中。Qdrant 已包含在 Compose 编排内，启用嵌入模型后用于向量检索。

## 许可证

[MIT](LICENSE)

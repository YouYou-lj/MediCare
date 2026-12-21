# MediCare

![version](https://img.shields.io/badge/version-1.0-0f766e)
![Java](https://img.shields.io/badge/Java-17-2f6f9f)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.5-6db33f)
![Vue](https://img.shields.io/badge/Vue-3.5-42b883)
![MySQL](https://img.shields.io/badge/MySQL-8.4-4479a1)

English | [简体中文](README.zh-CN.md)

MediCare is an outpatient information system for a single clinic. It covers patient registration, appointment booking, consultation, medical records, prescriptions, dispensing, and medicine stock. The backend and frontend are separate services, and one Docker Compose command builds and starts the full stack. The system has three roles: administrator, doctor, and pharmacist.

Version 1.0 has no cashier or billing module. A prescription stores the amount calculated by the server; payment is collected outside the system. Calls to external AI models are off by default. Until you enable them, the assistant only uses local knowledge retrieval.

## Screenshots

| Login | Outpatient overview |
| --- | --- |
| ![Login](docs/images/login.png) | ![Outpatient overview](docs/images/dashboard.png) |

| Doctor workstation | Pharmacy stock |
| --- | --- |
| ![Doctor workstation](docs/images/workstation.png) | ![Pharmacy stock](docs/images/pharmacy.png) |

| Registration | AI assistant |
| --- | --- |
| ![Registration](docs/images/registration.png) | ![AI assistant](docs/images/ai-assistant.png) |

## Features

| Module | What it does | Roles |
| --- | --- | --- |
| Outpatient overview | Daily registrations, waiting list, low-stock alerts, seven-day trend, shortcuts | All |
| Patients | Create, search, and edit patient records with role-based write access | Administrator, doctor |
| Registration | Search available slots by department, doctor, date, and session; register or cancel and release the slot | Administrator, doctor |
| Doctor workstation | Waiting queue, call next patient, write medical records, complete a visit | Doctor |
| Medical records | Search records, start a follow-up visit; one record per registration | Administrator, doctor |
| Prescriptions | Create prescriptions with server-side pricing, dispense, return, and void | Doctor, pharmacist |
| Pharmacy stock | Medicine catalog, stock in and out, low-stock alerts, stock history | Administrator, pharmacist |
| Master data | Departments, doctors, schedules, and user accounts | Administrator |
| AI assistant | Answers from hybrid retrieval, keeps chat history, shows role-specific reminders, and suggests next actions that open the matching page after confirmation | All |
| AI actions | Catalog-driven medicine and stock changes, patient edits, prescription dispensing and returns, queue actions, and page navigation. Results appear as cards and editable forms before execution | Matches role and page permissions |
| Knowledge base | Upload, index, and search documents; access is scoped by document ownership and visibility | Administrator |
| Medical reference | Outpatient follow-up and health education notes for hypertension and type 2 diabetes, based on public WHO material; not medical advice | All |

## Tech stack

| Layer | Technology |
| --- | --- |
| Backend | Spring Boot 3.2.5, Spring Security with session and CSRF protection, Spring Data JPA, Flyway |
| Data | MySQL 8.4, Valkey 8, Qdrant 1.15.5 |
| Frontend | Vue 3.5, TypeScript 5.9, Element Plus 2.14, ECharts 6, Pinia, Vite 7 |
| Serving | Nginx for static files and the `/api` reverse proxy, multi-stage Docker builds |
| Local runtime | Docker Compose v2 with MySQL, Valkey, Qdrant, a one-shot account setup container, a Flyway migration container, the backend, and the web gateway |

## Architecture

The backend is a modular monolith. Each business module exposes `api` and `spi` packages to the other modules and keeps its domain, application, and infrastructure classes inside the module. The main packages under `medicare-server/src/main/java/com/medicare/` are:

```text
platform/     shared result and paging types, security, audit, idempotency, money
identity/     users, roles, session revocation
masterdata/   departments, doctors, schedules, medicine catalog, prices
clinical/     patients, registrations, medical records, prescriptions
pharmacy/     stock, stock movements, dispensing, stock history
knowledge/    documents, chunks, retrieval, document ACL
reporting/    read-only dashboard aggregations
ai/           AI availability, agent kernel, controlled actions, RAG adapters
```

The frontend is a Vue 3 single-page application under `medicare-web/src/`:

```text
views/        feature pages such as registration, doctor, pharmacy, and settings
components/   shared UI components
shared/       API clients, shared composables, and shared components
stores/       Pinia stores
styles/       global styles and design tokens
router/       client-side routes and guards
```

At runtime, Nginx serves the built frontend and forwards `/api` to the backend on the same origin. The backend validates the database schema at startup; Flyway runs migrations in a separate container. MySQL stores business data, Valkey stores sessions and cache entries, and Qdrant stores vector embeddings for knowledge retrieval.

### Repository layout

```text
.
├── compose.yaml                 full Docker Compose stack
├── .env.example                 ports, images, and optional AI settings
├── scripts/
│   ├── docker-start.sh          one-command local start
│   └── sql/01_accounts.sql      database account setup run by Compose
├── medicare-server/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/medicare/   backend modules
│       └── resources/           configuration, migrations, AI resources
├── medicare-web/
│   ├── Dockerfile
│   ├── nginx.conf
│   ├── package.json
│   └── src/                     Vue application
├── systemRAGFiles/              built-in knowledge documents for the AI assistant
└── docs/images/                 screenshots used in this README
```

## Quick start

You need Git, Docker Engine or Docker Desktop with Compose v2, and a Bash shell (macOS, Linux, or WSL). The startup script also uses `curl` and either `openssl` or `od`. The first start downloads the Docker images and builds both applications, so it takes a few minutes.

```bash
git clone https://github.com/YouYou-lj/MediCare.git
cd MediCare
./scripts/docker-start.sh
```

The script does three things:

1. Creates `.env` from `.env.example` if it does not exist and adds random passwords for the MySQL root, application, and migration accounts.
2. Downloads MySQL Connector/J 8.3.0 to `.data/drivers/mysql-connector-j-8.3.0.jar` and verifies its SHA-256 checksum. The Flyway container needs this driver.
3. Runs `docker compose --profile app up -d --build`.

When the stack is up, open <http://127.0.0.1:18000>. Wait for the migration container to finish on the first run; `docker compose --profile app ps` shows the service state.

### Initial account

| Username | Password | Role |
| --- | --- | --- |
| `admin` | `MediCare@Dev2026` | Administrator |

This account is for local use. Change the password after the first login.

### Ports

All published ports bind to `127.0.0.1`.

| Service | Default host port |
| --- | --- |
| Web gateway | 18000 |
| Backend API | 18080 |
| MySQL | 13306 |
| Valkey | 16379 |
| Qdrant HTTP / gRPC | 16333 / 16334 |

To avoid a port conflict, change the matching value in `.env` and run `./scripts/docker-start.sh` again.

### Stop and reset

```bash
# Stop the application containers; data volumes remain
docker compose --profile app down

# Stop the containers and delete the MySQL, Valkey, Qdrant, and upload volumes
docker compose --profile app down -v
```

`.env` and `.data/` are listed in `.gitignore` and are not committed.

## AI configuration

The default `.env.example` keeps `AI_EXTERNAL_ENABLED=false`, so the assistant makes no outbound model calls. To connect a model service, add these values to `.env` and run `./scripts/docker-start.sh` again:

```dotenv
AI_EXTERNAL_ENABLED=true
AI_BASE_URL=https://<your-model-endpoint>/compatible-mode/v1
AI_API_KEY=<your-api-key>
AI_MODEL=deepseek-v4.1-flash-1214
AI_ENABLE_THINKING=false
```

`AI_BASE_URL` accepts an OpenAI-compatible endpoint. The backend normalizes Aliyun MaaS addresses to `/compatible-mode/v1`. Keep API keys in `.env` only. The Qdrant container is part of the Compose stack and is used for vector retrieval when embeddings are enabled.

## License

[MIT](LICENSE)

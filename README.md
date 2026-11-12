# MKH Agency OS

Internal agency operations platform for MKH Digital Solution (SMC-Private) Limited.

**Status:** all modules have their API and screens. The Spring Boot build and the end-to-end run against the running app are still owed, because the build workspace cannot reach Maven Central. Offline checks cover the gap meanwhile (see below). Details: [docs/07-implementation-status.md](docs/07-implementation-status.md).

## Entry point

`/` is the MKH Portal landing page (the owner's design) and `/login` its portal login with the three doors:
Admin (Founder), Employee and Growth Partner. All three use the same authentication; after sign-in each user lands on
their own dashboard (`/dashboard`, or `/portal` for Growth Partners). Source: `frontend/src/features/landing`.

## Repository layout

```
backend/    Spring Boot 4.1 application (Java 23 language level, runs on JDK 25 LTS)
  src/main/resources/db/migration   Flyway migrations (only source of schema truth)
  src/main/resources/documents      PDF stationery, layout specs and fonts (docs/06)
frontend/   React 19 + TypeScript + Vite + Tailwind single-page app
infra/      Docker Compose, scripts
tools/      PDF fidelity, offline Java type-check + quote-to-cash flow test, SQL checker
docs/       Decisions, architecture, database, plan, traceability, access control, PDFs, status
```

## Documents

| File | What it holds |
|---|---|
| [00-decisions-log](docs/00-decisions-log.md) | Confirmed rules, assumptions, pending decisions with adopted defaults, conflicts |
| [01-architecture](docs/01-architecture.md) | Stack, verified versions, modules, security, cross-cutting design |
| [02-database-design](docs/02-database-design.md) | Schema, constraints, reporting definitions |
| [03-implementation-plan](docs/03-implementation-plan.md) | Phases, exit criteria, setup |
| [04-traceability-matrix](docs/04-traceability-matrix.md) | Every requirement → module, phase, test, status |
| [05-access-control](docs/05-access-control.md) | Founder / Executive (Ali, 83%) / Standard / Growth Partner (client portal) permissions, account flows |
| [06-pdf-documents](docs/06-pdf-documents.md) | Reference-matched invoice and payslip PDFs |
| [07-implementation-status](docs/07-implementation-status.md) | What is built and verified, blockers |
| [08-deployment](docs/08-deployment.md) | Production server, configuration, first start, backups |

## Running the checks

```bash
# Database: migrations + business-rule tests on a local PostgreSQL 16
DB_ADMIN_URL=postgresql://postgres:<password>@localhost/postgres infra/scripts/verify-db.sh

# Every backend SQL statement prepared against that schema (pip install "psycopg[binary]")
python3 tools/sql-check/check.py postgresql://mkh:<password>@localhost/mkh_migtest backend/src/main/java

# Backend: compile + unit + Modulith tests; integration tests on PostgreSQL when the two URLs are set (Java 25)
cd backend && IT_DB_URL=jdbc:postgresql://localhost:5432/mkh_it IT_FLOW_DB_URL=jdbc:postgresql://localhost:5432/mkh_flow mvn -B verify
cd backend && mvn -B test -Dtest=DocumentRendererTest && cd .. && tools/pdf-fidelity/verify.sh   # PDFs against the references

# Frontend
cd frontend && npm ci && npm run lint && npm run typecheck && npm test && npm run build

# Live verification: the real jar on PostgreSQL + local SMTP sink, live API/security suite, Chrome E2E for all four profiles
python3 tools/live/smtp_sink.py /tmp/live/mail &        # pip install aiosmtpd requests playwright
tools/live/run-all.sh                                   # fresh DB, 99 API checks, 38 browser checks (docs/07)
```

## Running the app locally

```bash
cp .env.example .env        # fill DB_PASSWORD, JWT_SIGNING_KEY, FOUNDER_* (never commit .env)
docker compose -f infra/docker-compose.yml --env-file .env up -d     # PostgreSQL
set -a; . ./.env; set +a                                               # Spring Boot does not read .env itself
cd backend && mvn spring-boot:run                                     # API on :8080
cd frontend && npm run dev                                            # app on :5173, proxies /api
```

Production: [docs/08-deployment.md](docs/08-deployment.md).

## Production deployment

See [docs/DEPLOY.md](docs/DEPLOY.md): one command, `bash infra/deploy.sh`, on the VPS.

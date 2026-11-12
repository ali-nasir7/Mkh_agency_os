# 03 - Implementation Plan and Setup

> **Correction (7 Nov 2026, C-33):** Growth Partners are clients using a portal, not referral partners. Commission rules, commissions and lead/client attribution described below were removed by migration V12; the client portal is described in docs/05 §2 (Group G) and docs/07. Text below that mentions commissions is kept only as history.

Version 0.9 (draft), 7 November 2026.

## 1. Principles

- Each phase ends with features that work end to end (database → API → screen) and pass their tests. No placeholder screens, no mock APIs in the running app.
- A phase is "done" only when its exit criteria pass and its rows in the traceability matrix are marked Built + Tested.
- Work inside a phase that depends on a pending decision waits for it; everything else continues.
- Each phase ends with a short demo script you can follow yourself, and a list of what changed.

## 2. Phases

### Phase 1 - Foundation and identity

Scope:
- Repository layout (`backend/`, `frontend/`, `docs/`, `infra/`), Maven wrapper, Vite app, Docker Compose (PostgreSQL 16; no separate mail catcher, because with email disabled the app itself stores and displays rendered emails per MP §14), `.env.example`, GitHub Actions CI (build, test, lint, migration check).
- Spring Modulith structure with the module verifier running in tests.
- Common kernel: error model, paging, money, clock, request id, structured logging, secret masking.
- Design system: tokens, fonts, all primitives listed in docs/01 §8, app shell (Ink sidebar, top bar, page header), loading/empty/error states.
- Settings module: company profile, currencies, bank accounts, tax default 0%, numbering, lead sources, departments.
- Users, roles, permissions, grants. Auth: login, OTP (P-14), access/refresh tokens with rotation, logout, sessions list and revoke, lockout and rate limits, forgot/reset password, invitations (Admin invites Employee or Growth Partner, recipient sets password, account activates), suspend/reactivate.
- Audit log with Admin viewer. Files module with authorised download.
- Email outbox with templates (invitation, password reset, OTP), retries, dead-letter, Admin delivery history, test-email action, capture mode when disabled.
- Bootstrap: first Admin created from environment variables on an empty database, then the variable is ignored.

Exit criteria:
- Admin signs in, invites an Employee and a Growth Partner; both activate through the emailed link (captured in dev) and land on their own (empty but real) dashboards.
- Refresh rotation, reuse detection, lockout, reset expiry, invitation expiry and suspension all covered by integration tests.
- Authorisation test suite proves each role is refused on every other role's endpoints.
- No secrets in the repo (CI secret scan), no tokens in logs (log capture test).

### Phase 2 - Sales: catalogue, leads, clients, Growth Partners

Scope: service categories, services, packages (P-04); leads with Kanban and table views, filters, sorting, paging, search, notes, status history, activity timeline, follow-up reminders, assignment; CSV import with preview, validation and duplicate detection; Growth Partner lead submission and tracking (P-11); clients (manual creation by authorised users, conversion from lead), client notes; Growth Partner profiles and management screens; CSV export for leads and clients.

Exit: a Growth Partner submits a lead, Admin assigns it to an Employee, the Employee works it through the pipeline, Admin converts it to a client; the partner sees only their lead and its status; every step appears on the timeline and in the audit log.

### Phase 3 - Delivery: projects and tasks

Scope: projects (all fields and statuses), team membership, project manager rights (P-12), milestones, task board and table, dependencies, comments, attachments, status history, deliverable uploads with review, progress tracking, deadline and due-date reminders, task-assigned and project-status emails, employee dashboard (assigned projects, tasks, upcoming deadlines, overdue tasks, recent activity).

Exit: the MP §13 workflow steps "client project created → employee receives tasks → project completed" pass as an automated end-to-end test.

### Phase 4 - Money: quotations, invoices, payments, retainers

Scope: quotations (one-time and monthly lines, send, accept, reject, expire, PDF); conversion to invoice + retainer (P-22); invoices (draft, issue, numbering P-16, cancel, credit notes P-21, PDF with brand template, issued/payment/overdue emails); payments with proof upload, exchange rate (P-07, P-08), void with reason; overdue job; retainers (create, pause, resume, cancel, monthly drafts P-09, renewal reminders, history).

Exit: invoice lifecycle and money arithmetic covered by unit tests (rounding, multi-line tax, discounts, partial payments, overpayment refusal, void, credit note, overdue transitions, currency rules). The MP §13 steps "invoice generated → payment recorded → status updates" pass end to end. PDFs reviewed by you against the brand book.

### Phase 5 - Finance, dashboards, search, reports

Scope: expenses with categories, receipts, approval (P-13); financial reports per docs/02 §3 with date ranges and CSV export; Admin dashboard (all MP §6.M metrics and charts, each with a text summary); Growth Partner dashboard; global search; reporting screens.

Exit: "financial dashboard reflects actual values" end-to-end test passes: numbers on screen equal numbers computed independently from the seeded transactions.

### Phase 6 - Commissions, hardening, release

Scope: commission rules and calculations (P-10), eligibility from payments, approval, payment marking, history, partner-facing view; full security review of every endpoint; performance check on large seeded data (100k leads, 50k invoices); accessibility pass; backup and restore runbook; deployment documentation (P-24, provisional on the rest of the master prompt).

Exit: the complete MP §13 end-to-end workflow passes in CI; permission boundary suite green; release checklist signed off by you.

> Note: my earlier message numbered phases 0-5. Phase 0 is this discovery; build phases are now 1-6, with "Sales" and "Delivery" split so each phase stays shippable.

## 3. Testing approach

| Layer | Tooling | What it proves |
|---|---|---|
| Unit | JUnit, Mockito, AssertJ | Money/tax/rounding, status machines, commission rules, token handling |
| Module integration | Spring Modulith `@ApplicationModuleTest` | A module works alone with its events |
| Repository | Spring Data tests on PostgreSQL 16 | Queries, constraints, scope filters |
| API / security | MockMvc / RestTestClient | Validation, error shape, role and ownership refusals |
| Migration | Flyway on empty DB + `ddl-auto=validate` | Schema and entities agree |
| Email | Local SMTP test server (GreenMail) | Send, retry, backoff, dead-letter, sanitised errors |
| Frontend | Vitest + Testing Library | Components, form validation, route guards |
| End to end | Playwright against the real backend and DB | MP §13 workflows and permission boundaries |

## 4. Setup requirements

### 4.1 Blockers in this workspace (found today)

| Need | Status here | Effect | Fix |
|---|---|---|---|
| Maven Central (`repo.maven.apache.org`, `repo1.maven.org`) | **Blocked** by the workspace network policy (HTTP 403) | Backend cannot download Spring Boot or any library, so it cannot be compiled or tested here | Allow these hosts in this environment's network settings |
| Docker Hub (`registry-1.docker.io`, `auth.docker.io`, `production.cloudflare.docker.com`) | **Blocked**; Docker daemon also not running | Docker Compose and Testcontainers can't run here | Optional. I use the local PostgreSQL 16 server here; Docker is used on your machine and in CI |
| JDK 23 | Not installable (not in Ubuntu packages; Adoptium blocked) | See P-01 | JDK 25 is installable from Ubuntu packages |
| npm registry | Allowed | Frontend can be built and tested here | none |
| PostgreSQL 16 server | Installed | Integration tests can run here | none |
| GitHub | Reachable; `gh` not logged in | Not needed until you push | You connect later (C-09) |

Until Maven Central is allowed, I can build and test the frontend and the database migrations (with plain SQL against local PostgreSQL), but not the Spring backend. Under C-10, Phase 1 should not start until this is fixed.

### 4.2 Things I need from you

1. The rest of the master prompt (P-02).
2. Answers to the pending decisions in docs/00 §3. The ones that block Phase 1: P-01, P-03, P-14, P-17, P-18, P-23. The rest can come later in the phase that needs them.
3. Logo master files (SVG and PNG): white, black and red colourways, and the standalone target (P-17).
4. Status colours decision: palette-only badges, or approve green/amber as a brand exception (docs/01 §8).
5. For real email later (not needed for development): a Gmail account for sending, with 2-Step Verification on and an app password created for SMTP. It goes into `MAIL_USERNAME` / `MAIL_PASSWORD` on the server only, never into the repo.

### 4.3 Environment variables (names only; values never committed)

```
# App
APP_ENV=dev|test|prod
APP_BASE_URL=            # used in email links
APP_CORS_ALLOWED_ORIGINS=
APP_TIMEZONE=Asia/Karachi

# Database
DB_URL=  DB_USERNAME=  DB_PASSWORD=

# Security
JWT_SIGNING_KEY=         # 256-bit+, base64
BOOTSTRAP_ADMIN_EMAIL=  BOOTSTRAP_ADMIN_NAME=  BOOTSTRAP_ADMIN_PASSWORD=   # used once on an empty DB

# Mail
APP_MAIL_ENABLED=false
MAIL_HOST=smtp.gmail.com  MAIL_PORT=587  MAIL_USERNAME=  MAIL_PASSWORD=
APP_MAIL_FROM=  APP_MAIL_REPLY_TO=
APP_MAIL_CAPTURE_SECRETS=false   # dev only, refused in prod (P-23)

# Files
FILE_STORAGE_DRIVER=local
FILE_STORAGE_LOCAL_ROOT=./storage
```

### 4.4 Your machine (to run it yourself)

JDK 25 (runs the Java 23 code, see P-01), Node 22 LTS, Docker Desktop (for PostgreSQL via Compose), Git. A `make`-free `README` will give copy-paste commands for Windows and macOS.

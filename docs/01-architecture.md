# 01 - Architecture

> **Correction (7 Nov 2026, C-33):** Growth Partners are clients using a portal, not referral partners. Commission rules, commissions and lead/client attribution described below were removed by migration V12; the client portal is described in docs/05 §2 (Group G) and docs/07. Text below that mentions commissions is kept only as history.

Version 0.9 (draft), 7 November 2026. Sections that the missing part of the master prompt may change are marked **(provisional)**.

## 1. Shape of the system

One deployable backend (a modular monolith), one single-page frontend, one PostgreSQL database.

```
Browser (React SPA)
   │  HTTPS, JSON, Bearer access token; refresh token in HttpOnly cookie
   ▼
Reverse proxy (TLS, security headers, serves SPA, forwards /api)      (provisional: deployment)
   ▼
Spring Boot application  ──►  PostgreSQL 16
   │                          ▲
   ├─ scheduled jobs ─────────┘  (email outbox, overdue invoices, retainer drafts, reminders)
   ├─ SMTP (Gmail, port 587, STARTTLS)
   └─ file storage (local disk now, S3-compatible later)
```

No microservices, no message broker, no Redis in V1 (P-18). Modules talk through Java interfaces and in-process events. If one part ever needs to scale on its own, its boundary is already clean enough to extract.

## 2. Technology stack and verified versions

Maven Central is blocked from this workspace (docs/03 §Setup), so exact patch numbers could not be read from the repository itself. The release lines below were verified from Spring's own release announcements and Boot's managed dependency list. The first backend build will pin the latest patch of each line and record it in `docs/versions.md`.

### Backend

| Component | Line | Why / compatibility evidence |
|---|---|---|
| Java (language level) | **23** (`maven.compiler.release=23`) | Owner decision. Runtime: see P-01 (recommended JDK 25 LTS). |
| Spring Boot | **4.1.x** (4.1.1 released 20 Aug 2026) | Every 3.x line is out of OSS support (3.5 ended 30 Jun 2026). 4.1 is the current recommended line, OSS-supported to July 2027, supports Java 17 to 25. 4.0 ends OSS support Dec 2026, so it is not chosen. |
| Spring Framework | 7.0.x | Managed by Boot 4.1. |
| Spring Security | 7.1.x | Released alongside Boot 4.1. |
| Spring Modulith | 2.1.x | 2.1.0 released alongside Boot 4.1; 2.1.1 since. (2.2 targets Boot 4.2, still milestone.) |
| Hibernate ORM | 7.2.x | Managed by Boot 4.1. |
| Hibernate Validator (Bean Validation) | 9.1 | Managed by Boot 4.1. |
| Flyway | 12.x (Boot 4.1 manages 12.4) | Plus `flyway-database-postgresql`. |
| PostgreSQL JDBC | managed | |
| springdoc-openapi | Boot 4 compatible line | OpenAPI 3 + Swagger UI. Version confirmed at first build. |
| Spring Mail, Scheduling, Thymeleaf | managed | Thymeleaf renders both emails and PDF templates. |
| OpenHTMLtoPDF (`io.github.openhtmltopdf` fork) | latest | HTML/CSS to PDF with embedded Anton and Inter. |
| MapStruct | latest 1.6+ | Entity ↔ DTO mapping, compile-time. |
| Bucket4j (core) | latest | In-process rate limiting. |
| Apache Tika (core) | latest | Detects the real file type of uploads. |
| JUnit Jupiter, Mockito, AssertJ | managed by Boot 4.1 (Mockito 5.22) | The prompt says JUnit 5. Boot 4.1 manages the JUnit version; the major version will be recorded at first build. |
| Testcontainers | 2.0.x | Used in CI. In this workspace Docker is unavailable, so integration tests point at the local PostgreSQL 16 server instead (same tests, different connection). |
| ArchUnit / Modulith verifier | latest | Fails the build if a module reaches into another module's internals. |

Not used: Redis (P-18), Kafka/RabbitMQ, Kubernetes, Lombok (records and explicit code instead, to keep generated code out of business logic).

### Frontend (versions checked on npm today)

| Package | Version line | Note |
|---|---|---|
| React | 19.x | |
| Vite | 8.x | Requires Node 20.19+ or 22.12+ (workspace has Node 22). |
| TypeScript | **6.0.x** | Not 7.0: `typescript-eslint` 8.x supports TypeScript below 6.1 only. |
| Tailwind CSS | 4.x | Brand tokens defined as CSS theme variables. |
| React Router | 8.x | |
| TanStack Query | 5.x | Server state, caching, invalidation. |
| TanStack Table | 9.x | Headless data tables with server-side paging and sorting. |
| React Hook Form + @hookform/resolvers | 7.x | |
| Zod | 4.x | Shared form schemas. |
| Recharts | 3.x | |
| Lucide React | latest | 24 px, 2 px stroke, which matches BB p.21. |
| Radix UI primitives | latest | Accessible dialog, dropdown, select, tabs, popover. Styled by us. |
| react-day-picker | 10.x | Date picker. |
| @fontsource/anton, @fontsource/inter | 5.x | Self-hosted fonts, no external font CDN. |
| Vitest, Testing Library, MSW (tests only), Playwright | current | MSW is used only inside tests, never in the running app. |

## 3. Backend module boundaries

Root package `com.mkh.agencyos`. Each module is a top-level package. Its root package holds its **public API** (interfaces, DTOs, events). Everything in sub-packages (`internal/…`) is private to the module. Spring Modulith verifies this at test time.

```
common         shared kernel: Money, CurrencyCode, ids, error model, paging, base entities
config         security filter chain, CORS, Jackson, OpenAPI, clock, scheduling
users          app_user, roles, access levels, permission catalogue, grants (docs/05)
auth           login, JWT, refresh rotation, invitations, password reset, OTP, sessions, lockout
audit          append-only audit log, request context
settings       company profile, bank accounts, currencies, tax default, numbering, lead sources, terms
files          upload, storage abstraction, metadata, authorised download
notifications  email outbox, templates, delivery attempts, in-app notifications
employees      employee profiles, departments, workload
growthpartners partner profiles, commission rules, commissions
catalog        service categories, services, packages
leads          leads, notes, status history, CSV import, duplicates, follow-ups
clients        clients, notes, lead conversion target
quotations     quotations, items, send/accept/reject, conversion to invoice + retainer
projects       projects, members, milestones, comments, deliverables
tasks          tasks, dependencies, comments, attachments, status history
billing        invoices, items, payments, credit notes, overdue job
documents      reference-matched PDF rendering: stationery + layout specs (docs/06)
retainers      retainers, monthly invoice drafts, renewal reminders
finance        expenses, expense categories, financial reports
analytics      role dashboards (read-only queries)
search         global search (read-only, role-scoped)
bootstrap      first admin creation, reference data seeding
```

### Allowed dependencies (arrows point to what a module may call)

```
common, config  ◄── everyone
users ◄── auth, employees, growthpartners
audit, settings, files ◄── all business modules
notifications ◄── (listens to events; called directly only by auth for security mail)

catalog ◄── leads, quotations, projects, retainers, billing
clients ◄── leads (conversion), quotations, projects, billing, retainers
leads ◄── quotations
quotations ──► billing (create invoice), retainers (create retainer)
retainers ──► billing (create invoice drafts)
projects ◄── tasks
billing, finance, retainers, leads, projects, tasks ◄── analytics, search (read-only query APIs)
```

**Rules that keep it from turning into a tangle:**

- `growthpartners` never calls `billing`. It listens for `PaymentRecorded` and `PaymentVoided` events and recalculates commission eligibility.
- `notifications` never gets called by business modules for normal mail. Modules publish events (`InvitationCreated`, `InvoiceIssued`, `PaymentRecorded`, `TaskAssigned`, `ProjectStatusChanged`, `FollowUpDue`, `InvoiceOverdue`); notifications listens and decides what to send.
- Events go through Spring Modulith's event publication registry (a database table), so an event is never lost if the app restarts between the business transaction and the listener.
- No module reads another module's tables. Cross-module reads go through the owner module's query interface.
- Controllers return DTOs only. Entities never leave their module.

### Inside a module

```
leads/
  LeadApi.java                  public interface used by other modules
  LeadSummary.java, events…     public records
  internal/
    web/       LeadController, request/response DTOs, validation
    service/   LeadService (transactions, authorisation, business rules)
    domain/    Lead entity, LeadStatus, invariants
    persistence/ LeadRepository (Spring Data JPA), specifications
    mapper/    MapStruct mappers
```

## 4. API conventions

- Base path `/api/v1`. JSON. OpenAPI document at `/api/v1/openapi`, Swagger UI enabled outside production only.
- Lists: `?page=0&size=25&sort=createdAt,desc` plus filters. Maximum page size 100. Response: `{ items, page, size, totalItems, totalPages }`.
- Errors: RFC 9457 Problem Details, always with `code` (stable, machine-readable), `title`, `detail`, `traceId`, and `errors[]` for field validation. Stack traces never sent to the client.
- Writes on versioned records send the `version` they edited. A stale version returns 409 Conflict with a clear message.
- Money in JSON: `{ "amount": "65000.00", "currency": "PKR" }`. Strings, never floating point.
- CSV export endpoints stream rows server-side with the same filters as the list.

## 5. Security design

| Concern | Design |
|---|---|
| Passwords | BCrypt cost 12 through Spring's `DelegatingPasswordEncoder`, so the algorithm can be upgraded later without a reset. Minimum length 12, checked against a common-password list. |
| Access token | JWT, HS256, 15 minutes, held in frontend memory only. Signing key from environment (at least 256 bits). Claims: user id, role, permissions version. |
| Refresh token | Random 256-bit value. Only its SHA-256 hash is stored. HttpOnly, Secure, SameSite=Strict cookie, path `/api/v1/auth`. Rotated on every use. Reusing an old one revokes the whole session family and is audited. 14-day lifetime. |
| CSRF | Normal API calls use Bearer tokens, so they are not CSRF-exposed. The cookie-based endpoints (`/auth/refresh`, `/auth/logout`) also require a custom header and a matching `Origin`. |
| Invitations | 256-bit token, SHA-256 hash stored, single use, 72-hour expiry, revocable. Accepting one sets the password and activates the account in one transaction. |
| Password reset | Same token pattern, 30-minute expiry, single use. The response is the same whether or not the email exists. All sessions are revoked after a reset. |
| OTP | 6 digits, hashed, 10-minute expiry, 5 attempts (P-14 for where it applies). |
| Brute force | Per IP and per account limits on login, OTP, reset and invitation endpoints. Account locks for 15 minutes after 5 failures (stored in the database, so it survives restarts). |
| Sessions | Users see their active sessions and revoke them. Admin can revoke any user's sessions. Suspension revokes all sessions immediately. |
| Authorisation | Layer 1: `@PreAuthorize` on each endpoint for role/permission. Layer 2: ownership checks in services (an Employee can only touch projects they are a member of and tasks assigned to them; a Growth Partner only their own leads and commissions). Every list query is filtered by the caller's scope inside the repository query, not after loading. |
| Input | Bean Validation on every request DTO. Parameterised JPA queries only. Sort fields whitelisted. Rich text not accepted in V1 (plain text with line breaks), so stored XSS has no entry point. React escapes output by default. |
| Headers | CSP, HSTS, X-Content-Type-Options, Referrer-Policy, frame-ancestors none. CORS allowlist from environment. |
| Files | Type detected from content (Tika), not from the extension. Allowlist per category. Random storage keys. Never served from a public path; downloads go through an authorised endpoint with `Content-Disposition: attachment`. |
| Logging | Structured JSON logs with request id. A log filter masks known secret fields. Tokens, passwords, OTPs and cookies are never logged. Email addresses are logged only as hashes in security events. |
| Secrets | Environment variables only. `.env.example` lists names with no values. The app refuses to start in production with missing or default secrets. |
| Audit | Login success/failure, lockouts, session revocation, invitations, role/permission changes, suspensions, every financial write (invoice issue/cancel, payment record/void, credit note, commission approve/pay, expense approve), settings changes, exports. Before/after values with secrets stripped. |

### Role scope summary

> Superseded by docs/05 (Founder, Executive, Standard, Growth Partner). "Admin" below means Founder; Executive rights are listed in docs/05 §3.

| Area | Admin | Employee | Growth Partner |
|---|---|---|---|
| Users, roles, settings, audit | full | none | none |
| Employees | full | own profile | none |
| Growth Partners, commission rules | full | none | own profile, own commissions |
| Leads | all | assigned to them (more if granted) | submitted by or assigned to them; limited fields |
| Clients | all | clients of their projects (read) | none (sees conversion status only on their leads) |
| Quotations, invoices, payments, retainers, expenses, finance reports | full | none (unless granted) | none |
| Projects | all | member projects | none |
| Tasks | all | own tasks; all tasks in projects they manage (P-12) | none |
| Files | all | files on their projects/tasks | none |
| Dashboards | admin | employee | growth partner |

## 6. Cross-cutting designs

### 6.1 Money, tax and currency

- `Money(amount BigDecimal, currency CurrencyCode)` value object; arithmetic between different currencies throws.
- Tax rate resolution for a new line: line's explicit rate → service's default rate (if set) → company default (0% by default). The resolved rate is copied onto the line. Changing a default never changes existing documents.
- Every document line stores its subtotal, tax and total. Document totals are sums of lines. Totals are recalculated on the server; client-sent totals are ignored.
- Exchange rates are typed in by Admin (no external rate feed in V1). PKR documents store rate 1.

### 6.2 Invoice lifecycle

```
DRAFT ──issue──► ISSUED ──payment<total──► PARTIALLY_PAID ──payment=balance──► PAID
  │                │  └────────────────── payment=total ──────────────────────┘
  │                └──due date passed (daily job)──► OVERDUE ──payments──► PARTIALLY_PAID/PAID
  └─delete (drafts only)        ISSUED/OVERDUE (no payments) ──cancel──► CANCELLED
```

- Status is derived from amounts and dates inside one service method, never set directly from the API.
- Recording a payment: lock the invoice row (optimistic version), insert payment, recompute paid/balance/status, write audit, publish `PaymentRecorded`. All in one transaction.
- Overpayment is rejected.
- Invoice with any recorded payment cannot be cancelled; use a credit note (P-21).
- Numbers assigned at issue time from a locked sequence row, so drafts do not consume numbers and there are no gaps.

### 6.3 Quotation conversion

`Accept` on a quotation, in one transaction:
1. If it belongs to a lead, convert the lead to a client (or link the existing client).
2. One-time lines → one draft invoice (lines copied, each linked to its quotation line).
3. Monthly lines → one retainer per service line (amount, currency, tax, start date), linked to the quotation.
4. Quotation becomes CONVERTED; links to the created records are shown on it.
5. Repeating the action is impossible (status check plus unique constraints).

### 6.4 Email delivery (outbox)

- Business transaction inserts an `email_delivery` row (PENDING). Nothing is sent inside the business transaction.
- A scheduler (every 15 s) claims rows with `FOR UPDATE SKIP LOCKED`, renders the Thymeleaf template, sends, writes an `email_attempt`.
- Retry with exponential backoff: 1 min, 5 min, 25 min, 2 h, 10 h. After 5 failed attempts: DEAD. Admin sees failures and can retry or cancel.
- Errors recorded as SMTP reply code, exception class and a sanitised message (credentials and addresses removed).
- `APP_MAIL_ENABLED=false`: rows are rendered and marked CAPTURED instead of sent; Admin can open them (secret links redacted unless P-23's dev flag is on).
- Startup validates mail config when enabled (host, port, from address, credentials present) and fails fast with a clear message. It does **not** send a test email. Admin has a "Send test email" action.
- Provider abstraction `MailTransport` so Gmail SMTP can be replaced later.
- Templates: HTML plus plain-text version, branded per BB (Ink header with white logo, Inter body, red rule, text-only signature per BB p.25).

### 6.5 Files

`StorageService` interface: `LocalDiskStorage` now, `S3Storage` later. Storage key = random UUID path. Metadata row in `uploaded_file`. Deletion is soft (row marked, file kept for audit) for payment proofs and receipts; other categories are physically deleted after 30 days in a purge job.

Allowed types (proposal): images (png, jpg, webp), pdf, docx, xlsx, csv, zip, mp4, mov. Limits: P-15.

### 6.6 PDF documents

**Superseded by docs/06 (exact reproduction of the reference PDFs with Apache PDFBox).** Original plan, kept for history: Thymeleaf HTML templates rendered by OpenHTMLtoPDF, A4, following BB p.24: chevron bars top and bottom, black-on-paper logo top-left, Anton title, Inter body, red section banners, MKH watermark at 5% opacity, dotted footer with "Confidential and proprietary", company line and page number. Totals table, bank details from Settings, payment status. Fonts embedded. Each issued document's PDF is stored, so the downloaded file never changes after issue.

### 6.7 Scheduled jobs

| Job | When (PKT) |
|---|---|
| Email outbox dispatcher | every 15 s |
| Mark overdue invoices + overdue emails | daily 00:10 |
| Retainer invoice drafts | daily 06:00 (P-09) |
| Renewal reminders, follow-up reminders, task and project deadline reminders | daily 08:00 |
| Expired invitations/tokens cleanup, file purge | daily 03:00 |

Jobs are idempotent (safe to run twice) and use a database lock so only one instance runs each job.

### 6.8 Observability

Actuator health and info only (secured). Structured JSON logs with request id. Every API error log carries the trace id that the client sees.

## 7. Frontend architecture

```
frontend/src/
  app/          providers (QueryClient, Router, Auth), error boundary, layout shell
  components/
    ui/         design system primitives
    layout/     sidebar, top bar, page header, section
    shared/     data table, filters bar, money display, status badges, timeline, file uploader
  features/<module>/   api.ts (query hooks), schemas.ts (zod), pages/, components/
  lib/          api client, auth/token store, formatters (money, dates in PKT), permissions
  routes/       route tree, guards per role/permission
  types/        generated API types
```

- API client: one `fetch` wrapper. Attaches the access token, refreshes once on 401, retries the original request, logs out on refresh failure. Concurrent 401s share one refresh call.
- TypeScript API types generated from the backend OpenAPI document, so frontend and backend can't drift silently.
- Route guards hide screens the role can't use; the backend still enforces every rule.
- Every list page uses server-side paging, sorting and filtering through the shared data table. URL holds filter state, so views are shareable and survive refresh.
- Every screen has designed loading (skeleton), empty and error states.

## 8. Design system (from the brand book)

| Token | Value | Source |
|---|---|---|
| `--color-red` (MKH Red) | `#A11D20` | BB p.14 |
| `--color-ink` | `#111111` (sidebar may use `#141414`) | BB p.14, p.26 |
| `--color-paper` | `#FFFFFF` | BB p.14 |
| `--color-wash` | `#F7F5F5` | BB p.14 |
| `--color-steel` | `#6E6E6E` (captions, footers, never headlines) | BB p.14 |
| `--color-line` | `#E3DEDE` (borders, dividers, table rules) | BB p.14 |
| Radius | 6 px | BB p.26 |
| Motion | 150 to 250 ms ease-out | BB p.26 |
| Display font | Anton, capitals, page titles 40 px, big numbers | BB p.16 |
| Text font | Inter: body 16 px/400, subhead 18 px/800, emphasis 600, caption 13 px Steel | BB p.16 |
| Red rule | 64 px under page titles and above key numbers | BB p.20 |
| Icons | Lucide, 24 px, 2 px stroke; service icons: monitor (web), code brackets (software), target (marketing), pen (design), play (video) | BB p.21 |
| Loading / avatar mark | the target motif, red on Ink or Paper | BB p.20 |

**Status colours.** The palette has no green, amber or blue, and BB p.15 says "no new colours". Status badges therefore use the palette only: Ink fill for positive/complete, Red outline or fill for overdue/blocked/needs attention, Wash with Steel text for neutral/draft, plus a text label and an icon on every badge so meaning never depends on colour alone. **If you want conventional green/amber status colours, that is a brand book exception only you can approve** (recorded as a question in the implementation plan).

**Charts.** Ink, Red, Steel and Line only, plus tints of Ink. Every chart has a one-sentence text summary under it (C-19).

**Components built first:** Button (primary red, one per screen; secondary Ink outline; ghost), Input, Textarea, Select, Combobox, Checkbox, Radio, Switch, Date picker, Money input, Modal, Drawer, Dropdown menu, Tabs, Data table (sorting, server paging, column visibility, row actions, bulk select), Pagination, Filters bar, Status badge, Toast, Confirmation dialog (typed confirmation for destructive financial actions), Empty state, Skeleton, Error state, Page header with red rule, KPI tile (Anton number), Timeline, File uploader, Avatar.

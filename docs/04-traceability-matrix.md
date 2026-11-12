# 04 - Requirements Traceability Matrix

Version 0.12, 7 November 2026 (updated continuously during the build). Since the owner switched to autonomous execution, rows marked `P-xx` run on the default recorded in docs/00 §5. "Admin" in older rows means the Founder; Executive rights are in docs/05.

Every requirement from the master prompt (MP), brand book (BB), the two samples (S-INV, S-PAY) and the owner's decisions (OWN) has one row. Nothing is dropped: items that are out of V1 or not software requirements are kept and marked as such.

**Status values**
- `Confirmed`: build as stated.
- `A-xx`: depends on an assumption in docs/00 (build only once the owner has seen it).
- `P-xx`: waiting on a pending decision in docs/00.
- `Done`: completed in Phase 0.
- `Superseded (C-33)`: the master prompt described Growth Partners as referral partners with commissions. The owner corrected this on 7 Nov 2026: a Growth Partner is a client using a portal. The row is kept for the record and replaced by the PORTAL rows.
- `Out of V1`: recorded, deliberately not built in V1, with the reason.
- `Not software`: a brand or governance rule that no screen or API can enforce; recorded so it is not lost.
- `Not received`: part of the master prompt I have not yet seen.

**Built / Tested** are ticked (☑) only when backed by evidence. Phases refer to docs/03.
- **Built ☑**: the API and the screen exist, the backend compiles and passes `mvn verify` with the real Spring Boot 4.1.1 dependencies, every SQL statement is prepared against the real schema (`tools/sql-check`), and the frontend passes `tsc`, ESLint and its build.
- **Tested ☑**: an automated test executed the behaviour: unit tests, database rule tests, the integration tests in `mvn verify` (`QuoteToCashFlowIT`, `PortalIsolationFlowIT`, `ApplicationBootIT`), or the live suites against the running app (`tools/live`: 99 API checks, 26 browser checks).
- **Still owed:** the Docker image build and the containerised production dry run (Docker Hub is still refused, docs/07).

Verification codes: `U` unit · `I` integration (API + DB) · `S` security/authorisation test · `M` migration test · `C` frontend component test · `E` end-to-end (Playwright) · `R` owner review (visual or document) · `Doc` documentation.

---

## GEN - Engineering rules (MP §2, OWN)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| GEN-01 | Inspect the existing workspace, assets and configuration first | MP §2 | - | 0 | Doc | Done (workspace empty) | ☑ | - |
| GEN-02 | Never blindly overwrite existing files | MP §2 | - | all | R | Confirmed | ☐ | ☐ |
| GEN-03 | No giant single-file app; clean, modular architecture, consistent naming | MP §2 | all | all | S (Modulith verifier) | Confirmed | ☑ | ☐ |
| GEN-04 | Every frontend feature connects to a real backend workflow | MP §2 | all | all | E | Confirmed | ☐ | ☐ |
| GEN-05 | Every backend feature has validation, authorisation and error handling | MP §2 | all | all | I, S | Confirmed | ☐ | ☐ |
| GEN-06 | No fake buttons, fake charts, hardcoded metrics or placeholder APIs | MP §2, BB p.21 | all | all | E, R | Confirmed | ☐ | ☐ |
| GEN-07 | No passwords, tokens or API secrets in source | MP §2 | config | 1 | S (CI secret scan) | Confirmed | ☐ | ☐ |
| GEN-08 | No sensitive information in logs | MP §2, §12 | common | 1 | S (log capture test) | Confirmed | ☐ | ☐ |
| GEN-09 | Modular monolith; no unnecessary microservices | MP §2, §3 | all | 1 | Doc | Confirmed | ☐ | - |
| GEN-10 | Architecture and implementation plan before code | MP §2, OWN | - | 0 | Doc | Done | ☑ | - |
| GEN-11 | Prioritise data integrity, security, maintainability, business usability | MP §2 | all | all | R | Confirmed | ☐ | ☐ |
| GEN-12 | No Kubernetes or complex infrastructure without concrete need | MP §3 | infra | 6 | Doc | Confirmed | ☐ | - |
| GEN-13 | Traceability checklist covering every requirement | OWN | docs | 0 | Doc | Done (this file) | ☑ | - |
| GEN-14 | Confirmed rules, assumptions and pending decisions kept separate | OWN | docs | 0 | Doc | Done (docs/00) | ☑ | - |
| GEN-15 | Conflicts between documents go to the owner, never resolved silently | OWN | docs | all | Doc | Confirmed | ☐ | - |
| GEN-16 | Every phase ends with working, tested functionality | OWN | all | all | E | Confirmed | ☐ | ☐ |
| GEN-17 | Git-ready structure, `.gitignore`, documentation; owner pushes later | OWN | repo | 0-1 | R | Confirmed (`.gitignore`, docs done) | ☐ | - |

## STK - Technology stack (MP §3, OWN)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| STK-01 | Java 23 | MP §3, OWN 3 | backend | 1 | I (build) | P-01 (runtime JDK) | ☐ | ☐ |
| STK-02 | Stable Spring Boot compatible with Java 23, verified against Modulith, Security, Hibernate, Flyway | OWN 3 | backend | 0-1 | Doc | Confirmed: Boot 4.1.x (docs/01 §2); patch pinned at first build | ☐ | - |
| STK-03 | Maven | MP §3 | backend | 1 | I | Confirmed (blocked by P-03) | ☐ | ☐ |
| STK-04 | Spring Web, Spring Security, JWT authentication | MP §3 | auth, config | 1 | S | Confirmed | ☐ | ☐ |
| STK-05 | Spring Data JPA / Hibernate, PostgreSQL, Flyway | MP §3 | all | 1 | M | Confirmed (PostgreSQL 16, A-14) | ☐ | ☐ |
| STK-06 | Bean Validation, Spring Mail, Spring Scheduling | MP §3 | common, notifications | 1 | I | Confirmed | ☐ | ☐ |
| STK-07 | Redis where justified | MP §3 | - | - | Doc | P-18 (proposal: not in V1) | ☐ | - |
| STK-08 | OpenAPI / Swagger | MP §3, §10 | config | 1 | I | Confirmed | ☐ | ☐ |
| STK-09 | JUnit 5, Mockito, Testcontainers where practical | MP §3 | backend | 1 | Doc | Confirmed (JUnit major per Boot 4.1; Testcontainers in CI, local PostgreSQL here) | ☐ | - |
| STK-10 | React, TypeScript, Vite, Tailwind, React Router, TanStack Query, React Hook Form, Zod, Recharts, Lucide | MP §3 | frontend | 1 | C | Confirmed (versions docs/01 §2) | ☑ | ☐ |
| STK-11 | Stable compatible versions chosen and documented | MP §3, OWN 3 | docs | 0-1 | Doc | Done for lines; patches recorded at first build | ☑ | - |
| STK-12 | Docker, Docker Compose, environment-based configuration | MP §3 | infra | 1 | R | Confirmed | ☐ | ☐ |
| STK-13 | GitHub Actions CI/CD | MP §3 | infra | 1 | R | Confirmed (CD part provisional, P-24) | ☐ | ☐ |
| STK-14 | Production deployment documentation | MP §3 | docs | 6 | Doc | P-24 | ☐ | - |

## DES - Design and brand (MP §4, BB, OWN 4)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| DES-01 | Premium, enterprise-grade interface at Linear/Vercel/Stripe/Attio quality | MP §4 | frontend | all | R | Confirmed | ☐ | ☐ |
| DES-02 | Clean typography, consistent spacing, subtle borders/shadows, careful tables, elegant charts, restrained interactions, high-quality empty/loading/error states | MP §4 | frontend | 1+ | R, C | Confirmed | ☐ | ☐ |
| DES-03 | Avoid: generic admin templates, gradients, glassmorphism, neon, overloaded dashboards, excessive animation, random cards, inconsistent buttons, decorative components | MP §4, BB p.15 | frontend | all | R | Confirmed | ☐ | ☐ |
| DES-04 | Reusable design system built before screens (buttons, inputs, selects, modals, drawers, dropdowns, tables, badges, tabs, pagination, date pickers, filters, toasts, confirmations, empty states, skeletons, error states) | MP §4 | frontend | 1 | C, R | Confirmed | ☑ | ☑ |
| DES-05 | One coherent product feel | MP §4 | frontend | all | R | Confirmed | ☐ | ☐ |
| DES-06 | Light mode only in V1 | OWN 4 | frontend | 1 | R | Confirmed | ☑ | ☐ |
| DES-07 | Palette tokens Red #A11D20, Ink #111111, Paper, Wash #F7F5F5, Steel #6E6E6E, Line #E3DEDE; ratio about 60/25/10/5; "if a layout feels red, it is wrong" | BB p.14 | frontend | 1 | R | Confirmed | ☑ | ☐ |
| DES-08 | Approved colour pairs and contrast; red never body text on Ink; no new colours; no gradients | BB p.15 | frontend | 1 | C (contrast check), R | Confirmed | ☑ | ☐ |
| DES-09 | Status badge colours within the palette | BB p.15 | frontend | 1 | R | P-25 | ☑ | ☐ |
| DES-10 | Anton (capitals, page titles 40 px, big numbers) and Inter (body 16 px, subhead 18 px/800, caption 13 px) only; never lowercase/italic/outlined Anton; fallbacks Arial Narrow Bold / Arial | BB p.16, p.17, p.26 | frontend, PDF | 1 | R | Confirmed | ☑ | ☐ |
| DES-11 | Headlines as statements end with a full stop; numbers always numerals; one idea per line | BB p.17 | templates, UI copy | all | R | Confirmed (applies to PDFs, emails, empty-state copy) | ☐ | ☐ |
| DES-12 | One primary MKH Red button per screen, Paper text, 6 px radius | BB p.26 | frontend | 1 | R | Confirmed | ☑ | ☐ |
| DES-13 | Surfaces Paper/Wash; dark sidebar Ink #141414 to #111111 | BB p.26 | frontend | 1 | R | Confirmed | ☑ | ☐ |
| DES-14 | Motion 150 to 250 ms ease-out; no bouncing or spinning | BB p.26 | frontend | 1 | R | Confirmed | ☑ | ☐ |
| DES-15 | Body text never below 13 px; every chart has a text summary | BB p.26 | frontend | 1, 5 | C, R | Confirmed | ☑ | ☐ |
| DES-16 | Logo from master files only; clear space; screen min 110 px; favicon/avatar = target on Ink; never stretched, tilted, recoloured, shadowed, black on red, on busy art | BB p.10-13, p.27 | frontend, PDF | 1 | R | P-17 (files needed) | ☑ | ☐ |
| DES-17 | Graphic devices: target motif for loading/avatar marks; single red bar on screens (never the full chevron); red rule 64 px; dotted rule | BB p.20 | frontend | 1 | R | Confirmed | ☑ | ☐ |
| DES-18 | Icons single-weight line, 2 px at 24 px, one library; fixed service icons (monitor, code brackets, target, pen, play); red only for the single most important icon | BB p.21 | frontend | 1 | R | Confirmed (Lucide) | ☑ | ☐ |
| DES-19 | Voice: direct, numbers first, no hype; banned words never in templates or UI copy | BB p.18-19 | templates | all | U (banned-word scan of templates), R | Confirmed | ☐ | ☐ |
| DES-20 | No long dashes in client-facing copy | BB p.24 | templates | 4 | U (template scan) | Confirmed | ☐ | ☐ |
| DES-21 | Responsive layouts | MP §4, §11 | frontend | all | E (mobile + desktop viewports) | Confirmed | ☑ | ☐ |

## ROLE - Users and access control (MP §5, OWN 2)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| ROLE-01 | Roles ADMIN, EMPLOYEE, GROWTH_PARTNER | MP §5 | users | 1 | S | Confirmed | ☐ | ☐ |
| ROLE-02 | Admin: manage employees, Growth Partners, services, leads, projects, clients, invoices, retainers, financial records, analytics, settings; approve sensitive operations; audit logs | MP §5 | all | 1-6 | S | Confirmed | ☑ | ☑ |
| ROLE-03 | Employee: assigned work, update assigned tasks and project progress, upload deliverables, internal notes, view relevant project info, submit for review, authorised modules only | MP §5 | projects, tasks | 3 | S | Confirmed (scope of extra grants: A-10) | ☑ | ☑ |
| ROLE-04 | Growth Partner (original MP wording: referral partner with leads and commissions). Replaced by PORTAL-01..10 | MP §5 | leads, growthpartners | 2, 6 | S | Superseded (C-33) | - | - |
| ROLE-05 | Label "Growth Partner", never "Client", for referral partners | MP §5 | frontend | 2 | R | Superseded (C-33) | - | - |
| ROLE-06 | Client and Growth Partner as separate entities: replaced; a Growth Partner account now belongs to one client (C-33, A-26) | OWN 2 | clients, growthpartners | 2 | S | Superseded (C-33) | - | - |
| ROLE-07 | No user reads another user's private or unauthorised records | MP §5 | all | all | S | Confirmed | ☐ | ☐ |
| ROLE-08 | Authorisation enforced on the backend at service/API level | MP §5, §12 | all | all | S | Confirmed | ☐ | ☐ |
| ROLE-09 | Client portal for clients to see work, approvals, reports | BB p.5, p.26 | - | - | - | P-05 (proposal: Out of V1) | ☐ | - |

## AUTH - Authentication and user management (MP §6.A)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| AUTH-01 | Admin, Employee and Growth Partner login | MP §6.A | auth | 1 | E | A-01 (one login page) | ☑ | ☑ |
| AUTH-02 | Secure password hashing | MP §6.A, §12 | auth | 1 | U | Confirmed (BCrypt 12) | ☑ | ☑ |
| AUTH-03 | JWT access tokens and validation | MP §6.A, §12 | auth | 1 | S | Confirmed | ☑ | ☑ |
| AUTH-04 | Refresh token rotation (with reuse detection) | MP §6.A, §12 | auth | 1 | S | Confirmed | ☑ | ☐ |
| AUTH-05 | Logout and token revocation | MP §6.A | auth | 1 | S | Confirmed | ☑ | ☑ |
| AUTH-06 | Forgot password and reset via email, with expiry | MP §6.A, §12 | auth | 1 | I, S | Confirmed | ☑ | ☐ |
| AUTH-07 | OTP verification where appropriate | MP §6.A | auth | 1 | S | P-14 | ☑ | ☑ |
| AUTH-08 | Account activation | MP §6.A | auth | 1 | E | Confirmed | ☑ | ☑ |
| AUTH-09 | Invitation onboarding: Admin enters name/email/role → secure token → email → time-limited link → set password → activate → invitation consumed | MP §6.A | auth | 1 | E, S | Confirmed | ☑ | ☑ |
| AUTH-10 | Invitation tokens never stored in plaintext; invitation expiry | MP §6.A, §12 | auth | 1 | S | Confirmed | ☑ | ☑ |
| AUTH-11 | Account suspension (revokes sessions) and reactivation | MP §6.A, §6.B | auth | 1 | S | Confirmed | ☑ | ☑ |
| AUTH-12 | Role and permission management | MP §6.A | users | 1 | S | A-10 | ☑ | ☑ |
| AUTH-13 | Session management | MP §6.A | auth | 1 | I | Confirmed | ☑ | ☐ |
| AUTH-14 | Login attempt protection, brute-force protection, rate limits on sensitive endpoints | MP §6.A, §12 | auth | 1 | S | Confirmed (in-process limits, P-18) | ☑ | ☑ |
| AUTH-15 | Audit logging of authentication events | MP §6.A | audit | 1 | I | Confirmed | ☑ | ☐ |
| AUTH-16 | Admin invites Employees and Growth Partners | MP §6.A | auth | 1 | E | Confirmed | ☑ | ☑ |

## EMP - Employee management (MP §6.B, OWN 8)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| EMP-01 | Profile: name, email, phone, designation, department, joining date, employment status | MP §6.B | employees | 1 | I | Confirmed | ☑ | ☐ |
| EMP-02 | Profile shows assigned projects, assigned tasks, workload, performance overview | MP §6.B | employees, analytics | 3 | I, R | Confirmed (computed, not stored) | ☑ | ☐ |
| EMP-03 | Admin creates, invites, updates, suspends, reactivates employees | MP §6.B | employees, auth | 1 | S | Confirmed | ☑ | ☐ |
| EMP-04 | Admin assigns projects and tasks | MP §6.B | projects, tasks | 3 | I | Confirmed | ☑ | ☐ |
| EMP-05 | Activity history per employee | MP §6.B | audit | 3 | I | Confirmed | ☑ | ☐ |
| EMP-06 | No CNIC or IBAN collected or stored in V1 | OWN 8 | employees | 1 | M (schema check) | Confirmed | ☑ | ☑ |
| EMP-07 | Payroll excluded from V1; architecture extensible to a payroll module | OWN 8, S-PAY | - | - | Doc | Out of V1 | - | - |

## GP - Growth Partner management (MP §6.C)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| GP-01 | Separate Growth Partner management experience (now: client portal accounts, C-33) | MP §6.C | growthpartners | 2 | R | Confirmed | ☑ | ☐ |
| GP-02 | Growth Partner profiles and invitations, each tied to one client (A-26) | MP §6.C | growthpartners, auth | 1-2 | E | Confirmed | ☑ | ☑ |
| GP-03 | Lead attribution and referral tracking | MP §6.C | leads | 2 | I | Superseded (C-33) | - | - |
| GP-04 | Conversion tracking | MP §6.C | leads, clients | 2 | I | Superseded (C-33) | - | - |
| GP-05 | Configurable, transparent commission calculation | MP §6.C | growthpartners | 6 | U | Superseded (C-33) | - | - |
| GP-06 | Commission approval and history | MP §6.C | growthpartners | 6 | I, S | Superseded (C-33) | - | - |
| GP-07 | Never payable before eligibility and approval conditions | MP §6.C | growthpartners | 6 | U, I | Superseded (C-33) | - | - |
| GP-08 | Growth Partner performance reporting | MP §6.C | analytics | 5 | I | Superseded (C-33) | - | - |

## LEAD - Lead and sales management (MP §6.D)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| LEAD-01 | Fields: name, company, email, phone, country, industry, required service, estimated budget, source, assigned employee, assigned Growth Partner, status, priority, notes, follow-up date, created date | MP §6.D | leads | 2 | I | Confirmed | ☑ | ☐ |
| LEAD-02 | Configurable lead sources, seeded with Website, Contact Form, Referral, Google, LinkedIn, Manual Entry, Campaign, Other | MP §6.D | settings | 1 | I | Confirmed | ☑ | ☐ |
| LEAD-03 | Pipeline New → Contacted → Qualified → Proposal Sent → Negotiation → Won / Lost | MP §6.D | leads | 2 | U | Confirmed | ☑ | ☐ |
| LEAD-04 | Lead creation and assignment | MP §6.D | leads | 2 | I, S | Confirmed | ☑ | ☐ |
| LEAD-05 | CSV import with validation | MP §6.D | leads | 2 | I | Confirmed (preview before commit) | ☑ | ☐ |
| LEAD-06 | Duplicate detection | MP §6.D | leads | 2 | U, I | Confirmed (rules in docs/02) | ☑ | ☐ |
| LEAD-07 | Search, filters, sorting, pagination | MP §6.D | leads | 2 | I | Confirmed | ☑ | ☐ |
| LEAD-08 | Activity timeline and status history | MP §6.D | leads, audit | 2 | I | A-11 | ☑ | ☐ |
| LEAD-09 | Follow-up reminders | MP §6.D | leads, notifications | 2 | I | Confirmed | ☑ | ☐ |
| LEAD-10 | Internal notes | MP §6.D | leads | 2 | I | Confirmed | ☑ | ☐ |
| LEAD-11 | Lead conversion into client/project | MP §6.D | leads, clients, projects | 2-3 | E | A-07 | ☑ | ☑ |
| LEAD-12 | Kanban pipeline and detailed table view (board screen with drag and drop and keyboard "Move to", A-33) | MP §6.D | frontend | 2 | C, E | Confirmed | ☑ | ☐ |
| LEAD-13 | Quotation sending/acceptance updates lead status | - | leads, quotations | 4 | I | A-16 | ☑ | ☑ |

## CLI - Client management (MP §6.E)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| CLI-01 | Fields: name, company, email, phone, country, billing address, tax information | MP §6.E | clients | 2 | I | Confirmed | ☑ | ☐ |
| CLI-02 | Shows associated projects, invoices, active retainers, payment history | MP §6.E | clients (reads others) | 3-4 | I | Confirmed | ☑ | ☐ |
| CLI-03 | Internal notes | MP §6.E | clients | 2 | I | Confirmed | ☑ | ☐ |
| CLI-04 | Created only by lead conversion or authorised manual creation | MP §6.E | clients | 2 | S | Confirmed | ☑ | ☑ |

## PRJ - Project management (MP §6.F)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| PRJ-01 | Fields: name, client, service category, description, project manager, team, start, expected delivery, actual completion, budget, status, priority, progress, internal notes | MP §6.F | projects | 3 | I | Confirmed | ☑ | ☐ |
| PRJ-02 | Statuses Planning, Active, On Hold, In Review, Completed, Cancelled | MP §6.F | projects | 3 | U | Confirmed | ☑ | ☐ |
| PRJ-03 | Project creation and team assignment | MP §6.F | projects | 3 | I, S | Confirmed | ☑ | ☐ |
| PRJ-04 | Task assignment within projects | MP §6.F | tasks | 3 | I | Confirmed | ☑ | ☐ |
| PRJ-05 | Milestones | MP §6.F | projects | 3 | I | Confirmed | ☑ | ☐ |
| PRJ-06 | Task dependencies where appropriate | MP §6.F | tasks | 3 | U | Confirmed (cycle prevention) | ☑ | ☐ |
| PRJ-07 | Progress tracking | MP §6.F | projects | 3 | I | Confirmed | ☑ | ☐ |
| PRJ-08 | Deliverable uploads and submit for review | MP §5, §6.F | projects, files | 3 | E | Confirmed | ☑ | ☐ |
| PRJ-09 | Internal comments | MP §6.F | projects | 3 | I | Confirmed | ☑ | ☐ |
| PRJ-10 | Project activity timeline | MP §6.F | projects | 3 | I | A-11 | ☑ | ☐ |
| PRJ-11 | Deadline reminders | MP §6.F | notifications | 3 | I | Confirmed | ☑ | ☐ |
| PRJ-12 | Project reporting | MP §6.F | analytics | 5 | I | Confirmed | ☐ | ☐ |
| PRJ-13 | Employees update only projects/tasks they are authorised for | MP §6.F | projects, tasks | 3 | S | P-12 (manager rights) | ☑ | ☐ |

## TSK - Task management (MP §6.G)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| TSK-01 | Fields: title, description, project, assignee, priority, status, due date, created by, completion date | MP §6.G | tasks | 3 | I | Confirmed | ☑ | ☐ |
| TSK-02 | Statuses Todo, In Progress, In Review, Done, Blocked | MP §6.G | tasks | 3 | U | Confirmed | ☑ | ☐ |
| TSK-03 | Task board and task table (board API `/tasks/board` and screen, A-33) | MP §6.G | frontend | 3 | C, E | Confirmed | ☑ | ☐ |
| TSK-04 | Assignment | MP §6.G | tasks | 3 | S | Confirmed | ☑ | ☐ |
| TSK-05 | Due-date reminders | MP §6.G | notifications | 3 | I | Confirmed | ☑ | ☐ |
| TSK-06 | Comments and attachments | MP §6.G | tasks, files | 3 | I | Confirmed | ☑ | ☐ |
| TSK-07 | Status history | MP §6.G | tasks | 3 | I | Confirmed | ☑ | ☐ |
| TSK-08 | Task filters | MP §6.G | tasks | 3 | I | Confirmed | ☑ | ☐ |

## SVC - Services and packages (MP §6.H, BB p.7, OWN 7)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| SVC-01 | Admin manages service catalogue | MP §6.H | catalog | 2 | S | Confirmed | ☑ | ☐ |
| SVC-02 | Initial categories | MP §6.H vs BB p.7 | catalog | 2 | I | P-04 | ☑ | ☐ |
| SVC-03 | Service: name, description, category, pricing model, base price, active, packages | MP §6.H | catalog | 2 | I | Confirmed (A-12 currency) | ☑ | ☐ |
| SVC-04 | Package: name, features, price, billing type, duration, description | MP §6.H | catalog | 2 | I | Confirmed | ☑ | ☐ |
| SVC-05 | Pricing models: one-time, monthly retainer, custom quotation | MP §6.H | catalog | 2 | U | Confirmed | ☑ | ☐ |
| SVC-06 | No prices hardcoded in frontend | MP §6.H | frontend | 2 | R | Confirmed | ☑ | ☐ |
| SVC-07 | Optional default tax rate per service | OWN 7 | catalog | 2 | U | Confirmed | ☑ | ☐ |
| SVC-08 | Services listed in brand order | BB p.7 | catalog | 2 | R | Confirmed (sort order) | ☑ | ☐ |

## QT - Quotations (OWN 5, S-INV)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| QT-01 | Dedicated quotation module | OWN 5 | quotations | 4 | I | Confirmed | ☑ | ☐ |
| QT-02 | One-time and monthly retainer lines on one quotation | OWN 5, S-INV | quotations | 4 | U | Confirmed | ☑ | ☑ |
| QT-03 | Quotation for a lead or an existing client | - | quotations | 4 | I | Confirmed (from conversion flow) | ☑ | ☑ |
| QT-04 | Accepted quotation converts to invoice and retainer without re-entry | OWN 5 | quotations, billing, retainers | 4 | I, E | P-22 | ☑ | ☑ |
| QT-05 | Lifecycle Draft, Sent, Accepted, Rejected, Expired, Cancelled, Converted; validity date | S-INV | quotations | 4 | U | P-19 (default validity) | ☑ | ☑ |
| QT-06 | Numbering | S-INV | settings | 4 | U | P-16 | ☑ | ☑ |
| QT-07 | Branded quotation PDF | S-INV, BB p.24 | quotations | 4 | R | P-06 (cover wording) | ☑ | ☑ |

## BIL - Billing and invoicing (MP §6.I, OWN 6-7, S-INV)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| BIL-01 | One-time project invoices | MP §6.I | billing | 4 | I | Confirmed | ☑ | ☑ |
| BIL-02 | Monthly retainer invoices and recurring billing schedules | MP §6.I | billing, retainers | 4 | I | P-09 | ☑ | ☑ |
| BIL-03 | Partial payments, multiple payment records | MP §6.I | billing | 4 | U, I | Confirmed | ☑ | ☑ |
| BIL-04 | Statuses Draft, Issued, Partially Paid, Paid, Overdue, Cancelled, updated automatically | MP §6.I | billing | 4 | U | Confirmed (A-06) | ☑ | ☑ |
| BIL-05 | Overdue invoice tracking | MP §6.I | billing | 4 | U, I | A-06 | ☑ | ☑ |
| BIL-06 | Invoice cancellation | MP §6.I | billing | 4 | I, S | Confirmed (A-04) | ☑ | ☑ |
| BIL-07 | Credit notes or adjustments | MP §6.I | billing | 4 | U | P-21 | ☑ | ☑ |
| BIL-08 | Fields: number, client, issue date, due date, line items, quantity, unit price, subtotal, discount, tax, total, amount paid, outstanding, notes, payment instructions | MP §6.I | billing | 4 | I | Confirmed (A-13 discounts) | ☑ | ☐ |
| BIL-09 | Payment workflow: open invoice, record amount/date/method/reference, optional proof, recalc balance, auto status, audit | MP §6.I | billing | 4 | E | Confirmed | ☑ | ☑ |
| BIL-10 | No payment processing in the platform; manual recording after verification | MP §6.I | billing | 4 | R | Confirmed | ☑ | ☐ |
| BIL-11 | Professional branded PDF, downloadable and printable; not browser print only | MP §6.I, BB p.24 | billing | 4 | R, I | Confirmed | ☑ | ☑ |
| BIL-12 | Invoice keeps original currency (PKR, USD, CAD, AED) | OWN 6 | billing | 4 | U | Confirmed | ☑ | ☑ |
| BIL-13 | Each payment records its PKR exchange rate; historical rates never change | OWN 6 | billing | 4 | U, M | Confirmed | ☑ | ☑ |
| BIL-14 | PKR value of unpaid invoices | OWN 6 | billing | 4 | U | P-07 | ☑ | ☐ |
| BIL-15 | Payment currency vs invoice currency | OWN 6 | billing | 4 | U | P-08 | ☑ | ☐ |
| BIL-16 | Tax configurable per invoice line, default 0%, never assumed | OWN 7 | billing | 4 | U | Confirmed | ☑ | ☑ |
| BIL-17 | Invoice numbering continues after No. 210 | S-INV | settings | 4 | U | P-16 | ☑ | ☐ |
| BIL-18 | Company bank details on invoice, from Settings | S-INV | settings, billing | 1, 4 | I | Confirmed | ☑ | ☐ |
| BIL-19 | Company stamp and CEO signature on PDFs | S-INV | billing | 4 | R | P-20 | ☑ | ☐ |

## RET - Retainers (MP §6.J)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| RET-01 | Create retainer: client, service, monthly amount, start date, renewal date, billing cycle | MP §6.J | retainers | 4 | I | Confirmed (A-15 monthly) | ☑ | ☑ |
| RET-02 | Statuses Active, Paused, Cancelled | MP §6.J | retainers | 4 | U | Confirmed (+ Ended) | ☑ | ☐ |
| RET-03 | Monthly invoice generation | MP §6.J | retainers, billing | 4 | I | P-09 | ☑ | ☑ |
| RET-04 | Payment tracking per retainer | MP §6.J | retainers | 4 | I | Confirmed | ☑ | ☐ |
| RET-05 | Renewal reminders | MP §6.J | notifications | 4 | I | Confirmed | ☑ | ☐ |
| RET-06 | Retainer history | MP §6.J | retainers | 4 | I | Confirmed | ☑ | ☐ |
| RET-07 | Never charges clients automatically | MP §6.J | retainers | 4 | R | Confirmed | ☑ | ☐ |

## FIN - Expenses and finance (MP §6.K, OWN 6)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| FIN-01 | Expense: category, date, amount, payment method, description, receipt, created by, approval status | MP §6.K | finance | 5 | I | Confirmed (currency + rate added, A-12) | ☑ | ☐ |
| FIN-02 | Expense categories | MP §6.K | finance | 5 | I | Confirmed | ☑ | ☐ |
| FIN-03 | Expense approval | MP §6.K | finance | 5 | S | P-13 | ☑ | ☐ |
| FIN-04 | Reports: monthly revenue, collected, outstanding, overdue, expenses, net operating overview, revenue by service, by client, retainer revenue, project revenue | MP §6.K | finance | 5 | U, I | Confirmed (definitions docs/02 §3) | ☑ | ☑ |
| FIN-05 | Invoiced, collected, outstanding and expenses always clearly separated | MP §6.K | finance, analytics | 5 | R | Confirmed | ☑ | ☑ |
| FIN-06 | Invoice never shown as collected unless payment recorded | MP §6.K | finance | 5 | U | Confirmed | ☑ | ☑ |
| FIN-07 | PKR base for consolidated reports | OWN 6 | finance | 5 | U | Confirmed | ☑ | ☑ |

## NOT - Notifications and email (MP §6.L, MP §14)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| NOT-01 | Spring Mail with Gmail SMTP; provider swappable | MP §6.L | notifications | 1 | I | Confirmed | ☑ | ☐ |
| NOT-02 | Emails: employee invitation, Growth Partner invitation, password reset, account activation | MP §6.L | notifications | 1 | I | Confirmed | ☑ | ☐ |
| NOT-03 | Emails: invoice issued, payment recorded, invoice overdue | MP §6.L | notifications | 4 | I | Confirmed | ☑ | ☑ |
| NOT-04 | Emails: task assignment, project status update, follow-up reminders | MP §6.L | notifications | 2-3 | I | Confirmed | ☑ | ☐ |
| NOT-05 | Reusable branded HTML templates with plain-text fallback | MP §6.L, BB p.25 | notifications | 1 | R, U | Confirmed | ☑ | ☐ |
| NOT-06 | Delivery tracking; every attempt persisted; delivery history | MP §6.L | notifications | 1 | I | Confirmed | ☑ | ☐ |
| NOT-07 | Retry with exponential backoff, max attempts, failed/dead-letter status | MP §6.L | notifications | 1 | I | Confirmed | ☑ | ☐ |
| NOT-08 | Admin visibility into failures | MP §6.L | notifications | 1 | E | Confirmed | ☑ | ☐ |
| NOT-09 | Never swallow exceptions; root cause captured without credentials, tokens or personal secrets | MP §6.L | notifications | 1 | U | Confirmed | ☑ | ☐ |
| NOT-10 | Config: APP_MAIL_ENABLED, MAIL_HOST, MAIL_PORT, MAIL_USERNAME, MAIL_PASSWORD, APP_MAIL_FROM, APP_MAIL_REPLY_TO; Gmail port 587 + auth + STARTTLS | MP §6.L | config | 1 | I | Confirmed | ☑ | ☐ |
| NOT-11 | Validate mail config at startup; no test email at startup | MP §6.L | notifications | 1 | I | Confirmed | ☑ | ☐ |
| NOT-12 | Safe test-email action for Admin | MP §6.L | notifications | 1 | E | Confirmed | ☑ | ☐ |
| NOT-13 | Email disabled: persist delivery records | MP §14 | notifications | 1 | I | Confirmed | ☑ | ☐ |
| NOT-14 | Email disabled: render email content for inspection | MP §14 (text cut off) | notifications | 1 | E | Confirmed as far as received; P-23 for secret links | ☑ | ☐ |
| NOT-15 | In-app notifications | MP §9 (`notification` entity) | notifications | 2 | I | Confirmed | ☑ | ☐ |
| NOT-16 | Text-only email signature structure | BB p.25 | notifications | 1 | R | Confirmed | ☑ | ☐ |

## DASH - Dashboards and analytics (MP §6.M)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| DASH-01 | Admin metrics: total leads, new leads, active projects, completed projects, active clients, revenue this month, collected revenue, outstanding invoices, overdue invoices, monthly retainer revenue, employee workload, active portal accounts (Growth Partner performance superseded by C-33) | MP §6.M | analytics | 5 | E (values match seeded data) | Confirmed | ☑ | ☐ |
| DASH-02 | Admin charts: monthly revenue, lead conversion funnel, project status distribution, revenue by service, lead sources, expense trends | MP §6.M | analytics | 5 | E, R | Confirmed | ☑ | ☐ |
| DASH-03 | Employee dashboard: assigned projects, assigned tasks, upcoming deadlines, overdue tasks, recent activity | MP §6.M | analytics | 3 | E | Confirmed | ☑ | ☐ |
| DASH-04 | Growth Partner dashboard: submitted leads, statuses, converted leads, approved and pending commissions | MP §6.M | analytics | 2, 6 | E, S | Superseded (C-33) | - | - |
| DASH-05 | All metrics from real backend queries | MP §6.M | analytics | all | I | Confirmed | ☑ | ☐ |

## SRCH - Search, filtering, reporting (MP §7)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| SRCH-01 | Global search (role-scoped) | MP §7 | search | 5 | S | Confirmed | ☑ | ☐ |
| SRCH-02 | Module-level search, filters, sorting, pagination | MP §7 | all | 2+ | I | Confirmed | ☑ | ☐ |
| SRCH-03 | CSV exports | MP §7 | all | 2+ | I | Confirmed | ☑ | ☐ |
| SRCH-04 | Date-range filters | MP §7 | all | 2+ | I | Confirmed | ☑ | ☐ |
| SRCH-05 | Reporting screens | MP §7 | finance, analytics | 5 | E | Confirmed | ☑ | ☐ |
| SRCH-06 | Backend pagination; never load all records into the browser | MP §7 | all | all | I (max page size test) | Confirmed | ☑ | ☐ |

## FILE - Files and documents (MP §8)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| FILE-01 | Project files, deliverables, payment proofs, expense receipts, client documents (with portal sharing), employee attachments | MP §8 | files | 1-5 | I | Confirmed | ☑ | ☐ |
| FILE-02 | File type validation (by content) | MP §8, §12 | files | 1 | S | Confirmed | ☑ | ☐ |
| FILE-03 | File size limits | MP §8 | files | 1 | I | P-15 | ☑ | ☐ |
| FILE-04 | Secure storage, randomised stored filenames | MP §8 | files | 1 | S | Confirmed | ☑ | ☐ |
| FILE-05 | Authorised downloads; internal paths never exposed | MP §8 | files | 1 | S | Confirmed | ☑ | ☐ |
| FILE-06 | Metadata and upload ownership | MP §8 | files | 1 | I | Confirmed | ☑ | ☐ |
| FILE-07 | Safe deletion strategy | MP §8 | files | 1 | I | Confirmed (docs/01 §6.5) | ☑ | ☐ |
| FILE-08 | Local storage in dev, abstraction ready for S3-compatible storage | MP §8 | files | 1 | U | Confirmed | ☑ | ☐ |

## DB - Database (MP §9)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| DB-01 | Normalised PostgreSQL model covering listed entities, adjusted to the domain | MP §9 | all | 1+ | M | Confirmed (docs/02) | ☑ | ☑ |
| DB-02 | UUIDs, foreign keys, unique constraints, indexes, created/updated timestamps | MP §9 | all | 1+ | M | Confirmed | ☑ | ☑ |
| DB-03 | Optimistic locking where needed | MP §9 | all | 1+ | I | Confirmed | ☑ | ☐ |
| DB-04 | Proper decimal precision for money | MP §9 | all | 1+ | M | A-03 | ☑ | ☑ |
| DB-05 | Flyway as source of truth; no Hibernate auto-DDL | MP §9 | all | 1 | M | Confirmed | ☑ | ☑ |
| DB-06 | Soft deletion only where justified | MP §9 | all | 1+ | Doc | Confirmed (docs/02 §1) | ☑ | ☑ |

## BE - Backend architecture (MP §10)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| BE-01 | Packages by business module under `com.mkh.agencyos` | MP §10 | all | 1 | S (Modulith) | Confirmed (A-08, A-09) | ☐ | ☐ |
| BE-02 | Controller, service, repository, entity, DTO, mapper, validation layers | MP §10 | all | 1 | Doc | Confirmed | ☐ | - |
| BE-03 | Never expose JPA entities from controllers; request and response DTOs | MP §10 | all | 1 | S (ArchUnit rule) | Confirmed | ☐ | ☐ |
| BE-04 | Global exception handling, consistent API conventions, validation errors | MP §10 | common | 1 | I | Confirmed | ☐ | ☐ |
| BE-05 | Transactions, pagination, audit events, structured logging | MP §10 | all | 1 | I | Confirmed | ☐ | ☐ |
| BE-06 | OpenAPI documentation | MP §10 | config | 1 | I | Confirmed | ☐ | ☐ |

## FE - Frontend architecture (MP §11)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| FE-01 | Feature-based structure as suggested | MP §11 | frontend | 1 | Doc | Confirmed | ☑ | - |
| FE-02 | Centralised API client with JWT refresh handling | MP §11 | frontend | 1 | C | Confirmed | ☑ | ☑ |
| FE-03 | Protected routes and role-based navigation | MP §11 | frontend | 1 | C, E | Confirmed | ☑ | ☑ |
| FE-04 | Form validation | MP §11 | frontend | 1 | C | Confirmed | ☑ | ☑ |
| FE-05 | Error boundaries, loading states, empty states, consistent notifications | MP §11 | frontend | 1 | C | Confirmed | ☑ | ☑ |
| FE-06 | Server-state caching and invalidation; no duplicated API calls or business logic | MP §11 | frontend | 1 | R | Confirmed | ☑ | ☐ |

## SEC - Security (MP §12)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| SEC-01 | Secure cookie strategy; CSRF protection matched to token transport | MP §12 | auth | 1 | S | Confirmed | ☑ | ☑ |
| SEC-02 | CORS allowlist | MP §12 | config | 1 | S | Confirmed | ☑ | ☑ |
| SEC-03 | Password reset expiry, invitation expiry | MP §12 | auth | 1 | S | Confirmed | ☑ | ☐ |
| SEC-04 | File upload restrictions | MP §12 | files | 1 | S | Confirmed | ☑ | ☑ |
| SEC-05 | SQL injection prevention | MP §12 | all | all | S | Confirmed | ☑ | ☑ |
| SEC-06 | XSS prevention | MP §12 | all | all | S | Confirmed | ☑ | ☐ |
| SEC-07 | Secure headers | MP §12 | config | 1 | S | Confirmed | ☑ | ☑ |
| SEC-08 | Audit logging (security and financial events) and a read-only audit log viewer with filters and CSV export (C-35) | MP §12 | audit | 1+ | I | Confirmed | ☑ | ☑ |
| SEC-09 | Environment-based secrets; none committed to Git | MP §12 | config | 1 | S | Confirmed | ☑ | ☐ |
| SEC-10 | Never log passwords, JWTs, OTPs, refresh tokens or invitation tokens | MP §12 | common | 1 | S | Confirmed | ☑ | ☐ |
| SEC-11 | Review every endpoint for authorisation vulnerabilities | MP §12 | all | 6 | S | Confirmed | ☐ | ☐ |

(Hashing, JWT validation, rotation, rate limiting, brute force and backend RBAC are tracked as AUTH-02, AUTH-03, AUTH-04, AUTH-14 and ROLE-08.)

## TST - Testing (MP §13)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| TST-01 | Backend unit, service, repository, controller/API tests | MP §13 | all | all | - | Confirmed | ☑ | ☐ |
| TST-02 | Authentication and authorisation tests | MP §13 | auth | 1 | - | Confirmed | ☑ | ☑ |
| TST-03 | Financial calculation and invoice lifecycle tests | MP §13 | billing, finance | 4-5 | - | Confirmed | ☑ | ☑ |
| TST-04 | Email delivery tests | MP §13 | notifications | 1 | - | Confirmed | ☑ | ☑ |
| TST-05 | Migration tests | MP §13 | all | 1 | - | Confirmed | ☑ | ☑ |
| TST-06 | Frontend component, form validation, route protection, critical workflow, API integration tests | MP §13 | frontend | all | - | Confirmed | ☑ | ☑ |
| TST-07 | End to end: admin login → invite employee → employee activates → admin creates lead → lead converted to client → project created → employee gets tasks → project completed → invoice generated → payment recorded → invoice status updates → financial dashboard reflects actual values | MP §13 | all | built up 1-5, complete in 6 | E | Confirmed | ☑ | ☐ |
| TST-08 | Permission boundaries between Admin, Employee and Growth Partner | MP §13 | all | all | S | Confirmed | ☑ | ☑ |

## ENV - Development environment (MP §14, partly received)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| ENV-01 | Docker Compose for PostgreSQL (and Redis if needed) | MP §14 | infra | 1 | R | Confirmed | ☐ | ☐ |
| ENV-02 | Local development works without external email credentials | MP §14 | notifications | 1 | E | Confirmed | ☐ | ☐ |
| ENV-03 | Workspace can download Maven dependencies | - | infra | 1 | - | P-03 (blocked) | ☐ | - |
| ENV-04 | Remainder of MP §14 and any later sections | MP §14+ | - | - | - | Not received (P-02) | ☐ | - |

## BRD - Brand facts and governance (BB)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| BRD-01 | Legal name, cover name, founder spelling, website, base "Karachi, working worldwide", founded 2019 / incorporated 2024 | BB p.5 | settings (seed) | 1 | R | Confirmed (C-11) | ☐ | ☐ |
| BRD-02 | Letterhead for documents: chevron bars, black logo top-left, Anton title, red section banners, 5% watermark, dotted footer "Confidential and proprietary", company line, page number | BB p.24 | billing, quotations | 4 | R | Confirmed | ☑ | ☑ |
| BRD-03 | Client documents labelled Version 1.0 | BB p.24 | billing, quotations | 4 | R | Confirmed (applies to quotations; invoices carry numbers, not versions) | ☐ | ☐ |
| BRD-04 | "Prepared for our Growth Partner" on client document covers | BB p.8, p.24 | quotations | 4 | R | P-06 | ☐ | ☐ |
| BRD-05 | Positioning statement used verbatim where the agency is introduced | BB p.7 | templates | 4 | R | Confirmed (quotation cover page, if the agency is introduced there) | ☐ | ☐ |
| BRD-06 | Signature line "More leads. More sales. More growth." never rewritten | BB p.3 | templates | 1 | R | Confirmed (email footer, login screen) | ☑ | ☐ |
| BRD-07 | Brand asset files named TYPE-NAME-VERSION | BB p.27 | files | 1 | R | Confirmed (for assets stored in the repo) | ☑ | ☐ |
| BRD-08 | Human approval of AI-generated public assets; six-monthly brand review; approvals by Founder and Head of Design | BB p.27 | - | - | - | Not software | - | - |
| BRD-09 | Social, video, business card and photography rules | BB p.21-23, p.25 | - | - | - | Not software (no social/video features in scope) | - | - |

## SMP - Supplied samples

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| SMP-01 | Invoice sample content: issued-to, issue date, validity, services list, one-time total, monthly amount, bank account details, stamp and signature, thank-you line | S-INV | quotations, billing | 4 | R | Covered by QT-*, BIL-17 to BIL-19 | ☐ | ☐ |
| SMP-02 | Payslip sample | S-PAY | - | - | - | Out of V1 (C-08); letterhead pattern reused later | - | - |

## ACC - Access model (OWN 7 Nov, docs/05)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| ACC-01 | Roles FOUNDER, EMPLOYEE (STANDARD/EXECUTIVE), GROWTH_PARTNER; no CO_FOUNDER | C-24 | users | 1 | M, S | Confirmed (schema + DB tests done; API pending backend) | ☑ | ☐ |
| ACC-02 | Exactly one Founder | C-24 | users | 1 | M | Confirmed | ☑ | ☑ |
| ACC-03 | Explicit permission groups F/E/S/G; Executive = E+S; Founder-only list | C-25 | users | 1 | M, S | Confirmed (catalogue seeded, DB-tested) | ☑ | ☐ |
| ACC-04 | Founder-only permissions can never be granted to anyone else | C-25 | users | 1 | M, S | Confirmed (DB trigger tested) | ☑ | ☐ |
| ACC-05 | Executive identified by configured account identity (`EXECUTIVE_ACCOUNT_EMAIL`), not code special-casing | C-26 | auth, bootstrap | 1 | S | Confirmed | ☐ | ☐ |
| ACC-06 | Founder bootstrap from env; password never in Git; env ignored after bootstrap | C-27 | bootstrap | 1 | S | Confirmed | ☐ | ☐ |
| ACC-07 | Single-use expiring setup links; compulsory email verification | C-28 | auth | 1 | S, E | Confirmed (DB constraint: ACTIVE requires verified email; UI built and tested) | ☑ | ☐ |
| ACC-08 | Founder assigns designation, department, permissions | C-29 | employees | 1 | S | Confirmed | ☐ | ☐ |
| ACC-09 | Backend enforcement of Executive limits; matrix test of every endpoint × profile | C-30 | all | 1+ | S | Confirmed | ☐ | ☐ |
| ACC-10 | Growth Partner visibility beyond own leads/commissions | X-11 | - | - | - | Superseded (C-33) | - | - |

## PDF - Reference-matched documents (C-31, docs/06)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| PDF-01 | Invoice PDF identical to the reference except data | C-31 | documents | 4 | R, pixel diff ≤ 1% | Confirmed: Java renderer 0.145% | ☑ | ☑ |
| PDF-02 | Quotation and credit note on the same stationery | C-31, QT-07 | documents | 4 | U | Confirmed | ☑ | ☑ |
| PDF-03 | More than 5 items continue on further pages | docs/06 | documents | 4 | U | Confirmed | ☑ | ☑ |
| PDF-04 | Payslip PDF identical to the reference | C-31, X-13 | documents | - | pixel diff ≤ 1% | Confirmed: Java renderer 0.172%; not wired to any screen (payroll out of V1) | ☑ | ☑ |
| PDF-05 | Typo and wording corrections listed | X-14 | documents | 4 | R | Default; owner may revert | ☑ | ☑ |
| PDF-06 | Fonts are the reference typefaces under OFL, licence files shipped | C-31 | documents | 4 | Doc | Confirmed | ☑ | - |

## PORTAL - Growth Partner client portal (C-33, owner correction 7 Nov 2026)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| PORTAL-01 | Growth Partner = client portal account; all referral concepts (leads, conversions, commissions) removed from the portal and the schema (V12) | C-33 | growthpartners, leads, db | 6 | M | Confirmed | ☑ | ☑ |
| PORTAL-02 | Own projects and project progress | C-33 | projects (portal) | 6 | I, S | Confirmed | ☑ | ☑ |
| PORTAL-03 | Relevant milestones and tasks (tasks marked "show to client") | C-33, A-27 | projects, tasks | 6 | I, S | A-27 | ☑ | ☑ |
| PORTAL-04 | Deliverables (approved only) and project documents (shared only) with downloads | C-33, A-28 | projects, files | 6 | I, S | A-28 | ☑ | ☑ |
| PORTAL-05 | Invoices (not drafts) with PDF and payment history (non-voided) | C-33, A-30 | billing (portal) | 6 | I, S | A-30 | ☑ | ☑ |
| PORTAL-06 | Payment proofs and receipts (receipt = payment record + proof + invoice PDF) | C-33, A-32 | billing (portal) | 6 | I, S | A-32 | ☑ | ☑ |
| PORTAL-07 | Relevant communications: client messages per project, both directions, team notified | C-33, A-31 | projects | 6 | I | A-31 | ☑ | ☑ |
| PORTAL-08 | Account information (own sign-in and company details) | C-33 | growthpartners | 6 | I | Confirmed | ☑ | ☑ |
| PORTAL-09 | Never access another Growth Partner's (client's) data: every query scoped by the caller's stored client id; cross-client reads answer 404 | C-33 | all portal | 6 | S | Confirmed | ☑ | ☑ |
| PORTAL-10 | Client documents shared from the client record appear in the portal | C-33, C-35 | clients, files | 6 | I, S | A-28 | ☑ | ☑ |
| PORTAL-11 | Portal navigation shows only portal screens; staff screens refused | C-33 | frontend | 6 | E | Confirmed | ☑ | ☑ (live browser) |

## EXEC - Executive access for Ali (C-34)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| EXEC-01 | Ali stays an Employee with Executive access, about 80–85% of the Founder's operational permissions | C-34 | security, db | 6 | M | Confirmed (30 of 36 = 83%) | ☑ | ☑ |
| EXEC-02 | Executive manages financial operations: invoices, payments, credit notes, retainers, quotation conversion, expenses | C-34 | billing, retainers, finance | 6 | M, S | Confirmed | ☑ | ☑ (grants) |
| EXEC-03 | Executive manages projects, employees and Growth Partners | C-34 | projects, employees, growthpartners | 6 | M, S | Confirmed | ☑ | ☑ (grants) |
| EXEC-04 | Only Founder ownership and critical security controls stay restricted (ownership, security config, access grants, all sessions, bank accounts, expense approval) | C-34, A-29 | security, db | 6 | M, S | A-29 for expense approval | ☑ | ☑ |

## REQ - Features the owner listed as required (C-35)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| REQ-01 | Lead Kanban board | C-35 | leads, frontend | 6 | C, E | Confirmed | ☑ | ☑ (component + live browser) |
| REQ-02 | Task Kanban board | C-35 | tasks, frontend | 6 | C, E | Confirmed | ☑ | ☑ (component + live browser) |
| REQ-03 | Audit log viewer | C-35 | audit, frontend | 6 | I, E | Confirmed | ☑ | ☑ (live API + browser) |
| REQ-04 | Client document management (upload, share with portal, unshare, delete, download) | C-35 | clients, files | 6 | I, E | Confirmed | ☑ | ☑ (portal side) |
| REQ-05 | Employee attachments (upload, download, delete; no CNIC/IBAN warning) | C-35 | employees, files | 6 | I, E | Confirmed | ☑ | ☑ (live API + browser) |

## ENTRY - MKH Portal landing page as the official entry point (owner request, 8 Nov 2026)

| ID | Requirement | Source | Module | Phase | Verify | Status | Built | Tested |
|---|---|---|---|---|---|---|---|---|
| ENTRY-01 | Owner's Next.js landing page integrated, design preserved (not redesigned) | Owner 8 Nov | frontend/landing | 6 | E | Confirmed | ☑ | ☑ (pixel diff 0.011 % desktop, 0.026 % mobile vs original) |
| ENTRY-02 | Founder / Employee / Growth Partner doors lead to the matching login | Owner 8 Nov | frontend/landing | 6 | C, E | A-35 | ☑ | ☑ (unit + live browser) |
| ENTRY-03 | Login uses the existing authentication API and session handling (no second auth system) | Owner 8 Nov, C-36 | frontend/landing, auth | 6 | C, E | Confirmed | ☑ | ☑ (live: OTP from real email) |
| ENTRY-04 | Role-based redirect after sign-in; requested page restored; signed-in users skip the login | Owner 8 Nov | frontend | 6 | C, E | Confirmed | ☑ | ☑ (unit + live browser) |
| ENTRY-05 | Invalid credentials, logout, protected routes behave correctly from the new entry point | Owner 8 Nov | frontend | 6 | C, E | Confirmed | ☑ | ☑ (unit + live browser) |
| ENTRY-06 | Old login page removed only after the new one passed its tests | Owner 8 Nov | frontend | 6 | - | Confirmed | ☑ | ☑ |


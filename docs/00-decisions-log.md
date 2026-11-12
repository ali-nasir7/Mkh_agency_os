# 00 - Decisions Log

Version 0.13 (draft), 8 November 2026. The owner switched the project to autonomous execution on 7 Nov 2026: pending decisions now carry a documented safe default (section 5) and work proceeds on that default. Any default can be overruled later.

Four lists, kept strictly apart:

1. **Confirmed business rules**: stated by the owner or written unambiguously in a source document. Built as stated.
2. **Assumptions**: gaps I filled with a proposed rule. They go into the build only once the owner has seen them. Each one can be overruled.
3. **Pending decisions**: questions I cannot answer without the owner. Nothing that depends on them gets built until they are answered.
4. **Document conflicts**: places where two sources disagree. Each one links to a decision.

Source codes used across all docs:
`MP §n` master prompt section · `BB p.n` brand book page · `OWN` owner decisions of 7 Nov 2026 · `S-INV` invoice sample · `S-PAY` payslip sample.

---

## 1. Confirmed business rules

| ID | Rule | Source |
|---|---|---|
| C-01 | **Client** = a person or business buying MKH services. **Growth Partner** = an external referral partner who brings clients and earns commission. Two separate entities with separate permissions and dashboards. Never mixed. | OWN 2 |
| C-02 | Brand book terminology applies on client-facing documents where appropriate, without merging the two entities (see P-06 for exactly where). | OWN 2, BB p.8, p.24 |
| C-03 | Java language level 23. Spring Boot must be a stable release compatible with Java 23. Versions verified against Modulith, Security, Hibernate and Flyway, and documented. | OWN 3 |
| C-04 | Light mode only in V1. Brand book design tokens, typography, spacing and component rules followed exactly. | OWN 4 |
| C-05 | Dedicated Quotations module. Supports one-time items and monthly retainer items. An accepted quotation converts into the right invoice and retainer records without the user re-entering anything. | OWN 5 |
| C-06 | Currencies in V1: PKR, USD, CAD, AED. PKR is the base for consolidated reports. Every invoice keeps its original currency. Every payment records the exchange rate used for PKR conversion. Historical rates are never recalculated. | OWN 6 |
| C-07 | Tax is configurable at company, service and invoice level. Default 0%. The system never assumes a tax rate. | OWN 7 |
| C-08 | No payroll in V1 (still confirmed; see X-13 for the payslip template). The architecture leaves room for a separate payroll module later. No CNIC or IBAN of employees is collected or stored in V1. | OWN 8 |
| C-09 | Build in this workspace. Git-ready structure with `.gitignore` and documentation. The owner pushes to a private GitHub repo later. | OWN 9 |
| C-10 | No coding until the full master prompt and all documents are reviewed. No requirement silently dropped. Conflicts go to the owner. Every phase ends with working, tested functionality. | OWN (additional) |
| C-11 | Legal name: MKH Digital Solution (SMC-Private) Limited. On covers and credits: MKH Digital Solution Private Limited. Founder spelled "Mohammad Kashan Hamid". Website mkhdigitalsolution.com. | BB p.5 |
| C-12 | MKH never processes payments inside the platform. Payments are recorded manually after management verifies them. Clients are never charged automatically. | MP §6.I, §6.J |
| C-13 | An invoice is never shown as collected revenue unless a payment is recorded against it. | MP §6.K |
| C-14 | A commission is never payable before its eligibility and approval conditions are met. | MP §6.C |
| C-15 | Authorization is enforced on the backend at service/API level, not only by hiding buttons. | MP §5, §12 |
| C-16 | Flyway is the only source of schema truth. No Hibernate auto-DDL. | MP §9 |
| C-17 | No secrets in source code. No passwords, JWTs, OTPs, refresh tokens or invitation tokens in logs. Invitation tokens never stored in plaintext. | MP §2, §6.A, §12 |
| C-18 | Every dashboard metric comes from a real backend query. No fake charts, mock APIs or placeholder responses. | MP §2, §6.M |
| C-19 | Every chart on screen carries a text summary. Body text never below 13 px. Motion 150 to 250 ms ease-out, no bouncing or spinning. | BB p.26 |
| C-20 | One primary (MKH Red) button per screen, 6 px radius. Anton for page titles and big numbers only, always capitals. Inter for all interface text. No third typeface. | BB p.16, p.26 |
| C-21 | Client-facing copy has no long dashes. Client-facing documents are labelled Version 1.0. Banned words (BB p.18) never appear in templates. | BB p.18, p.24 |
| C-22 | Services always appear in the brand book order when listed: Website Development, Custom Software, Meta Marketing, Graphic Designing, Video Editing (but see P-04 on what the catalogue holds). | BB p.7 |
| C-23 | The logo is never redrawn, retyped or traced. Only master files are used. | BB p.10, p.27 |
| C-24 | Roles: `FOUNDER` (complete access), `EMPLOYEE` with access level `EXECUTIVE` or `STANDARD`, `GROWTH_PARTNER`. No `CO_FOUNDER` role and no "Co-founder" label. Replaces the former `ADMIN` role. | OWN 7 Nov (2) |
| C-25 | Ali is an `EMPLOYEE` with `EXECUTIVE` access. Designation stays Employee. His access is defined by explicit permission groups (docs/05 §2-3), not a percentage. Founder-only: ownership and transfer, Founder credentials/bootstrap, security configuration, irreversible ownership operations. | OWN 7 Nov (2) |
| C-26 | Executive access is identified through a securely configured unique account identity, never by special-casing a person in code. | OWN 7 Nov (2) |
| C-27 | Founder email fixed at deployment; Founder password initialised from an environment variable; no plaintext passwords in source or Git. | OWN 7 Nov (3) |
| C-28 | Employees and Growth Partners get first access through a secure, expiring, single-use setup link by email. Email verification is compulsory for every account. | OWN 7 Nov (3) |
| C-29 | The Founder creates accounts and assigns employee designation, department and permissions. | OWN 7 Nov (3) |
| C-30 | Executive permissions are enforced on the backend, not by hiding navigation. | OWN 7 Nov (4) |
| C-31 | Invoice and payslip PDFs reproduce the supplied reference PDFs exactly (layout, colours, typography, spacing, borders, logos). Only dynamic data changes. No redesign. | OWN 7 Nov |
| C-32 | Autonomous execution: phases run back to back without approval stops; failures are fixed before moving on; blockers are reported with exact causes while independent work continues. | OWN 7 Nov |
| C-33 | **Growth Partners are clients, not referral partners.** All referral concepts (lead submission, attribution, conversions, commissions) are removed. A Growth Partner account belongs to one client and sees only that client's own projects and progress, relevant milestones and tasks, deliverables and project documents, invoices and payment history, payment proofs and receipts, relevant communications, and its account information. It never sees another Growth Partner's or client's data. | OWN 7 Nov (correction 1) |
| C-34 | Ali stays EMPLOYEE with EXECUTIVE access holding roughly 80–85% of the Founder's operational permissions, **including financial operations, invoices, payments, projects, employees and Growth Partners**. Only explicitly reserved Founder-only ownership and critical security controls stay restricted. Supersedes the earlier default that Ali cannot make financial writes. | OWN 7 Nov (correction 2) |
| C-35 | Lead Kanban board, task Kanban board, audit log viewer, client document management and employee attachments are required in V1. | OWN 7 Nov (correction 3) |
| C-36 | The backend must not be described as verified until it has been compiled and run against the real Spring dependencies. Build-time assumptions stay assumptions until confirmed. Missing master-prompt sections and the official white logo are pending inputs: no invented requirements, no claim of exact brand reproduction without the originals. | OWN 7 Nov (corrections 4–6) |

## 2. Assumptions (proposed, overrule any of them)

| ID | Assumption | Why |
|---|---|---|
| A-01 | One login page for all three roles, routing by role after sign-in. The prompt's "Admin login / Employee login / Growth Partner login" are three role experiences, not three URLs. | One auth flow is simpler to secure and test. |
| A-02 | All timestamps stored in UTC. Business dates (issue date, due date, follow-ups, "this month") are calculated in Asia/Karachi. | MKH is Karachi-based; reports must match its calendar. |
| A-03 | Amounts stored as `NUMERIC(19,2)`. Exchange rates as `NUMERIC(19,8)` expressed as "PKR per 1 unit of currency". Rounding HALF_UP to 2 decimals per line, then summed. | Standard financial precision. |
| A-04 | An issued invoice is immutable. Corrections happen by cancelling and reissuing, or by a credit note (see P-27). Drafts are freely editable. | Financial integrity and audit. |
| A-05 | A payment is recorded in the invoice's own currency (see P-08). A recorded payment is voided with a reason, never deleted. | Keeps balance arithmetic exact. |
| A-06 | Overdue = Issued or Partially Paid, due date before today (PKT), balance above zero. Evaluated by a daily job shortly after midnight PKT and immediately after any payment change. | Matches MP §6.I statuses. |
| A-07 | A lead can be moved to Won manually. Converting it to a client is a separate, explicit action (or happens automatically when its quotation is accepted). | The pipeline and conversion are listed separately in MP §6.D. |
| A-08 | Backend package for the service catalogue is named `catalog`, not `services`, because `services` collides with the service layer name in every module. The UI still says "Services". | Naming clarity only. |
| A-09 | A `settings` module is added (not in the MP §10 list). It holds the company profile, bank details for invoices, default tax rate, numbering, payment terms, currencies and lead sources. | MP requires these to be configurable and never hardcoded. |
| A-10 | Permissions: each role has a fixed default permission set defined in code. Admin can grant extra permissions to individual employees (for example "manage leads"). Data scope (own records vs all) is enforced in services. | Covers "role and permission management" and "access authorized modules only" without a full policy engine. |
| A-11 | Notes and comments live in entity tables (`lead_note`, `client_note`, `project_comment`, `task_comment`). System events (status changes, assignments) go to one `activity_event` table. Timelines merge both. Security audit is a separate append-only `audit_log`. | Avoids nine near-identical timeline tables while keeping the prompt's entities. |
| A-12 | Catalogue prices carry their own currency. A quotation may use any supported currency and override any price. | Clients pay in PKR, USD, CAD or AED. |
| A-13 | Discount supported per line and per document (amount or percent). | MP lists discount as an invoice field; the samples show none. |
| A-14 | PostgreSQL 16 in all environments for V1. | It is the version runnable in this workspace today, keeping dev, test and prod on the same major. |
| A-15 | Retainers bill monthly only in V1 (the prompt's "billing cycle" field exists for later quarterly/annual cycles). | MP §6.J lists monthly agreements. |
| A-16 | Sending a quotation for a lead that is New, Contacted or Qualified moves the lead to Proposal Sent. Accepting it moves the lead to Won. Rejection leaves the lead status for a person to decide. | Keeps the pipeline honest without manual double-entry. |

## 3. Pending decisions (owner input needed)

Ordered by when they block work.

| ID | Question | My proposal | Blocks |
|---|---|---|---|
| P-01 | **Java 23 is past end of life.** Oracle's JDK 23 stopped receiving security patches on 18 March 2025. It is also not installable in this workspace (only JDK 25 is). Spring Boot 4.1 itself supports Java 17 to 25, so 23 is compatible. | Write the code at **Java 23 language level** (`maven.compiler.release=23`), and build and run it on the **JDK 25 LTS runtime**, which is patched until 2030. The code stays Java 23. Alternative: run on a JDK 23 runtime, which accepts unpatched security issues. | Phase 1 start |
| P-02 | **Remaining master prompt** (from §14 "Render email content for inspect…" onward). | Send it. Sections it may change are marked "provisional" in the docs. | Approval of this plan |
| P-03 | **Network access for this workspace.** Maven Central and Docker Hub are blocked, so the backend cannot be compiled or tested here. | Allow the hosts listed in docs/03 §Setup. | Phase 1 start |
| P-04 | **Service catalogue seed.** MP §1 and §6.H list 7 to 8 categories (incl. Digital Marketing, Branding, Workflow Automation, AI Solutions). BB p.3 and p.7 fix five services (Website Development, Custom Software, Meta Marketing, Graphic Designing, Video Editing). | Seed the brand book's five as categories in brand order. Admin can add more. Or seed all eight. | Phase 2 |
| P-05 | **Client portal.** BB p.5 and p.26 describe a portal where clients see work, approvals and reports. MP §5 has no Client role. | V1 has no client login (as per MP). Record the portal as a candidate for V2. | Phase 0 scope |
| P-06 | **Where "Growth Partner" wording appears on client documents.** BB p.24 puts "Prepared for our Growth Partner" on client document covers. In this system "Growth Partner" is also the referral partner entity. | Use the phrase on quotation PDF covers only. Invoices say "Billed to". Client emails greet by name. In-app screens say "Client". | Phase 4 |
| P-07 | **PKR value of unpaid invoices.** Payments carry a rate (C-06). Reports also need "invoiced revenue" and "outstanding receivables" in PKR before anything is paid. | Record an issue-date exchange rate on each non-PKR invoice when it is issued. Invoiced revenue uses that rate. Collected revenue uses payment rates. The difference is shown as exchange gain/loss. | Phase 4, 5 |
| P-08 | Can a USD invoice be paid in PKR (or any other currency)? | No in V1: payment currency equals invoice currency, with the PKR rate recorded. | Phase 4 |
| P-09 | **Retainer monthly invoices:** issued automatically, or created as drafts for Admin review? | Create drafts N days before the billing date (default 5), notify Admin, Admin issues. | Phase 4 |
| P-10 | **Commission policy.** Which models (percent of collected amount, flat per conversion, percent of retainer for N months)? Is it based on collected or invoiced amounts? Is there a default rate? | Configurable rules; commission becomes Eligible only when a payment is recorded on an attributed invoice; Admin approves; Admin marks paid. I need your actual policy to seed it. | Phase 6 |
| P-11 | **Growth Partner attribution on duplicates.** A partner submits a lead that already exists. | First valid submission wins. The duplicate is flagged for Admin, who may reassign attribution with a logged reason. | Phase 2 |
| P-12 | **Project manager rights.** Is a project manager an Employee with extra rights inside their project? | Yes: a project-level role MANAGER can create and assign tasks, manage milestones and approve deliverables in that project only. | Phase 3 |
| P-13 | **Expenses by employees.** Can employees submit expenses for approval, or does only Admin record them? | Admin records in V1. Employee submission is a permission Admin can grant. | Phase 5 |
| P-14 | **OTP use.** MP says "OTP-based verification where appropriate". | Email OTP as a second step on every Admin login and on new-device login for others. | Phase 1 (auth) |
| P-15 | **File size limits.** Video deliverables can be very large. | 25 MB default, 500 MB for project deliverables, 10 MB for payment proofs and receipts. Allowed types listed in docs/01. | Phase 1 |
| P-16 | **Document numbering.** The last invoice is No. 210. Format and starting numbers? | Invoices continue at `INV-0211` with no yearly reset. Quotations `QT-0001`. Credit notes `CN-0001`. | Phase 4 |
| P-17 | **Logo master files.** I only have the logo inside PDFs, and the brand book forbids tracing it. | Please send master SVG (and PNG) in the White, Black and Red colourways, plus the standalone target. | Phase 1 (design system) |
| P-18 | **Redis.** MP says "where justified". | Not in V1. Rate limits run in-process; lockouts are stored in PostgreSQL. Add Redis when there is more than one app instance. | Phase 1 |
| P-19 | **Default payment terms and quotation validity.** The sample has a 7-day validity. | Quotation validity default 7 days, invoice due 7 days after issue. Both configurable in Settings. | Phase 4 |
| P-20 | **Stamp and signature images on PDFs.** The samples carry a company stamp and the CEO's signature. | Include them only if you supply the images. They are stored as restricted files, readable only by the PDF renderer and Admin. | Phase 4 |
| P-21 | **Credit notes.** MP says "if required". | Include credit notes in Phase 3 (to correct issued invoices without deleting them). | Phase 4 |
| P-22 | **Meaning of "without duplicating information" for quotation conversion.** Invoices must keep their own copy of line amounts, so later edits to a quotation or price list can never change an issued invoice. | The user never re-enters anything. The invoice copies the accepted lines once, as a frozen record, and keeps a link back to each quotation line. | Phase 4 |
| P-23 | **Emails that carry secret links when email is disabled** (invitations, password resets in development). Storing the rendered email would store the token in plaintext. | Production stores emails with the link redacted. In local development only, a flag `APP_MAIL_CAPTURE_SECRETS=true` keeps the full link so you can click it. Startup fails if that flag is on in production. | Phase 1 |
| P-24 | **Deployment target** (VPS, cloud provider, domain). | Waiting on the rest of the master prompt. | Phase 6 |
| P-25 | **Status colours.** The brand palette has no green or amber, and BB p.15 bans new colours. Status badges (Paid, Overdue, Blocked, Active) normally rely on them. | Palette only: Ink = complete/positive, Red = overdue/blocked/attention, Wash + Steel = neutral/draft, always with a text label and icon. Green/amber only if you approve a brand exception. | Phase 1 (design system) |

## 4. Document conflicts

| ID | Conflict | Resolution |
|---|---|---|
| X-01 | MP: "Growth Partner" is a referral partner, "not Client". BB p.8, p.26: clients are called Growth Partners in the portal. | Resolved by owner (C-01, C-02). Placement detail is P-06. |
| X-02 | MP: company "MKH Digital Solutions Pvt. Ltd." BB: "MKH Digital Solution (SMC-Private) Limited". | BB wins on a fact (C-11). Owner did not object. |
| X-03 | MP: Java 23 + Spring Boot 3.4.x. Both are past end of support. | Owner chose Java 23 + a compatible stable Boot. Boot 4.1 chosen. Runtime question is P-01. |
| X-04 | MP: "neutral palette, Linear/Vercel quality". BB: exact tokens. | Resolved by owner: brand book tokens (C-04). |
| X-05 | MP: "consistent light/dark strategy". BB: red on Ink is display-only. | Resolved by owner: light only in V1 (C-04). |
| X-06 | MP service categories (7-8) vs BB five services. | Open: P-04. |
| X-07 | BB describes a client portal; MP has no Client role. | Open: P-05. |
| X-08 | S-INV mixes a quotation ("valid until", no line prices) with a one-time total and a monthly amount. | Resolved by owner: separate Quotations module (C-05). |
| X-09 | S-PAY spells the founder "Muhammad"; BB requires "Mohammad". S-INV and S-PAY use a serif typeface; BB allows Anton and Inter only. S-INV has typos ("BUSINESSS", "Thankyou"). | BB wins. Names come from Settings; PDF templates use Anton and Inter only. |
| X-10 | MP lists `lead_note` and `lead_activity` separately, and suggests per-entity history tables. | Proposed in A-11. |
| X-11 | OWN 7 Nov lists "GROWTH_PARTNER: client portal access" and "Growth Partners can access everything relevant to their own projects". Earlier, OWN 2 confirmed Growth Partners are referral partners, separate from Clients, and the prompt gives them only their own leads and commissions. Partners have no projects of their own. | **Safe default:** Growth Partners see their own account, their submitted/attributed leads, conversion status of those leads, and their commissions. They do **not** see client projects, invoices or client contact data of converted clients. No client portal in V1 (P-05). Owner to confirm whether partners should see project status for clients they referred. **Resolved 7 Nov by C-33: Growth Partners are clients; the portal shows only their own client data.** |
| X-12 | C-31 (match reference PDFs exactly) vs BB p.16 (Anton and Inter only; Crimson Pro is not a brand typeface) and BB p.24 (letterhead style). | C-31 is the newer, explicit instruction: the invoice keeps Crimson Pro, exactly as in the reference. The brand book's typeface rule still governs the web app. |
| X-13 | C-31 asks for portal-generated payslips; C-08 excludes payroll and CNIC/IBAN storage from V1. | **Safe default:** the payslip PDF template and its renderer are built and tested against the reference now. It is not connected to any screen, and no payroll data, CNIC or IBAN is stored. When payroll is approved, it plugs into the ready template. |
| X-14 | The reference PDFs contain wording that cannot carry over unchanged: "VALID UNTIL" on an invoice (an invoice has a due date), no per-line prices, typos ("BUSINESSS", "Thankyou", "Convince Allowance"), founder spelled "Muhammad" (BB: "Mohammad"). | **Safe default:** keep every visual element identical. Invoices print "DUE DATE:" where quotations print "VALID UNTIL:" (same font, size, position). Totals use the reference's red total boxes, stacked at the reference spacing, for Total plus Tax / Paid / Balance Due when applicable. Typos corrected. Names come from Settings (brand spelling). All listed in docs/06. |


## 5. Autonomous defaults (adopted 7 Nov 2026, overrulable)

Each pending decision now runs on the default below. The traceability matrix marks these rows `Default`.

| ID | Default adopted |
|---|---|
| P-01 | Java 23 language level, built and run on JDK 25 LTS (patched runtime). |
| P-02 | Build proceeds on the received prompt. When the rest arrives it is merged and any new requirement added. |
| P-03 | Still blocking the backend (environment, not a business decision). Reported to owner. |
| P-04 | Seed the brand book's five services in brand order; more can be added in the app. |
| P-05 | No client login in V1. |
| P-06 | "Prepared for our Growth Partner" is not printed (the reference PDFs do not have it, and C-31 requires matching them). |
| P-07 | Non-PKR invoices record an issue-date PKR rate. |
| P-08 | Payment currency = invoice currency. |
| P-09 | Retainer invoices are created as drafts 5 days before billing; the Founder issues them. |
| P-10 | Commission engine with configurable rules (percent of collected amount, flat per conversion); **no rule or rate is seeded**. Nothing becomes payable until a rule exists, a payment is recorded, and the Founder approves. |
| P-11 | First valid submission wins; duplicates flagged; attribution changes logged with a reason. |
| P-12 | Project-level MANAGER role manages tasks and milestones in that project only. |
| P-13 | Expenses recorded by Founder (permission grantable). |
| P-14 | OTP on every Founder and Executive login; on new devices for others. |
| P-15 | 25 MB default, 500 MB deliverables, 10 MB proofs and receipts. |
| P-16 | Invoice numbers continue from 211 and print as in the reference ("INVOICE NO: 211"). Quotations and credit notes have their own counters from 1. Starting numbers editable by the Founder. |
| P-17 | Logo, watermark, stamp and signature taken from the embedded images in the reference PDFs (extracted unchanged, not traced). |
| P-18 | No Redis in V1. |
| P-19 | Quotation validity 7 days, invoice due 7 days; both in Settings. |
| P-20 | Stamp and CEO signature appear exactly as in the reference (C-31). |
| P-21 | Credit notes included. |
| P-22 | Frozen copy of accepted lines with links back; no re-entry. |
| P-23 | Dev-only secret capture flag, refused in production. |
| P-24 | Docker Compose deployment on a Linux server behind Caddy (automatic HTTPS). |
| P-25 | Palette-only status badges with text labels. |

## 6. Build-time assumptions (A-17 onwards): NOT approved, waiting for owner confirmation

No source document covers these details. They are **assumptions, not business rules**: the code follows them so it can work, each one can be changed, and none of them counts as confirmed until the owner says so. (Recorded first as D-01…D-09 on 7 Nov; renamed on the owner's instruction the same day.)

| ID | Assumption (unconfirmed) | Why |
|---|---|---|
| A-17 | A quotation's document discount applies to its **one-time lines only**. Monthly lines carry their own line discounts. | A one-off discount on a monthly line would repeat every month after conversion. |
| A-18 | Lines store the **discount as entered**; the share of a document discount is in the line subtotal and the document's discount total. | Otherwise editing, duplicating or converting applies the document discount twice (found by the quote-to-cash test). |
| A-19 | An invoice reduced only by **credit notes stays "Issued"**; "Partially paid" needs a payment. A fully credited invoice is "Paid". | A credit note is not money received (FIN-06). |
| A-20 | Retainers: no draft for a period that **starts after the renewal date**; the last period is cut at the renewal date; reminders **14 and 3 days** before; a retainer not renewed becomes **Ended** the next day. | Never bill beyond the agreed term without a decision. |
| A-21 | A retainer created from a quotation bills on the **day of its start date, capped at 28**. | Every month has a day 28. |
| A-22 | An expense recorded by someone who can also approve expenses is **recorded as approved**; others' wait. Only approved expenses count in reports. | Avoids a self-approval step. |
| A-23 | The overdue job runs daily at **06:15 Karachi time** and emails the client **once per invoice**. An expired quotation may still be accepted by someone allowed to convert quotations. | Repeated chasers are a human decision (A-06). |
| A-24 | Quotation, invoice and credit-note emails **attach the stored PDF** (migration V11). | The templates say "attached". |
| A-25 | *Replaced.* It concerned commission visibility for referral partners; the owner corrected that Growth Partners are clients (C-33), so commissions were removed. | — |
| A-26 | A Growth Partner (portal) account belongs to **exactly one client** for life; a client may have several accounts. To move a person to another client, invite a new account. | C-33 says a Growth Partner is a client; isolation is simplest and safest when the link never changes. |
| A-27 | Tasks are **hidden from the client unless marked "Show to client"**. The portal shows only title, milestone, status and due date; description, comments, assignee and attachments stay internal. | C-33 says "relevant" tasks; internal work notes are not for clients. |
| A-28 | Project files and client documents are **internal until shared**. Deliverables appear in the portal **automatically once approved**; submitted or sent-back versions never do. | Nothing leaves the agency by accident. |
| A-29 | **Expense approval stays Founder-only** (separation of duties): the Executive records expenses, the Founder approves them. Together with ownership, security configuration, permission grants, managing everyone's sessions and bank accounts, this is the Founder-only 17% (Executive holds 30 of 36 Founder permissions = 83%, C-34). | C-34 keeps "critical controls" with the Founder; approving one's own spending is the classic one. |
| A-30 | Portal billing shows **issued, partly paid, paid, overdue and cancelled invoices** (never drafts), **non-voided payments** only, payment proofs, and credit-note PDFs. Exchange rates to PKR, who recorded a payment and internal notes are not shown. | The client sees what was sent to them, not internal bookkeeping. |
| A-31 | Project comments are **internal by default**. Staff choose "Client messages" to write to the client; anything a portal account writes is a client message and notifies the project manager and team. | Keeps internal discussion out of the portal. |
| A-32 | "Receipts" in the portal means the **recorded payment, its proof file and the invoice PDF** (which shows the amount paid). No separate receipt PDF is produced, because no receipt design was supplied and the stationery must match the reference exactly. | Avoids inventing a document layout. Confirm or supply a receipt sample. |
| A-33 | Kanban boards: dropping a lead on **Won opens the lead** so it is converted explicitly (A-07); **Lost** and **Blocked** ask for the reason; the task board's **Done** column shows the last 30 days; columns show up to 50 leads or 100 tasks with a link to the full list. | Same rules as the detail pages; keeps boards fast. |
| A-34 | Retainer-draft and renewal reminders still go **to the Founder only**, although the Executive may now act on them. | No source says who should receive them; adding recipients is a one-line change once confirmed. |
| A-35 | The landing page's three doors (Admin / Employee / Growth Partner) only **preselect** the login card. Everyone uses the one sign-in; the profile the server returns decides where they land (Founder, Executive, Standard → their dashboard; Growth Partner → portal). Signing in through the "wrong" door still works and shows a one-line notice; it never grants anything. | C-36 asked for one authentication system; refusing a correct password because of a tab adds nothing to security. Confirm, or ask for wrong-door sign-ins to be refused. |
| A-36 | The landing page copy is kept **word for word** although parts describe things V1 does not do: "payroll line", "your hours, your payslip", Growth Partners "approve proposals and MOUs (which locks the price and starts the project)", "weekly reports", and the marketing figures (since 2019, 6 markets, ROAS 11.62, 1,247 purchases, 40 days). | The owner asked to preserve the design and not to invent requirements; changing claims is the owner's call. Listed in docs/07 for review. |


## 7. Release decisions (November 2026, owner)

| ID | Decision | Effect |
|---|---|---|
| R-01 | Quotations, invoices and credit notes print **no banking details** (bank name, account title, account number, IBAN). | Bank block removed from the invoice stationery (content stream, not painted over), the renderer and `InvoiceSheet`; `tools/pdf-fidelity` rebuilds the stationery without it. Bank accounts stay in Settings as internal records. |
| R-02 | Quotation and invoice **numbers are editable** on drafts (blank = next automatic number). | Same stored value in UI, PDF, file name and database; unique per document type; the counter moves past a hand-picked numeric value. Issued numbers never change. |
| R-03 | **Payroll V1** is approved for payslips; supersedes C-08 and X-13 for payslips only. | Founder (`PAYROLL_MANAGE`) enters the template's earnings and deductions; the system only adds them up (no tax rules). Draft → issued → corrected by supersede. Employees see only their own issued payslips (`PAYSLIP_VIEW_OWN`). **CNIC and IBAN are still never stored**; the payslip prints "—" in those boxes. |

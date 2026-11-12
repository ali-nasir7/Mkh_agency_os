# 02 - Database Design

> **Correction (7 Nov 2026, C-33):** Growth Partners are clients using a portal, not referral partners. Commission rules, commissions and lead/client attribution described below were removed by migration V12; the client portal is described in docs/05 §2 (Group G) and docs/07. Text below that mentions commissions is kept only as history.

Version 0.9 (draft), 7 November 2026. PostgreSQL 16. Flyway migrations are the only way the schema changes (C-16).

## 1. Conventions

- Primary keys: `uuid` (generated in the application as UUID v7, so they sort by creation time). Exception: `audit_log` and `email_attempt` use `bigint` identity for volume.
- Every business table: `created_at timestamptz not null`, `updated_at timestamptz not null`, `created_by uuid` where a user creates it.
- Optimistic locking (`version int not null`) on: lead, client, project, task, quotation, invoice, retainer, commission, expense, company_settings, service, service_package.
- Money: `numeric(19,2)` + `currency char(3)` referencing `currency(code)`. Exchange rates: `numeric(19,8)`, meaning PKR per one unit.
- Enumerations stored as `varchar` with a `CHECK` constraint (readable, easy to extend through a migration).
- Emails stored lower-cased in `citext` columns with unique indexes where they identify something.
- Soft deletion only where justified: `uploaded_file` (audit trail of proofs and receipts), `app_user` (deactivated, never deleted, because financial records point to users). Everything else either has a status (cancelled, inactive) or is hard-deleted when it is a draft.
- Search: `pg_trgm` GIN indexes on names, companies, emails and document numbers.
- Extensions: `citext`, `pg_trgm`.
- Migration naming: `V{n}__{module}_{description}.sql`. Each module's tables are created in its own migrations.

## 2. Tables by module

### users / auth

| Table | Key columns | Constraints and notes |
|---|---|---|
| `app_user` | id, email citext, password_hash null, full_name, phone, role, access_level null, email_verified_at, must_change_password, status, failed_login_count, locked_until, last_login_at, password_changed_at, permissions_version, deactivated_at | email unique; role in (FOUNDER, EMPLOYEE, GROWTH_PARTNER); access_level in (STANDARD, EXECUTIVE), required for EMPLOYEE and null otherwise; partial unique index: one FOUNDER; status in (INVITED, PENDING_VERIFICATION, ACTIVE, SUSPENDED, DEACTIVATED); ACTIVE requires email_verified_at |
| `permission` | code pk, permission_group (F, E, S, G), description, founder_only | seeded from code (docs/05 §2) |
| `profile_permission` | profile_key, permission_code | pk both; profile_key in (FOUNDER, EMPLOYEE_EXECUTIVE, EMPLOYEE_STANDARD, GROWTH_PARTNER) |
| `user_permission_grant` | user_id, permission_code, granted_by, granted_at | pk (user_id, permission_code); trigger refuses founder_only permissions and non-employee users |
| `invitation` | id, email, full_name, role, access_level, designation, department_id, token_hash, expires_at, consumed_at, revoked_at, invited_by, user_id | token_hash unique; partial unique index: one open invitation per email |
| `refresh_token` | id, user_id, family_id, token_hash, issued_at, expires_at, last_used_at, revoked_at, revoke_reason, replaced_by_id, user_agent, ip_hash | token_hash unique; index (user_id, revoked_at); family revoked together on reuse |
| `password_reset_token` | id, user_id, token_hash, expires_at, used_at | token_hash unique |
| `otp_challenge` | id, user_id, purpose, code_hash, expires_at, attempts, consumed_at | |
| `email_verification_token` | id, user_id, email, token_hash, expires_at, used_at | token_hash unique; used for Founder first login and email changes |
| `known_device` | id, user_id, device_hash, first_seen_at, last_seen_at | new-device OTP (P-14) |

### audit

| Table | Key columns | Notes |
|---|---|---|
| `audit_log` | id bigint, occurred_at, actor_user_id, actor_role, action, entity_type, entity_id, request_id, ip_hash, user_agent, before_data jsonb, after_data jsonb | Append-only: an `UPDATE`/`DELETE` trigger raises an error. Indexes on (entity_type, entity_id), (actor_user_id, occurred_at), (action, occurred_at). |
| `activity_event` | id, entity_type, entity_id, type, actor_user_id, payload jsonb, occurred_at | Business timeline (A-11). Index (entity_type, entity_id, occurred_at desc). |

### settings

| Table | Key columns | Notes |
|---|---|---|
| `company_settings` | id (single row), legal_name, display_name, address lines, city, country, email, phone, website, base_currency, default_tax_rate numeric(5,2) default 0, quotation_validity_days, invoice_due_days, retainer_draft_lead_days, timezone, version | Check: exactly one row. default_tax_rate between 0 and 100. |
| `currency` | code pk, name, symbol, active | Seeded PKR, USD, CAD, AED. |
| `bank_account` | id, label, account_title, bank_name, account_number, iban, swift_code, currency null, is_default, active | Company's own accounts printed on invoices. One default per currency (partial unique index). |
| `document_sequence` | name pk, prefix, next_value, padding | INVOICE, QUOTATION, CREDIT_NOTE, CLIENT, PROJECT, RETAINER. Locked `FOR UPDATE` when a number is taken. |
| `lead_source` | id, name, active, sort_order | name unique. Seeded: Website, Contact Form, Referral, Google, LinkedIn, Manual Entry, Campaign, Other. |
| `department` | id, name, active | name unique. |
| `expense_category` | id, name, active | name unique. (Owned by finance; listed here because it is reference data.) |

### files

| Table | Key columns | Notes |
|---|---|---|
| `uploaded_file` | id, storage_key, original_filename, content_type, size_bytes, sha256, category, owner_entity_type, owner_entity_id, uploaded_by, deleted_at, deleted_by | storage_key unique; category in (PROJECT_FILE, DELIVERABLE, TASK_ATTACHMENT, PAYMENT_PROOF, EXPENSE_RECEIPT, CLIENT_DOCUMENT, EMPLOYEE_ATTACHMENT, LEAD_IMPORT, GENERATED_PDF, BRAND_ASSET); index (owner_entity_type, owner_entity_id) |

### notifications

| Table | Key columns | Notes |
|---|---|---|
| `email_delivery` | id, template_key, to_address, cc_addresses, subject, body_html, body_text, related_entity_type, related_entity_id, status, attempt_count, max_attempts, next_attempt_at, last_error, sent_at, provider_message_id, idempotency_key | status in (PENDING, SENDING, SENT, RETRY_SCHEDULED, DEAD, CAPTURED, CANCELLED); idempotency_key unique; index (status, next_attempt_at) |
| `email_attempt` | id bigint, delivery_id, attempt_no, started_at, finished_at, outcome, smtp_reply_code, error_class, error_message | unique (delivery_id, attempt_no) |
| `notification` | id, recipient_user_id, type, title, body, link_path, entity_type, entity_id, read_at, created_at | index (recipient_user_id, read_at, created_at desc) |
| `event_publication` | managed by Spring Modulith | Reliable in-process events. |

### employees

| Table | Key columns | Notes |
|---|---|---|
| `employee_profile` | user_id pk/fk, employee_code, designation, department_id, joining_date, employment_status, employment_type, notes | employee_code unique; employment_status in (ACTIVE, ON_LEAVE, RESIGNED, TERMINATED). **No CNIC, no bank details** (C-08). Payroll later adds its own tables keyed on user_id. |

Workload and performance are computed from tasks and projects, not stored.

### growthpartners

| Table | Key columns | Notes |
|---|---|---|
| `growth_partner_profile` | user_id pk/fk, partner_code, company_name, phone, country, city, status, notes | partner_code unique |
| `commission_rule` | id, name, basis, rate_percent, flat_amount, flat_currency, applies_to, max_retainer_months, active | basis in (PERCENT_OF_COLLECTED, FLAT_PER_CONVERSION) (P-10); applies_to in (ONE_TIME, RETAINER, ALL) |
| `growth_partner_rule_assignment` | id, growth_partner_id, rule_id, effective_from, effective_to | no overlapping periods per partner (exclusion constraint) |
| `commission` | id, growth_partner_id, client_id, lead_id, invoice_id, payment_id, rule_id, rule_snapshot jsonb, base_amount, currency, exchange_rate_to_pkr, amount, amount_pkr, status, eligible_at, approved_by, approved_at, paid_at, paid_reference, rejection_reason, version | status in (PENDING, ELIGIBLE, APPROVED, PAID, REJECTED, VOID); unique (payment_id, rule_id) prevents double commission; check: PAID requires approved_at |

### catalog

| Table | Key columns | Notes |
|---|---|---|
| `service_category` | id, name, icon_key, sort_order, active | name unique |
| `service` | id, category_id, name, description, pricing_model, base_price null, currency null, default_tax_rate null, active, version | pricing_model in (ONE_TIME, MONTHLY_RETAINER, CUSTOM_QUOTE); base_price required unless CUSTOM_QUOTE |
| `service_package` | id, service_id, name, description, features jsonb, price, currency, billing_type, duration_value, duration_unit, sort_order, active, version | billing_type in (ONE_TIME, MONTHLY) |

### leads

| Table | Key columns | Notes |
|---|---|---|
| `lead` | id, name, company, email citext, phone, phone_normalized, country, industry, required_service_id, estimated_budget, budget_currency, lead_source_id, assigned_employee_id, growth_partner_id, status, priority, follow_up_at, lost_reason, converted_client_id, converted_at, duplicate_of_lead_id, version | status in (NEW, CONTACTED, QUALIFIED, PROPOSAL_SENT, NEGOTIATION, WON, LOST); priority in (LOW, MEDIUM, HIGH, URGENT); indexes: status, assigned_employee_id, growth_partner_id, follow_up_at, email, phone_normalized; trigram on name, company |
| `lead_note` | id, lead_id, author_id, body, created_at, edited_at | |
| `lead_status_history` | id, lead_id, from_status, to_status, changed_by, changed_at, note | |
| `lead_import_batch` | id, file_id, status, total_rows, imported_rows, duplicate_rows, error_rows, created_by | |
| `lead_import_row` | id, batch_id, row_number, raw_data jsonb, outcome, messages jsonb, lead_id | Validation and duplicate results per row, shown before commit. |

Duplicate detection: same normalised email, or same normalised phone, or same company plus similar name (trigram similarity above 0.8).

### clients

| Table | Key columns | Notes |
|---|---|---|
| `client` | id, client_code, name, company, email citext, phone, country, billing address lines, city, postal_code, tax_number, tax_label, default_currency, source_lead_id, growth_partner_id, status, version | client_code unique; source_lead_id unique (a lead converts once); status in (ACTIVE, INACTIVE) |
| `client_note` | id, client_id, author_id, body, created_at, edited_at | |

`growth_partner_id` on client is the attribution used for commissions, copied from the lead at conversion.

### quotations

| Table | Key columns | Notes |
|---|---|---|
| `quotation` | id, number null, lead_id null, client_id null, title, currency, issue_date, valid_until, status, discount_type, discount_value, subtotal_one_time, subtotal_monthly, discount_total, tax_total_one_time, tax_total_monthly, total_one_time, total_monthly, notes, terms, sent_at, accepted_at, rejected_at, rejection_reason, converted_at, version | check: lead_id or client_id present; number unique, assigned when sent; status in (DRAFT, SENT, ACCEPTED, REJECTED, EXPIRED, CANCELLED, CONVERTED) |
| `quotation_item` | id, quotation_id, line_no, service_id, package_id, description, billing_type, quantity, unit_price, discount_amount, tax_rate, line_subtotal, line_tax, line_total, retainer_start_date | unique (quotation_id, line_no) |

### projects

| Table | Key columns | Notes |
|---|---|---|
| `project` | id, project_code, client_id, service_id, name, description, project_manager_id, start_date, expected_delivery_date, actual_completion_date, budget, budget_currency, status, priority, progress_percent, source_quotation_id, version | status in (PLANNING, ACTIVE, ON_HOLD, IN_REVIEW, COMPLETED, CANCELLED); progress 0 to 100 |
| `project_member` | project_id, user_id, project_role, added_by, added_at | pk (project_id, user_id); project_role in (MANAGER, MEMBER) |
| `milestone` | id, project_id, title, description, due_date, status, completed_at, sort_order | |
| `project_comment` | id, project_id, author_id, body, created_at, edited_at | internal only |
| `project_deliverable` | id, project_id, milestone_id, file_id, title, version_no, status, submitted_by, submitted_at, reviewed_by, reviewed_at, review_note | status in (SUBMITTED, APPROVED, CHANGES_REQUESTED) |
| `project_status_history` | id, project_id, from_status, to_status, changed_by, changed_at, note | |

### tasks

| Table | Key columns | Notes |
|---|---|---|
| `task` | id, project_id, milestone_id, title, description, assignee_id, priority, status, due_date, created_by, completed_at, blocked_reason, sort_order, version | status in (TODO, IN_PROGRESS, IN_REVIEW, DONE, BLOCKED); index (assignee_id, status, due_date), (project_id, status) |
| `task_dependency` | task_id, depends_on_task_id | pk both; check not equal; cycle check in service |
| `task_comment` | id, task_id, author_id, body, created_at, edited_at | |
| `task_attachment` | task_id, file_id | pk both |
| `task_status_history` | id, task_id, from_status, to_status, changed_by, changed_at | |

### billing

| Table | Key columns | Notes |
|---|---|---|
| `invoice` | id, number null, client_id, invoice_type, source_quotation_id, retainer_id, period_start, period_end, project_id, currency, exchange_rate_to_pkr_at_issue (P-07), issue_date, due_date, status, discount_type, discount_value, subtotal, discount_total, tax_total, total, amount_paid, amount_credited, balance_due, notes, payment_instructions, bank_account_id, pdf_file_id, issued_at, issued_by, cancelled_at, cancelled_by, cancel_reason, version | number unique; invoice_type in (ONE_TIME, RETAINER, MANUAL); status in (DRAFT, ISSUED, PARTIALLY_PAID, PAID, OVERDUE, CANCELLED); unique (retainer_id, period_start) stops duplicate monthly invoices; check balance_due = total - amount_paid - amount_credited and balance_due >= 0; index (status, due_date), (client_id, issue_date) |
| `invoice_item` | id, invoice_id, line_no, service_id, description, quantity, unit_price, discount_amount, tax_rate, line_subtotal, line_tax, line_total, source_quotation_item_id | unique (invoice_id, line_no) |
| `payment` | id, invoice_id, amount, currency, exchange_rate_to_pkr, amount_pkr, payment_date, method, reference, proof_file_id, notes, recorded_by, recorded_at, voided_at, voided_by, void_reason | amount > 0; rate > 0; currency must equal invoice currency (P-08, enforced in service and by trigger); method in (BANK_TRANSFER, CASH, CHEQUE, ONLINE_TRANSFER, OTHER) |
| `credit_note` | id, number, invoice_id, amount, currency, exchange_rate_to_pkr, reason, issued_at, issued_by, pdf_file_id | number unique (P-21) |
| `invoice_status_history` | id, invoice_id, from_status, to_status, changed_by, changed_at, reason | |

### retainers

| Table | Key columns | Notes |
|---|---|---|
| `retainer` | id, retainer_code, client_id, service_id, package_id, source_quotation_id, source_quotation_item_id, title, currency, monthly_amount, tax_rate, billing_cycle, billing_day, start_date, next_billing_date, renewal_date, status, paused_at, cancelled_at, cancel_reason, version | status in (ACTIVE, PAUSED, CANCELLED, ENDED); billing_cycle in (MONTHLY) for V1 (A-15); billing_day 1 to 28 |

Retainer history = `activity_event` rows (amount, status and date changes with old/new values) plus its invoices.

### finance

| Table | Key columns | Notes |
|---|---|---|
| `expense` | id, category_id, expense_date, amount, currency, exchange_rate_to_pkr, amount_pkr, payment_method, vendor, description, receipt_file_id, status, created_by, approved_by, approved_at, rejection_reason, version | status in (SUBMITTED, APPROVED, REJECTED); only APPROVED counts in reports |

Reports are queries, not tables. If a report gets slow, a materialised view is added through a migration with a documented refresh schedule.

## 3. Reporting definitions (exact meaning of each number)

| Metric | Definition (all in PKR unless filtered by currency) |
|---|---|
| Invoiced revenue (period) | Sum of `total × exchange_rate_to_pkr_at_issue` for invoices issued in the period, status not DRAFT/CANCELLED, minus credit notes issued in the period. |
| Collected revenue (period) | Sum of `payment.amount_pkr` with payment_date in the period, not voided. |
| Outstanding receivables (as of date) | Sum of `balance_due × exchange_rate_to_pkr_at_issue` for ISSUED, PARTIALLY_PAID, OVERDUE invoices. |
| Overdue receivables | Same, status OVERDUE. |
| Expenses (period) | Sum of APPROVED `expense.amount_pkr` with expense_date in the period. |
| Net operating overview | Collected revenue minus expenses (cash view). Invoiced revenue minus expenses shown separately and labelled as accrual view. |
| Exchange difference | For fully paid foreign invoices: collected PKR minus invoiced PKR. |
| Retainer revenue / project revenue | Invoiced or collected, split by `invoice_type`. |
| Revenue by service / by client | From invoice items (service_id) and invoices (client_id); collected split proportionally by line totals. |
| Monthly retainer revenue (run-rate) | Sum of ACTIVE retainers' monthly_amount converted at the latest recorded rate for that currency, labelled as an estimate. |

## 4. Entity relationship overview

```mermaid
erDiagram
  APP_USER ||--o| EMPLOYEE_PROFILE : has
  APP_USER ||--o| GROWTH_PARTNER_PROFILE : has
  APP_USER ||--o{ REFRESH_TOKEN : owns
  APP_USER ||--o{ INVITATION : "invited by"
  GROWTH_PARTNER_PROFILE ||--o{ LEAD : refers
  APP_USER ||--o{ LEAD : "assigned employee"
  LEAD_SOURCE ||--o{ LEAD : source
  SERVICE ||--o{ LEAD : "required service"
  LEAD ||--o{ LEAD_NOTE : has
  LEAD ||--o| CLIENT : "converts to"
  LEAD ||--o{ QUOTATION : receives
  CLIENT ||--o{ QUOTATION : receives
  QUOTATION ||--|{ QUOTATION_ITEM : contains
  SERVICE_CATEGORY ||--o{ SERVICE : groups
  SERVICE ||--o{ SERVICE_PACKAGE : offers
  CLIENT ||--o{ PROJECT : owns
  PROJECT ||--o{ PROJECT_MEMBER : staffed
  PROJECT ||--o{ MILESTONE : has
  PROJECT ||--o{ TASK : has
  TASK ||--o{ TASK_COMMENT : has
  PROJECT ||--o{ PROJECT_DELIVERABLE : delivers
  CLIENT ||--o{ INVOICE : billed
  QUOTATION ||--o{ INVOICE : "converted into"
  QUOTATION ||--o{ RETAINER : "converted into"
  CLIENT ||--o{ RETAINER : holds
  RETAINER ||--o{ INVOICE : generates
  INVOICE ||--|{ INVOICE_ITEM : contains
  INVOICE ||--o{ PAYMENT : receives
  INVOICE ||--o{ CREDIT_NOTE : adjusted
  PAYMENT ||--o{ COMMISSION : triggers
  GROWTH_PARTNER_PROFILE ||--o{ COMMISSION : earns
  EXPENSE_CATEGORY ||--o{ EXPENSE : groups
  UPLOADED_FILE ||--o{ PAYMENT : proves
  UPLOADED_FILE ||--o{ EXPENSE : receipts
```

## 5. Migration and test strategy

- Every migration runs in CI against a fresh PostgreSQL 16 and against a copy of the previous release's schema with seed data.
- A migration test checks that Hibernate's view of each entity matches the Flyway schema (`ddl-auto=validate`).
- Seed data for local development is a separate Flyway location enabled only by the `dev` profile, never in production.

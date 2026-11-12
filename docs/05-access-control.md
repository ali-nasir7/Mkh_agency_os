# 05 - Access Control, Accounts and Authentication

Version 0.9 (draft), 7 November 2026. Supersedes the role tables in docs/01 §5 where they differ.

## 1. Access profiles

There are three **roles** (what a person is) and, for employees, an **access level** (how much they may do). Permissions come from the combination, never from checks on a specific person's name or email in code.

| Role | Access level | Profile key | Who |
|---|---|---|---|
| `FOUNDER` | - | `FOUNDER` | Exactly one account. Complete system access. |
| `EMPLOYEE` | `EXECUTIVE` | `EMPLOYEE_EXECUTIVE` | Elevated employee (Ali). Designation stays "Employee". |
| `EMPLOYEE` | `STANDARD` | `EMPLOYEE_STANDARD` | Normal employees. |
| `GROWTH_PARTNER` | - | `GROWTH_PARTNER` | External referral partners. |

Rules:
- There is no `CO_FOUNDER` role and the word does not appear anywhere in the product.
- Exactly one `FOUNDER` exists (database partial unique index).
- Only the Founder can set or remove `EXECUTIVE` access. Every change is audited.
- How Ali's account is identified: the deployment sets `EXECUTIVE_ACCOUNT_EMAIL`. On startup, if no account with that email exists, the system creates an `EXECUTIVE` invitation for it and emails a setup link. After that, the email address in config has no further power: access comes only from the stored access level, which only the Founder can change. Removing the variable changes nothing.
- The Founder can also grant individual extra permissions to a Standard employee (for example "manage leads"), but never a Founder-only permission (blocked in code and by a database trigger).

## 2. Permission catalogue

Every endpoint declares exactly one permission. Services then apply data scope (own records vs all records).

### Group F: Founder-only (ownership and critical security controls, C-34)

Migration V12 rebuilt the grants. The Executive (Ali) holds 30 of the Founder's 36 permissions (83%); only these six stay with the Founder.

| Permission | Covers |
|---|---|
| `OWNERSHIP_MANAGE` | Founder account, ownership transfer, bootstrap management |
| `SECURITY_CONFIG_MANAGE` | Authentication and security configuration endpoints |
| `ACCESS_MANAGE` | Set anyone's access level; grant/revoke individual permissions |
| `SESSION_MANAGE_ALL` | View and revoke other users' sessions |
| `BANK_ACCOUNT_MANAGE` | Add or change the bank accounts printed on invoices (where money is paid to) |
| `EXPENSE_APPROVE` | Approve or reject expenses (separation of duties, assumption A-29) |

### Group E: Executive and Founder (operations, people and finance)

| Permission | Covers |
|---|---|
| `EMPLOYEE_ACCOUNT_MANAGE` | Invite employees; edit profiles; suspend, reactivate; employee attachments |
| `AUDIT_LOG_VIEW` | Read-only audit log viewer and CSV export |
| `COMPANY_SETTINGS_MANAGE` | Legal profile, tax default, numbering, payment terms (not bank accounts) |
| `INVOICE_MANAGE` | Create, edit, issue, cancel, resend invoices |
| `PAYMENT_MANAGE` | Record and void payments, attach proofs |
| `CREDIT_NOTE_MANAGE` | Issue credit notes |
| `RETAINER_MANAGE` | Create, change, pause, cancel retainers; issue retainer drafts |
| `QUOTATION_CONVERT` | Accept a quotation and convert it into invoice, retainer and project records |
| `EXPENSE_MANAGE` | Record and edit expenses (approval stays with the Founder) |
| `PROJECT_MANAGE_ALL` | View and manage every project, team, milestone, deliverable; share files with the client |
| `TASK_MANAGE_ALL` | Create, assign, reassign, manage every task; mark tasks "show to client" |
| `EMPLOYEE_VIEW_ALL` | Employee directory, workload, activity, attachments (read) |
| `EMPLOYEE_ASSIGNMENT_MANAGE` | Add/remove employees on projects, assign work |
| `GROWTH_PARTNER_MANAGE` | Invite, edit, suspend, reactivate client portal (Growth Partner) accounts |
| `LEAD_MANAGE_ALL` | All leads, assignment, import, conversion to client |
| `CLIENT_MANAGE` | Create and edit clients, notes, client documents and their sharing |
| `CATALOG_MANAGE` | Services and packages |
| `QUOTATION_MANAGE` | Draft, send, reject, cancel quotations |
| `FINANCE_VIEW` | Invoices, payments, credit notes, retainers, expenses (read and download PDFs) |
| `FINANCE_REPORT_VIEW` | Financial reports and their CSV exports |
| `ADMIN_DASHBOARD_VIEW` | The management dashboard |
| `REFERENCE_DATA_MANAGE` | Lead sources, departments, expense categories |
| `EMAIL_DELIVERY_MANAGE` | Email delivery history, retry, cancel, send test email |
| `GLOBAL_SEARCH_ALL` | Search across all records |

### Group S: Standard employee (own work)

| Permission | Covers |
|---|---|
| `WORK_VIEW_OWN` | Projects they belong to, their tasks, employee dashboard, task board |
| `TASK_UPDATE_OWN` | Update status of tasks assigned to them; comments; attachments |
| `PROJECT_CONTRIBUTE` | Comments, deliverable uploads, submit for review on member projects; managers of a project get its task and milestone management (project-level role) |
| `LEAD_WORK_ASSIGNED` | View and work leads assigned to them (notes, status, follow-ups, lead board) |
| `CLIENT_VIEW_RELATED` | Read clients of their projects and assigned leads |
| `SELF_SERVICE` | Own profile, password, sessions, notifications |

### Group G: Growth Partner = client portal account (C-33)

A Growth Partner is a person from a client, not a referral partner. Every portal endpoint (`/api/v1/portal/...`) scopes its queries by the client id stored on the caller's own `growth_partner_profile`; the id is never taken from the request. A record of another client answers 404.

| Permission | Covers |
|---|---|
| `PORTAL_PROJECT_VIEW` | Own client's projects and progress, milestones, tasks marked "show to client", approved deliverables, shared project files, client messages, shared client documents |
| `PORTAL_BILLING_VIEW` | Own client's issued invoices and their PDFs, non-voided payments with proofs, credit-note PDFs, balance due |
| `PORTAL_MESSAGE` | Post a message on one of their projects (notifies the project team) |
| `SELF_SERVICE` | Own profile, password, sessions, notifications |

### Profile → permissions

| Profile | Gets | Count |
|---|---|---|
| `FOUNDER` | F + E + S | 36 |
| `EMPLOYEE_EXECUTIVE` | E + S | 30 (83% of the Founder) |
| `EMPLOYEE_STANDARD` | S (+ individual grants from E only) | 6 |
| `GROWTH_PARTNER` | G + `SELF_SERVICE` | 4 |

## 3. What Ali (Executive) can and cannot do (C-34)

**Can (everything operational):**
- Invite, edit, suspend and reactivate employees; manage their attachments; see workload and activity.
- Invite and manage client portal (Growth Partner) accounts.
- Issue, edit, cancel and resend invoices; record and void payments; issue credit notes; manage retainers; accept quotations and convert them.
- Record expenses (approval is the Founder's, A-29).
- Manage all projects, tasks, milestones, deliverables, files and client sharing; use both Kanban boards.
- Manage all leads and clients, client documents, services and packages, quotations.
- Company settings (legal profile, tax default, numbering, terms), reference data and email delivery.
- Read the audit log, the management dashboard, all financial reports; global search.

**Cannot (Founder-only, 6 permissions):**
- Anything about the Founder account: ownership, transfer, bootstrap, credentials.
- Security and authentication configuration; other people's sessions.
- Change anyone's access level or grant individual permissions.
- Add or change bank accounts (where clients pay).
- Approve or reject expenses.

All of this is enforced on the server (endpoint annotation + service scope + database trigger for grants). The database test suite checks the exact Founder-only set and the 80–90% band on every run.

## 4. Enforcement

1. **Endpoint:** 125 of the 184 endpoints declare their permission with `@PreAuthorize` (`hasAuthority` / `hasAnyAuthority`). The other 59 (lists and records whose visibility depends on ownership: leads, projects, tasks, clients, quotations, expenses, search) check the permission and the data scope in code (`CurrentUser.can`, membership, assignee, client id).
2. **Early check:** `EarlyAuthorization` applies the declared permission before the request body is read, so a caller without it always gets 403, never a validation error. Method security still runs afterwards.
3. **Service:** services re-check permission and data scope; repositories receive the scope as a query parameter, and nothing is filtered after loading.
4. **Token:** the access token carries only the user id, the profile key, a permissions version and the password-change flag. Permissions are loaded server-side per request (cached for 60 seconds, evicted on change), so revoking or suspending takes effect on existing tokens (tested live).
5. **Password change:** while the flag is set, the API serves only `GET /me` and `POST /me/password` (403 `PASSWORD_CHANGE_REQUIRED`).
6. **Database:** a trigger refuses any `user_permission_grant` of a Founder-only permission and any second `FOUNDER` row.
7. **Frontend:** navigation is built from `/api/v1/me`. This is display only; the backend refuses regardless.
8. **Tests:**
   - `tools/live/live_api_test.py` calls all 175 protected endpoints anonymously and as each of the four profiles against the running app: 700 calls, 258 correct refusals, no wrong grants.
   - `constraint-tests.sql` checks the stored grants.
   - `PortalIsolationFlowIT` and the live portal checks prove client isolation.

## 5. Account setup and authentication flows

**Founder (bootstrap):**
1. Deployment sets `FOUNDER_EMAIL`, `FOUNDER_NAME`, `FOUNDER_INITIAL_PASSWORD`.
2. First startup on an empty database creates the Founder with status `PENDING_VERIFICATION` and the hashed password. If a Founder exists, these variables are ignored (they can never overwrite a password).
3. First sign-in: the password is checked, then a verification link is emailed. Access starts only after the link is used. The Founder must then set a new password (the initial one is treated as temporary).
4. Founder sign-ins require an emailed one-time code (OTP) every time.

**Employee and Growth Partner:**
1. Founder or Executive enters name, email and, for employees, designation, department and access level (only the Founder can choose Executive); for a Growth Partner, the client the account belongs to.
2. The system creates an invitation with a single-use, 72-hour setup link (token stored as a hash only) and emails it.
3. Opening the link verifies the email and lets the person set a password. The account becomes `ACTIVE` and the invitation is consumed in the same transaction.
4. An expired link can be reissued by whoever may invite that person. The old link stops working.
5. Executive sign-ins also require an emailed OTP. Standard employees and Growth Partners get an OTP when signing in from a new device.

**Email verification is compulsory:** no account reaches `ACTIVE` without proving its email. Changing an email address requires verifying the new address before it takes effect.

**Ownership transfer:** done with a server-side command (`transfer-ownership`) that needs server access, the current Founder's password and an OTP sent to the current Founder email. It is not exposed in the web app in V1, which is the safest place for an irreversible operation.

## 6. API plan (access-related endpoints)

| Method and path | Permission |
|---|---|
| `POST /api/v1/auth/login`, `/auth/otp/verify`, `/auth/refresh`, `/auth/logout` | public / own session |
| `POST /api/v1/auth/password/forgot`, `/auth/password/reset` | public (rate limited) |
| `GET /api/v1/auth/invitations/{token}`, `POST …/accept` | public (token) |
| `POST /api/v1/auth/email/verify` | public (token) |
| `GET /api/v1/me`, `PATCH /me`, `GET /me/sessions`, `DELETE /me/sessions/{id}` | `SELF_SERVICE` |
| `POST /api/v1/employees/invitations` | `EMPLOYEE_ACCOUNT_MANAGE` |
| `PATCH /api/v1/employees/{id}/access-level` | `ACCESS_MANAGE` |
| `PUT /api/v1/users/{id}/permission-grants` | `ACCESS_MANAGE` |
| `POST /api/v1/users/{id}/suspend`, `/reactivate` | `EMPLOYEE_ACCOUNT_MANAGE` (employees), `GROWTH_PARTNER_MANAGE` (partners) |
| `POST /api/v1/growth-partners/invitations` | `GROWTH_PARTNER_MANAGE` |
| `GET/DELETE /api/v1/users/{id}/sessions` | `SESSION_MANAGE_ALL` |
| `GET /api/v1/audit`, `/audit/facets`, `/audit/export` | `AUDIT_LOG_VIEW` |
| `GET /api/v1/portal/account`, `/portal/dashboard`, `/portal/documents[/{fileId}]` | `PORTAL_PROJECT_VIEW` or `PORTAL_BILLING_VIEW` (scoped to own client) |
| `GET /api/v1/portal/projects[/{id}]`, `/portal/projects/{id}/files/{fileId}` | `PORTAL_PROJECT_VIEW` (scoped to own client) |
| `POST /api/v1/portal/projects/{id}/messages` | `PORTAL_MESSAGE` (scoped to own client) |
| `GET /api/v1/portal/invoices[/{id}]`, `/invoices/{id}/pdf`, `/portal/payments`, `/payments/{id}/proof`, `/credit-notes/{id}/pdf` | `PORTAL_BILLING_VIEW` (scoped to own client) |
| `POST /api/v1/settings/bank-accounts` | `BANK_ACCOUNT_MANAGE` |

The full module API list follows the same pattern: `GET` collection/detail needs the view permission of its group; writes need the manage permission. It is generated into the OpenAPI document, with the permission named in each operation's description.

## 7. Frontend navigation by profile

| Section | Founder | Executive | Standard | Growth Partner (client portal) |
|---|---|---|---|---|
| Dashboard | management | management | my work | portal home |
| Leads (list, board, import) | ✓ | ✓ | assigned only | - |
| Clients (incl. documents, portal accounts) | ✓ | ✓ | related (read) | - |
| Quotations | ✓ | ✓ | - | - |
| Projects, Tasks, Task board | ✓ | ✓ | my projects, my tasks | - |
| Services | ✓ | ✓ | - | - |
| Invoices, Payments, Retainers | ✓ | ✓ | - | - |
| Expenses | ✓ (approve) | ✓ (record) | - | - |
| Reports | ✓ | ✓ | - | - |
| Growth Partners (portal accounts) | ✓ | ✓ | - | - |
| Employees (incl. attachments) | ✓ | ✓ | - | - |
| Email deliveries | ✓ | ✓ | - | - |
| Settings: company, tax, numbering | ✓ | ✓ | - | - |
| Settings: bank accounts | ✓ | read | - | - |
| Settings: lead sources, departments, categories | ✓ | ✓ | - | - |
| Audit log | ✓ | ✓ | - | - |
| Access levels and permission grants | ✓ | - | - | - |
| Portal: projects, documents, invoices, payments, company | - | - | - | ✓ own client only |
| My account (profile, password, sessions) | ✓ | ✓ | ✓ | ✓ |

Read-only screens hide write actions entirely (no disabled dead buttons).

## 8. Access test cases (added to the test plan)

| ID | Case | Expected |
|---|---|---|
| AC-01 | Executive calls each Group F endpoint | 403 every time, audited |
| AC-02 | Executive calls each Group E endpoint | allowed |
| AC-03 | Standard employee reads a project they are not a member of | 404 (existence not revealed) |
| AC-04 | Standard employee updates a task assigned to someone else | 403 |
| AC-05 | Growth Partner reads another client's project, invoice, payment proof, document or file | 404 (tested: PortalIsolationFlowTest) |
| AC-06 | Growth Partner reads internal comments, unshared files, hidden tasks, drafts or voided payments | absent / 404 (tested: PortalIsolationFlowTest) |
| AC-07 | Founder grants a Founder-only permission to an employee | 422, and DB trigger refuses a direct insert |
| AC-08 | Second Founder insert | DB refuses |
| AC-09 | Founder revokes Executive level while Ali is signed in | Ali's next request is refused within 60 s at most (cache eviction makes it immediate) |
| AC-10 | `EXECUTIVE_ACCOUNT_EMAIL` changed to another address after setup | No access change for anyone |
| AC-11 | Login before email verification | refused with "verify your email" |
| AC-12 | Reusing a consumed or expired setup link | refused |
| AC-13 | Founder initial password variable changed after bootstrap | ignored |
| AC-14 | Every endpoint × every profile matrix | matches §2 |

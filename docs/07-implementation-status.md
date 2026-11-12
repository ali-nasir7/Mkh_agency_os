# 07 - Implementation Status

Updated 8 November 2026, 02:10 PKT. Per-requirement status is in docs/04 (301 rows: 230 built, 93 tested by an automated test, 11 superseded).

## Summary

Maven Central was opened on 7 Nov 2026 (21:10 PKT). Since then the backend has been **compiled, tested and run with the real Spring Boot 4.1.1 dependencies** against PostgreSQL 16:

- `mvn verify`: **BUILD SUCCESS, 44 tests** (25 unit/architecture, 19 integration on PostgreSQL).
- The real jar started on PostgreSQL, sent mail over SMTP, and passed a **live API and security suite: 99 / 99**. That suite covers 700 endpoint × profile calls through the real Spring Security chain.
- The production frontend build, in real Chrome against that live backend, passed **38 / 38 end-to-end checks** for all four profiles (12 of them for the new landing entry point, 8 Nov). Sign-in used OTPs taken from real emails.
- The server logged **0 errors** during the final live run.
- Verification found and fixed **11 real defects** that the earlier offline checks could not see (listed below).

**Still blocked: the Docker production dry run.** `docker compose config` passes and the Docker daemon runs here, but pulling base images is refused: `registry-1.docker.io` answers **403 Forbidden** through the workspace proxy (rechecked 22:05 PKT). As a stand-in, the same jar was run on the host in production mode with production settings.

## MKH Portal landing page as the official entry point (8 Nov 2026)

The owner's Next.js project (`MKH_Portal_Next.js_project.zip`, 15 files: Next 14.2.18, React 18, three.js, framer-motion) is now the entry point of MKH Agency OS: `/` is the landing page and `/login` its portal login.

**How it was integrated.**
- **Ported into the existing React 19 + Vite app, not run as a second Next.js app.** A second frontend would have meant a second router, a second session layer and a duplicate login, which the brief rules out.
- **Kept unchanged:**
  - markup and copy
  - class names and CSS values
  - framer-motion timings
  - the three.js scene
  - the white logo from the ZIP
- **Changed only where the platform differs:**
  - Next `Link` and `Image` became the router's `Link` and a plain `img`.
  - `next/font/google` became the same Anton and Inter families, already self-hosted through @fontsource (no request to Google).
  - The CSS is scoped under `.mkh-landing` so it cannot reach the light dashboards; keyframe names carry a prefix.
  - Four browser defaults that the app's base stylesheet resets were restored inside the landing scope: line height, heading weight, inline images and font size.

**Files added:**
- `frontend/src/features/landing/LandingPage.tsx` (from `app/page.jsx` + `components/Nav.jsx`)
- `frontend/src/features/landing/Sections.tsx` (from `components/Sections.jsx`)
- `frontend/src/features/landing/Scene3D.tsx` (from `components/Scene3D.jsx`, types only)
- `frontend/src/features/landing/PortalLoginPage.tsx` (from `app/login/page.jsx`)
- `frontend/src/features/landing/doors.ts`
- `frontend/src/features/landing/landing.css` (from `app/globals.css`)
- `frontend/public/brand/portal-logo-white.png`

**Dependencies added:** `three` 0.169.0 (same as the ZIP) and `@types/three` 0.169.0. `framer-motion` is 14.10.1 instead of 11.11.17, because 11 does not support React 19; the API used is identical.

**Not integrated, on purpose:**
- `components/Dashboards.jsx` and `app/app/[role]` (front-end demo dashboards with sample data). The real dashboards replace them, and `/app` and `/app/:role` now open the signed-in user's real dashboard.
- `lib/data.js`, including the hard-coded demo accounts (`admin@mkh.com` / `admin123` and two others) and the "Demo access" chips. The design's login card now calls the real API.
- `public/logo-black.png`, which the landing page does not use.

**Sign-in.**
- All three doors use the existing `POST /api/v1/auth/login`, the emailed one-time code and the email-verification step. Session handling is unchanged: an access token in memory and the HttpOnly refresh cookie.
- After sign-in the user goes to the page they asked for, or to their own dashboard: Founder, Executive and Standard employee to `/dashboard`, Growth Partner to `/portal`.
- The door only preselects the tab; the server profile decides (A-35).
- "Forgot your password?" links to the existing reset flow.
- Sign-out returns to the landing page.

**Replaced and removed:**
- `features/auth/LoginPage.tsx` (old sign-in screen), deleted after the new login passed its tests.
- `RedirectIfAuthenticated` guard (the login card now handles the signed-in case).
- The old `/` index redirect (now `/app`).
- The set-password, reset and invitation screens are unchanged (they still use the existing `AuthLayout`).

**Verified (actual results):**

| Check | Result |
|---|---|
| Pixel comparison with the owner's original (reference build with the same fonts, animations and WebGL frozen in both), 1366×900 and 390×844 | Landing: **0.011 %** (desktop) and **0.026 %** (mobile) differing pixels, identical page height (5,305 px / 7,718 px). Login card: same card; it differs only where the demo block was removed and "Forgot your password?" was added, so the centred card moves up (5.1 % desktop / 2.4 % mobile of the page). The original page is 14 px wider than the window (the marquee overflows sideways); the port is not. |
| `npm run lint`, `tsc -b`, `vitest` | 0 errors; **39 / 39** tests (8 new: landing, door preselection, signed-in nav, invalid credentials, `/app/:role`, signed-in `/login`, wrong door, sign-out) |
| `npm run build` | Landing 49 KB gz and 3D scene 127 KB gz are separate lazy chunks; the app bundle is unchanged |
| `tools/live/run-all.sh` (real jar, PostgreSQL, SMTP, Chrome) | API **99 / 99**; browser **38 / 38** (12 new entry-point checks: landing with the 3D scene and no console errors; each door → preselected tab → real sign-in with emailed code → `/dashboard` or `/portal`; sign-out → landing, session ended, protected page needs sign-in again; invalid credentials; deep link restored after sign-in; Growth Partner through the Admin door → portal with notice and staff pages refused; `/app/admin` as Employee → own dashboard; signed-in `/login` → dashboard); server errors **0** |
| `frontend/e2e/smoke.py` (route smoke, 4 profiles) | 108 page loads, 0 with errors |

**Defects found while integrating (fixed):**
- The old "already signed in" guard on `/login` redirected before the login finished. That dropped the requested page and the wrong-door notice; found by the live browser test, not by jsdom.
- The app's base styles changed the landing's line height and heading weight; found by the pixel comparison.

**For the owner to review:**
- The landing copy is unchanged although parts describe things V1 does not do (A-36): payroll and payslips, hours, proposal approval by Growth Partners, weekly reports, plus the marketing figures.
- The FAQ says the portal "lives on its own domain"; that is a deployment decision still open.
- npm reports a published security advisory for `next@14.2.18`, the version in the ZIP. The port does not ship Next.js.
- Docker and deployment are paused on the owner's instruction (8 Nov).

## Commands and actual results (final run, 7 Nov 2026)

| Command | Result (copied from output) |
|---|---|
| `curl https://repo.maven.apache.org/maven2/` | `200` (was 403 before 21:10) |
| `cd backend && IT_DB_URL=… IT_FLOW_DB_URL=… mvn -B verify` | `Tests run: 25, Failures: 0, Errors: 0` (surefire) · `Tests run: 19, Failures: 0, Errors: 0` (failsafe) · `BUILD SUCCESS` |
| …within it: `ModularityTest` | Spring Modulith `ApplicationModules.verify()` passes (after exposing `billing.domain` as a named interface) |
| …`ApplicationBootIT` | whole app boots on PostgreSQL: Flyway 12/12, health UP, protected API 401, forged JWT 401, Executive invitation created from config |
| …`QuoteToCashFlowIT` | 10 / 10 (real `JdbcClient`, Flyway-migrated DB, every PKR figure hand-checked) |
| …`PortalIsolationFlowIT` | 8 / 8 (two clients' portal accounts; every cross-client read refused) |
| `tools/live/run-all.sh` → backend log | `Started AgencyOsApplication in 13.2 seconds` · Flyway `1…12 success` · `server errors logged: 0` |
| `tools/live/live_api_test.py` | `99 / 99 live API checks passed` |
| …access matrix | `unauthenticated requests refused with 401 on all 175 non-public endpoints` · `access matrix: 700 endpoint x profile calls, 258 correct refusals, no wrong grants or refusals` |
| `tools/live/e2e_live.py` (Chrome, Vite preview proxying to the live API) | `38 / 38 live browser checks passed` (rerun 8 Nov with the landing entry point) |
| `infra/scripts/verify-db.sh` | 26 PASS, `ALL DATABASE CONSTRAINT TESTS PASSED` |
| `tools/sql-check/check.py` | `380 statements checked, 0 failed` |
| `tools/pdf-fidelity/verify.sh` | 0.170 % / 0.145 % / 0.172 % pixel difference (limit 1 %), `PASS` |
| `npm run lint`, `tsc -b`, `vitest`, `build` | 0 / 0 / `31 passed` / built |
| `docker compose -f infra/docker-compose.prod.yml --env-file <generated> config` | valid (exit 0) |
| `docker compose … build` | **blocked:** `failed to resolve source metadata for docker.io/library/eclipse-temurin:25-jre … Head "https://registry-1.docker.io/v2/…": Forbidden` |

### What the live API suite proves (99 checks, real HTTP)
- **Authentication:**
  - Founder bootstrap requires email verification; the link is single-use.
  - The OTP comes by email on every Founder sign-in.
  - A wrong password gets 401.
  - **The server blocks the API until the initial password is changed** (403 `PASSWORD_CHANGE_REQUIRED`).
  - Weak passwords are refused.
  - Token refresh needs the cookie plus the CSRF header; logout revokes the refresh session.
  - Repeated failed sign-ins are throttled or locked.
  - Ali accepts his setup link and signs in with an OTP.
- **Permission counts:** Founder 36, Ali (Executive) 30 (83%), Standard employee 6, Growth Partner 4 (portal plus self-service).
- **Ali's financial operations:**
  - **Allowed:** issue invoices, record and void payments, upload proofs, record expenses, invite Standard employees, upload employee attachments, read and export the audit log.
  - **Refused (Founder-only):** bank accounts, approving expenses, access levels, permission grants, inviting someone at Executive level.
  - The Founder cannot grant a Founder-only permission (422).
- **Access matrix:** all 175 protected endpoints × 4 profiles, plus anonymous calls.
- **Portal isolation** (24 checks):
  - every cross-client project, file, invoice, PDF, payment proof and document answers 404
  - drafts, voided payments, internal comments, unshared files and hidden tasks are absent
  - a client message notifies the project manager
  - suspending an account takes effect on its existing token
- **Security:**
  - CSP, `X-Frame-Options: DENY`, `nosniff` and `no-referrer` headers are set.
  - Tampered and `alg=none` JWTs are refused.
  - The JWT carries no permissions or email.
  - CORS allows only the configured origin.
  - The refresh cookie is HttpOnly, SameSite=Strict and limited to `/api/v1`.
  - Executables are refused on upload; SQL-shaped input is treated as text.
  - **No passwords, JWTs or OTP codes appear in the application log, the audit log or the stored email history.**

### What the browser E2E proves (26 checks, no mocks)
- **All four profiles:**
  - sign in through the login form with the emailed OTP
  - open every screen of their role from the live API with **no API errors and no console errors**: Founder 24 screens, Ali 22, Employee 9, Growth Partner 9
  - are refused screens outside their role
- **UI actions saved to the database:**
  - lead created and moved on the lead board
  - task moved on the task board
  - client document uploaded and shared
  - employee attachment uploaded (the no-CNIC/IBAN notice is shown)
  - audit log listing
  - portal: internal task and comment hidden, message sent, invoice PDF downloaded, another client's project not shown

### Production-mode run (instead of Docker)
The same jar was run with `APP_ENV=prod` and the generated production settings:
- An unsafe setting is **refused at startup** (`APP_MAIL_CAPTURE_SECRETS must be false in production.`).
- A valid configuration starts in 13.3 s with health `UP`.
- OpenAPI, Swagger and `/actuator/env` answer 401.
- Cookies are issued `Secure; HttpOnly; SameSite=Strict`.

## Defects found by the real build and live tests (all fixed and retested)

| # | Defect | Found by | Fix |
|---|---|---|---|
| 1 | `DocumentRenderer` was never a Spring bean: **the app could not start** | first boot | `config/DocumentsConfig` registers it |
| 2 | Email templates used plain Thymeleaf, which needs OGNL (not shipped): **startup crashed** sending the Executive invitation | first boot | `SpringTemplateEngine` (SpEL) |
| 3 | "Must change password" was enforced only in the browser | reading the live flow | JWT claim plus server filter: 403 `PASSWORD_CHANGE_REQUIRED` everywhere except `/me` and the password change |
| 4 | **Privilege escalation:** the Executive could invite a new employee directly at Executive level | live access tests | Executive-level invites require `ACCESS_MANAGE` (Founder) |
| 5 | Invoice and expense **CSV exports failed with 500** (audit insert inside a read-only transaction) | live matrix | export transactions are no longer read-only |
| 6 | Wrong content type, missing upload part or missing parameter returned **500** | live matrix | mapped to 415 / 400 problem details |
| 7 | `@PreAuthorize` ran after body parsing and validation, so refused callers got 400/422 instead of 403 | live matrix | `EarlyAuthorization` interceptor applies the declared permission before the body is read (method security still runs too) |
| 8 | Jackson 3 refused requests that omit a primitive value (`version`, booleans) | live API | `FAIL_ON_NULL_FOR_PRIMITIVES: false` (Jackson 2 behaviour the code was written for) |
| 9 | Growth Partners could read staff reference lists (lead sources, currencies) | live matrix | both endpoints require `WORK_VIEW_OWN` |
| 10 | Health went **DOWN** when the SMTP server was unreachable (Docker would restart the app) | `ApplicationBootIT` | mail health indicator off; delivery is monitored in Settings → Email delivery |
| 11 | Module boundary: quotations used billing's calculator package without it being exposed | Spring Modulith verify | `billing.domain` declared a named interface |

Smaller fixes:
- Password errors on the change form are now reported on `newPassword`.
- Message buttons say "Send message" / "Send to client" instead of "Save".
- Deprecated HTTP status names were replaced.

## Retired

`tools/offline-java-check` (the compile-only Spring stand-ins and the emulated `JdbcClient`) was deleted. The flow tests moved into `backend/src/test` and now run inside `mvn verify` on real Spring. The SQL checker and the database rule tests remain, because they run on real PostgreSQL.

## Still blocked

| Item | Status | What unblocks it |
|---|---|---|
| Docker image build and `docker compose up` production dry run (paused by the owner on 8 Nov; deployment handled separately later) | `registry-1.docker.io` 403 on CONNECT (22:05 PKT) | Allow `registry-1.docker.io`, `auth.docker.io` and `production.cloudflare.docker.com` (allowing "docker.com" or "hub.docker.com" alone is not enough), or push to GitHub, where the CI `backend` and `live` jobs build on GitHub's runners |
| Caddy (HTTPS, headers at the edge) | depends on the Docker image | same |
| CI on GitHub | workflow rewritten (real `mvn verify` with integration tests, plus a `live` job) but **never executed on GitHub**: no GitHub account is linked | link GitHub or push the repository |

## Pending inputs (not invented)
- The rest of the master prompt after §14 (P-02).
- The official white logo. The current one was derived from the black master; it is not claimed to be an exact brand reproduction.
- Assumptions A-17 … A-34 (docs/00 §6) are followed by the code but **not approved**.

## Known limitations
- Retainer-draft and renewal reminders go to the Founder only (A-34).
- `npm audit`: moderate advisories in ESLint's dev-only dependency tree, not shipped.
- The live suite runs on the local SMTP sink, not Gmail. Real Gmail delivery needs the production app password.

#!/usr/bin/env python3
"""
Render smoke test: opens every screen in Chrome for each profile (Founder, Executive, Standard
employee, Growth Partner) and fails on any uncaught error, React error boundary, or console error.

The API is answered by Playwright route interception with empty lists and small fixtures, so this
checks that screens render and navigation/permission gating behave. It does NOT replace the
end-to-end run against the real backend (blocked while Maven Central is unreachable; see docs/07).

Usage: npm run build && npx vite preview --port 4173 &  python3 e2e/smoke.py http://localhost:4173
"""
import json, re, sys
from playwright.sync_api import sync_playwright

BASE = sys.argv[1] if len(sys.argv) > 1 else 'http://localhost:4173'
# Mirrors V12 (docs/05): F = Founder-only, E = Founder + Executive, S = every employee, G = client portal.
F = ["OWNERSHIP_MANAGE","SECURITY_CONFIG_MANAGE","ACCESS_MANAGE","SESSION_MANAGE_ALL","BANK_ACCOUNT_MANAGE","EXPENSE_APPROVE"]
E = ["EMPLOYEE_ACCOUNT_MANAGE","AUDIT_LOG_VIEW","COMPANY_SETTINGS_MANAGE","INVOICE_MANAGE","PAYMENT_MANAGE","CREDIT_NOTE_MANAGE","RETAINER_MANAGE",
  "QUOTATION_CONVERT","EXPENSE_MANAGE","PROJECT_MANAGE_ALL","TASK_MANAGE_ALL","EMPLOYEE_VIEW_ALL","EMPLOYEE_ASSIGNMENT_MANAGE","GROWTH_PARTNER_MANAGE",
  "LEAD_MANAGE_ALL","CLIENT_MANAGE","CATALOG_MANAGE","QUOTATION_MANAGE","FINANCE_VIEW","FINANCE_REPORT_VIEW","ADMIN_DASHBOARD_VIEW","REFERENCE_DATA_MANAGE",
  "EMAIL_DELIVERY_MANAGE","GLOBAL_SEARCH_ALL"]
S = ["WORK_VIEW_OWN","TASK_UPDATE_OWN","PROJECT_CONTRIBUTE","LEAD_WORK_ASSIGNED","CLIENT_VIEW_RELATED","SELF_SERVICE"]
G = ["PORTAL_PROJECT_VIEW","PORTAL_BILLING_VIEW","PORTAL_MESSAGE"]
PROFILES = {
  'FOUNDER': F + E + S,
  'EMPLOYEE_EXECUTIVE': E + S,
  'EMPLOYEE_STANDARD': S,
  'GROWTH_PARTNER': G + ["SELF_SERVICE"],
}
ID = '00000000-0000-7000-8000-000000000001'
PAGE = {"items": [], "page": 0, "size": 25, "totalItems": 0, "totalPages": 0}
SUMMARY = {"from":"2026-11-01","to":"2026-11-30","invoicedPkr":684600,"creditNotesPkr":5600,"netInvoicedPkr":679000,"collectedPkr":566025,"expensesPkr":10000,
  "netCashPkr":556025,"netAccrualPkr":669000,"outstandingPkr":112000,"overduePkr":0,"overdueCount":0,"retainerRunRatePkr":117600,"exchangeDifferencePkr":-975,
  "byType":[{"invoiceType":"ONE_TIME","invoicedPkr":567000,"collectedPkr":566025}]}
MONTHS = [{"month": f"2026-{m:02d}", "invoicedPkr": m*1000, "collectedPkr": m*900, "expensesPkr": m*100} for m in range(1, 13)]

def fixture(path, query):
    if path == '/auth/refresh': return {"accessToken": "smoke"}
    if path.startswith('/dashboards/admin'):
        return {"totalLeads":12,"newLeadsThisMonth":3,"activeProjects":4,"completedProjectsThisMonth":1,"activeClients":6,"delayedProjects":1,"overdueTasks":2,
          "financeThisMonth":SUMMARY,"monthlyRevenue":MONTHS,"leadFunnel":[{"key":"NEW","count":4},{"key":"WON","count":2}],"projectStatus":[{"key":"ACTIVE","count":4}],
          "revenueByService":[{"id":None,"name":"Web development","invoicedPkr":500000,"collectedPkr":400000,"outstandingPkr":100000}],"leadSources":[{"key":"Referral","count":5}],
          "employeeWorkload":[{"userId":ID,"name":"Ali Nasir","openTasks":5,"overdueTasks":1,"activeProjects":2}],
          "activePortalAccounts":2}
    if path.startswith('/dashboards/me'): return {"openTasks":0,"overdueTasks":0,"dueThisWeek":0,"projects":[],"tasks":[],"upcoming":[],"overdue":[],"recentActivity":[]}
    # client portal fixtures (scoping itself is tested against PostgreSQL in PortalIsolationFlowTest)
    if path == '/portal/dashboard':
        return {"activeProjects":1,"completedProjects":0,"openInvoices":1,"overdueInvoices":0,"outstanding":[{"currency":"PKR","balanceDue":600,"invoices":1}],
          "upcomingMilestones":[{"projectId":ID,"projectName":"Website","milestone":"Launch","dueDate":"2026-11-30"}],
          "recentMessages":[{"projectId":ID,"projectName":"Website","author":"Project Lead","fromClient":False,"body":"Hello","createdAt":"2026-11-07T08:00:00Z"}]}
    if path == '/portal/account':
        return {"fullName":"Alpha Contact","email":"a@alpha.test","phone":None,"partnerCode":"GP-0001","lastLoginAt":None,"memberSince":"2026-11-01T00:00:00Z",
          "client":{"clientCode":"CL-0001","name":"Sara","company":"Alpha Foods","email":None,"phone":None,"addressLine1":None,"addressLine2":None,"city":"Karachi",
            "country":"Pakistan","postalCode":None,"taxLabel":None,"taxNumber":None,"defaultCurrency":"PKR"}}
    if path in ('/portal/projects','/portal/invoices','/portal/payments','/portal/documents'): return []
    if path == '/audit': return PAGE
    if path == '/audit/facets': return {"actions":["INVOICE_ISSUED"],"entityTypes":["invoice"]}
    if path == '/tasks/board': return [{"status":s,"total":0,"tasks":[]} for s in ("TODO","IN_PROGRESS","IN_REVIEW","BLOCKED","DONE")]
    if path == '/reports/finance/summary': return SUMMARY
    if path == '/reports/finance/monthly': return MONTHS
    if path.startswith('/reports/finance/'): return []
    if path == '/me/notifications': return {"items": [], "unread": 0}
    if path == '/settings/company':
        return {"legalName":"MKH Digital Solution (SMC-Private) Limited","displayName":"MKH Digital Solution","addressLine1":None,"addressLine2":None,"city":"Karachi","country":"Pakistan",
          "email":None,"phone":None,"website":"mkhdigitalsolution.com","founderDisplayName":"Mohammad Kashan Hamid","founderTitle":"Founder","defaultTaxRate":0,
          "quotationValidityDays":30,"invoiceDueDays":7,"retainerDraftLeadDays":5,"version":1}
    if path == '/email-deliveries/summary': return {"pending":0,"failedRetrying":0,"dead":0,"mailEnabled":False}
    if path == '/leads/board': return [{"status":s,"count":0,"leads":[]} for s in ("NEW","CONTACTED","QUALIFIED","PROPOSAL_SENT","NEGOTIATION","WON","LOST")]
    if re.fullmatch(r'/(leads|clients|projects|tasks|quotations|invoices|retainers|expenses|employees|growth-partners|email-deliveries)', path): return PAGE
    if path.endswith('/options') or path.startswith('/settings/') or path.startswith('/catalog/') or path == '/employees/grantable-permissions' or path == '/search':
        return []
    return None

def run():
    failures = []
    routes = ['/dashboard','/leads','/leads/board','/leads/import','/clients','/projects','/tasks','/tasks/board','/sales/quotations','/sales/quotations/new',
              '/billing/invoices','/billing/invoices/new','/billing/retainers','/finance/expenses','/finance/reports','/team/employees','/team/growth-partners',
              '/catalog','/settings','/audit','/account','/portal','/portal/projects','/portal/documents','/portal/invoices','/portal/payments','/portal/account']
    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path='/usr/bin/google-chrome', args=['--no-sandbox'])
        for profile, perms in PROFILES.items():
            ctx = browser.new_context(viewport={'width': 1366, 'height': 900})
            page = ctx.new_page()
            errors = []
            page.on('pageerror', lambda e: errors.append(f'pageerror: {e}'))
            page.on('console', lambda m: errors.append(f'console: {m.text}') if m.type == 'error' and 'Failed to load resource' not in m.text else None)
            def handle(route, request, perms=perms, profile=profile):
                url = request.url
                path = url.split('/api/v1', 1)[1].split('?', 1)[0]
                if path == '/me':
                    return route.fulfill(json={"id": ID, "email": "x@mkh.test", "fullName": f"Smoke {profile}", "profile": profile, "designation": None, "permissions": perms, "mustChangePassword": False})
                body = fixture(path, url)
                if body is None:
                    return route.fulfill(status=404, json={"title": "Not found", "status": 404, "code": "NOT_FOUND", "detail": "Not found in smoke fixtures"})
                return route.fulfill(json=body)
            page.route('**/api/v1/**', handle)
            nav = []
            for r in routes:
                errors.clear()
                page.goto(BASE + r, wait_until='networkidle')
                page.wait_for_timeout(250)
                text = page.inner_text('body')
                if 'Something went wrong' in text and 'boundary' in text.lower(): errors.append('error boundary shown')
                if errors: failures.append((profile, r, list(errors)))
            nav = page.eval_on_selector_all('nav[aria-label="Main"] a', 'els => els.map(e => e.textContent.trim())')
            print(f'{profile:20s} navigation: {", ".join(nav)}')
            if profile == 'FOUNDER':
                page.goto(BASE + '/dashboard', wait_until='networkidle'); page.wait_for_timeout(600)
                page.screenshot(path='e2e/founder-dashboard.png', full_page=True)
                page.goto(BASE + '/sales/quotations/new', wait_until='networkidle'); page.wait_for_timeout(300)
                page.screenshot(path='e2e/quotation-editor.png', full_page=True)
            ctx.close()
        browser.close()
    for f in failures: print('FAIL', f)
    print(f'{len(routes) * len(PROFILES)} page loads, {len(failures)} with errors')
    sys.exit(1 if failures else 0)

run()

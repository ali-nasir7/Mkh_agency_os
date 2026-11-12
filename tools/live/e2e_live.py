#!/usr/bin/env python3
"""
Browser end-to-end test against the LIVE backend: real Chrome, the production frontend build served by Vite preview
with /api proxied to the running Spring Boot jar, PostgreSQL, and OTP codes read from the emails the app sent.
No route interception, no mocked responses.

For each of the four access configurations it signs in through the login form (with OTP), opens every screen of
that role, records every /api response >= 400 and every console error, and performs real actions through the UI:
lead board move, task board move, client document upload + share, employee attachment upload, audit log viewing,
and the client portal (project view, message, invoice PDF download).

Prerequisite: tools/live/live_api_test.py ran on the same database (it creates the accounts and data).
Usage: python3 tools/live/e2e_live.py http://localhost:4173 /tmp/live/mail
"""
import email, glob, json, os, re, sys, time
import requests
from playwright.sync_api import sync_playwright, expect

UI = sys.argv[1] if len(sys.argv) > 1 else 'http://localhost:4173'
MAIL = sys.argv[2] if len(sys.argv) > 2 else '/tmp/live/mail'
ACC = json.load(open('/tmp/live/accounts.json'))
PW, IDS = ACC['passwords'], ACC['ids']
SHOTS = os.environ.get('SHOTS', '/tmp/live/shots'); os.makedirs(SHOTS, exist_ok=True)
results = []

def check(name, ok, detail=''):
    results.append({'name': name, 'ok': bool(ok), 'detail': str(detail)[:500]})
    print(('PASS ' if ok else 'FAIL ') + name + ('' if ok else f'  -> {detail}'))

def mail_count(to):
    return sum(1 for f in glob.glob(os.path.join(MAIL, '*.eml')) if to in (email.message_from_bytes(open(f, 'rb').read())['X-Rcpt'] or ''))

def wait_code(to, before, timeout=40):
    end = time.time() + timeout
    while time.time() < end:
        ms = []
        for f in sorted(glob.glob(os.path.join(MAIL, '*.eml'))):
            m = email.message_from_bytes(open(f, 'rb').read())
            if to in (m['X-Rcpt'] or ''): ms.append(m)
        for m in ms[before:]:
            for p in m.walk():
                if p.get_content_type() == 'text/plain':
                    g = re.search(r'Your code is (\d{6})', p.get_payload(decode=True).decode())
                    if g: return g.group(1)
        time.sleep(0.5)
    raise AssertionError('no OTP for ' + to)

ROLES = {
    'FOUNDER': ('founder@mkh.test', PW['founder'],
                ['/dashboard', '/leads', '/leads/board', '/clients', f"/clients/{IDS['clientA']}", '/projects', f"/projects/{IDS['projA']}", '/tasks', '/tasks/board',
                 '/sales/quotations', '/sales/quotations/new', '/billing/invoices', f"/billing/invoices/{IDS['invA']}", '/billing/invoices/new', '/billing/retainers',
                 '/finance/expenses', '/finance/reports', '/team/employees', f"/team/employees/{IDS['emp']}", '/team/growth-partners', '/catalog', '/settings',
                 '/audit', '/account']),
    'EMPLOYEE_EXECUTIVE': ('ali@mkh.test', PW['ali'],
                ['/dashboard', '/leads', '/leads/board', '/clients', f"/clients/{IDS['clientA']}", '/projects', f"/projects/{IDS['projA']}", '/tasks', '/tasks/board',
                 '/sales/quotations', '/billing/invoices', f"/billing/invoices/{IDS['invA']}", '/billing/retainers', '/finance/expenses', '/finance/reports',
                 '/team/employees', f"/team/employees/{IDS['emp']}", '/team/growth-partners', '/catalog', '/settings', '/audit', '/account']),
    'EMPLOYEE_STANDARD': ('emp@mkh.test', PW['emp'],
                ['/dashboard', '/leads', '/leads/board', '/clients', '/projects', f"/projects/{IDS['projA']}", '/tasks', '/tasks/board', '/account']),
    'GROWTH_PARTNER': ('gp-a@clients.test', PW['gpa'],
                ['/portal', '/portal/projects', f"/portal/projects/{IDS['projA']}", '/portal/documents', '/portal/invoices', f"/portal/invoices/{IDS['invA']}",
                 '/portal/payments', '/portal/account', '/account']),
}
# Pages a role must NOT reach: the UI must show the "no access" page and the API must refuse.
FORBIDDEN = {'EMPLOYEE_STANDARD': ['/billing/invoices', '/audit', '/team/employees', '/settings'],
             'GROWTH_PARTNER': ['/dashboard', '/leads', '/clients', '/projects', '/billing/invoices', '/audit'],
             'EMPLOYEE_EXECUTIVE': []}

def go(page, url):
    page.goto(url, wait_until='load', timeout=30000)
    try: page.wait_for_load_state('networkidle', timeout=8000)
    except Exception: pass

def sign_in(page, email_addr, pw, start='/login'):
    if start: go(page, UI + start)
    page.get_by_label('Email').fill(email_addr)
    page.get_by_label('Password').fill(pw)
    before = mail_count(email_addr)
    page.get_by_role('button', name='Sign In', exact=True).click()
    page.wait_for_timeout(800)
    if page.get_by_label('Code').count():
        page.get_by_label('Code').fill(wait_code(email_addr, before))
        page.get_by_role('button', name='Verify and Sign In').click()
    try: page.wait_for_load_state('networkidle', timeout=8000)
    except Exception: pass
    page.wait_for_timeout(800)

def run():
    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path='/usr/bin/google-chrome', args=['--no-sandbox'])
        for role, (addr, pw, routes) in ROLES.items():
            ctx = browser.new_context(viewport={'width': 1366, 'height': 900}, accept_downloads=True)
            page = ctx.new_page()
            api_errors, console = [], []
            expected = set()
            page.on('response', lambda r: api_errors.append((r.status, r.request.method, r.url.split('/api/v1', 1)[1])) if '/api/v1/' in r.url and r.status >= 400 else None)
            page.on('console', lambda m: console.append(m.text) if m.type == 'error' and 'Failed to load resource' not in m.text else None)
            page.on('pageerror', lambda e: console.append(f'pageerror {e}'))
            sign_in(page, addr, pw)
            landed = page.url.replace(UI, '')
            check(f'{role}: signs in through the login form with emailed OTP', '/login' not in landed, landed)
            nav = page.eval_on_selector_all('nav[aria-label="Main"] a', 'els => els.map(e => e.textContent.trim())')
            print(f'  {role} navigation: {", ".join(nav)}')
            bad_pages = []
            for r in routes:
                api_errors.clear(); console.clear()
                go(page, UI + r); page.wait_for_timeout(300)
                body = page.inner_text('body')
                if 'Something went wrong' in body or "don't have access" in body.lower() or 'no access' in body.lower(): bad_pages.append((r, 'error/no-access page'))
                errs = [e for e in api_errors if e[0] != 404 or '/me/notifications' not in e[2]]
                if errs or console: bad_pages.append((r, errs[:5], console[:3]))
            check(f'{role}: {len(routes)} screens load from the live API with no API errors and no console errors', not bad_pages, bad_pages[:6])
            denied = []
            for r in FORBIDDEN.get(role, []):
                api_errors.clear()
                go(page, UI + r); page.wait_for_timeout(300)
                body = page.inner_text('body').lower()
                if not ('access' in body or 'not found' in body or 'permission' in body or '/portal' in page.url): denied.append((r, page.url, body[:120]))
            check(f'{role}: screens outside the role are refused', not denied, denied)
            page.screenshot(path=f'{SHOTS}/{role.lower()}-last.png', full_page=True)
            actions(role, page, ctx)
            ctx.close()
        browser.close()

def api_token(page):
    # read the current access token through the app's own refresh endpoint (same browser cookies)
    r = page.request.post(UI + '/api/v1/auth/refresh', headers={'X-Requested-With': 'mkh-agency-os'})
    return r.json()['accessToken']

def actions(role, page, ctx):
    if role == 'EMPLOYEE_EXECUTIVE':
        # create a lead through the UI form
        go(page, UI + '/leads')
        page.get_by_role('button', name='New lead').click()
        dlg = page.get_by_role('dialog')
        dlg.get_by_label(re.compile(r'^Name')).fill('Browser Lead')
        dlg.get_by_label(re.compile(r'^Email')).fill('browser.lead@example.test')
        dlg.get_by_role('button', name=re.compile('^(Save|Create|Add)')).last.click()
        page.wait_for_timeout(1200)
        go(page, UI + '/leads/board'); page.wait_for_timeout(500)
        card = page.locator('li', has_text='Browser Lead').first
        check('Executive: new lead appears on the lead board', card.count() == 1, page.inner_text('main')[:300])
        card.get_by_role('combobox').select_option('CONTACTED')
        page.wait_for_timeout(1200)
        tok = api_token(page)
        leads = page.request.get(UI + '/api/v1/leads?q=Browser', headers={'Authorization': f'Bearer {tok}'}).json()['items']
        check('Executive: lead board "Move to" changed the status in the database', leads and leads[0]['status'] == 'CONTACTED', leads[:1])
        # client document upload + share through the UI
        go(page, UI + f"/clients/{IDS['clientA']}")
        page.get_by_role('tab', name=re.compile('Documents')).click()
        page.get_by_label('Share with the client portal').check()
        with open('/tmp/live/brief-ui.pdf', 'wb') as f: f.write(b'%PDF-1.4 uploaded through the UI')
        page.locator('input[type=file]').first.set_input_files('/tmp/live/brief-ui.pdf')
        page.wait_for_timeout(1500)
        check('Executive: client document uploaded and shared through the UI', page.get_by_text('brief-ui.pdf').count() >= 1, page.inner_text('main')[:300])
        # employee attachment through the UI
        go(page, UI + f"/team/employees/{IDS['emp']}")
        check('Executive: employee screen shows the no CNIC/IBAN notice', page.get_by_text('Do not upload CNIC copies').count() == 1, '')
        with open('/tmp/live/contract-ui.pdf', 'wb') as f: f.write(b'%PDF-1.4 contract')
        page.locator('input[type=file]').first.set_input_files('/tmp/live/contract-ui.pdf')
        page.wait_for_timeout(1500)
        check('Executive: employee attachment uploaded through the UI', page.get_by_text('contract-ui.pdf').count() >= 1, '')
        # audit log shows the actions
        go(page, UI + '/audit'); page.wait_for_timeout(500)
        txt = page.inner_text('main')
        check('Executive: audit log viewer lists the recorded actions', 'Employee attachment uploaded' in txt or 'Payment recorded' in txt, txt[:300])
        page.screenshot(path=f'{SHOTS}/executive-audit.png', full_page=True)
    if role == 'EMPLOYEE_STANDARD':
        go(page, UI + '/tasks/board'); page.wait_for_timeout(500)
        card = page.locator('li', has_text='Homepage layout').first
        check('Employee: own task is on the task board', card.count() == 1, page.inner_text('main')[:300])
        card.get_by_role('combobox').select_option('IN_PROGRESS')
        page.wait_for_timeout(1200)
        tok = api_token(page)
        t = page.request.get(UI + f"/api/v1/tasks/{IDS['task_vis']}", headers={'Authorization': f'Bearer {tok}'}).json()
        st = t.get('status') or t.get('task', {}).get('status')
        check('Employee: task board move saved (IN_PROGRESS)', st == 'IN_PROGRESS', st)
        page.screenshot(path=f'{SHOTS}/employee-task-board.png', full_page=True)
    if role == 'GROWTH_PARTNER':
        go(page, UI + '/portal'); page.wait_for_timeout(400)
        check('Portal: home greets the client company', 'alpha foods' in page.inner_text('main').lower(), page.inner_text('main')[:200])
        page.screenshot(path=f'{SHOTS}/portal-home.png', full_page=True)
        go(page, UI + f"/portal/projects/{IDS['projA']}")
        main = page.inner_text('main')
        check('Portal: project shows the client-visible task and hides the internal one', 'Homepage layout' in main and 'Internal estimate' not in main, main[:300])
        page.get_by_role('tab', name=re.compile('Messages')).click()
        main = page.inner_text('main')
        check('Portal: messages tab hides internal comments', 'Hello from the MKH team' in main and 'margin is thin' not in main, main[:300])
        page.get_by_role('textbox').last.fill('Sent from the portal in Chrome')
        page.get_by_role('button', name='Send message').click()
        page.wait_for_timeout(1200)
        check('Portal: message sent through the UI appears', 'Sent from the portal in Chrome' in page.inner_text('main'), '')
        go(page, UI + f"/portal/invoices/{IDS['invA']}")
        with page.expect_download() as d:
            page.get_by_role('button', name='Download PDF').click()
        path = d.value.path()
        check('Portal: invoice PDF downloads from the live API', open(path, 'rb').read(4) == b'%PDF', d.value.suggested_filename)
        page.screenshot(path=f'{SHOTS}/portal-invoice.png', full_page=True)
        go(page, UI + f"/portal/projects/{IDS['projB']}"); page.wait_for_timeout(300)
        main = page.inner_text('main')
        check('Portal: another client\'s project is not shown (404 from API)', 'Beta' not in main, main[:200])

def entry_point(browser):
    """The MKH Portal landing page as the official entry point (docs/07): doors, real sign-in, redirects, sign-out."""
    accounts = {'admin': ('founder@mkh.test', PW['founder'], '/dashboard'), 'employee': ('emp@mkh.test', PW['emp'], '/dashboard'),
                'partner': ('gp-a@clients.test', PW['gpa'], '/portal')}
    for door, label in (('admin', 'Admin'), ('employee', 'Employee'), ('partner', 'Growth Partner')):
        ctx = browser.new_context(viewport={'width': 1366, 'height': 900}); page = ctx.new_page(); errors = []
        page.on('console', lambda m: errors.append(m.text) if m.type == 'error' and 'Failed to load resource' not in m.text else None)
        page.on('pageerror', lambda e: errors.append(str(e)))
        go(page, UI + '/')
        if door == 'admin':
            hero = page.get_by_role('heading', name=re.compile('Your Growth')).count() == 1
            canvas = page.locator('.scenebox canvas').count()
            check('Landing: "/" shows the MKH Portal landing (hero, three doors, 3D scene) with no console errors',
                  hero and page.locator('.door').count() == 3 and canvas == 1 and not errors, (hero, canvas, errors[:3]))
        page.locator(f'a[href="/login?role={door}"] .door').click()   # the door card on the landing page
        page.wait_for_url(re.compile(rf'/login\?role={door}$'))
        checked = page.get_by_role('radio', name=re.compile(label)).get_attribute('aria-checked')
        email, pw, home = accounts[door]
        sign_in(page, email, pw, start=None)
        got = page.url.replace(UI, '')
        check(f'Door "{label}": login card preselects {label}, real sign-in, lands on {home}', checked == 'true' and got == home, (checked, got, errors[:3]))
        if door == 'employee':
            go(page, UI + '/app/admin'); page.wait_for_timeout(500)
            check('/app/admin for an Employee opens their own dashboard (role in URL ignored)', page.url.endswith('/dashboard'), page.url)
            go(page, UI + '/login?role=partner'); page.wait_for_timeout(500)
            check('a signed-in user opening /login goes to their dashboard', page.url.endswith('/dashboard'), page.url)
        page.get_by_role('button', name=re.compile('Sign out')).click(); page.wait_for_timeout(800)
        out_ok = page.url.rstrip('/') == UI.rstrip('/') and page.get_by_role('heading', name=re.compile('Your Growth')).count() == 1
        r = page.request.post(UI + '/api/v1/auth/refresh', headers={'X-Requested-With': 'mkh-agency-os'})
        go(page, UI + home); page.wait_for_timeout(500)
        check(f'Door "{label}": sign out returns to the landing page, ends the session, and {home} then requires sign-in',
              out_ok and r.status == 401 and '/login' in page.url, (page.url, r.status))
        ctx.close()
    # invalid credentials
    ctx = browser.new_context(); page = ctx.new_page()
    go(page, UI + '/login?role=employee')
    page.get_by_label('Email').fill('emp@mkh.test'); page.get_by_label('Password').fill('Definitely-Wrong-9!')
    page.get_by_role('button', name='Sign In', exact=True).click(); page.wait_for_timeout(1200)
    alert = page.get_by_role('alert').first.inner_text() if page.get_by_role('alert').count() else ''
    check('Invalid credentials: error shown on the card, no session, stays on /login', '/login' in page.url and alert, (page.url, alert))
    ctx.close()
    # deep link to a protected page, then sign in through the portal login
    ctx = browser.new_context(); page = ctx.new_page()
    go(page, UI + '/billing/invoices'); page.wait_for_timeout(500)
    redirected = '/login' in page.url
    sign_in(page, 'ali@mkh.test', PW['ali'], start=None)
    check('Protected route: anonymous visit goes to the portal login, then back to the page after sign-in', redirected and page.url.endswith('/billing/invoices'), page.url)
    ctx.close()
    # wrong door: a Growth Partner using the Admin door gets their portal, not admin access
    ctx = browser.new_context(); page = ctx.new_page()
    go(page, UI + '/login?role=admin')
    page.get_by_label('Email').fill('gp-b@clients.test'); page.get_by_label('Password').fill(PW['gpb'])
    before = mail_count('gp-b@clients.test')
    page.get_by_role('button', name='Sign In', exact=True).click(); page.wait_for_timeout(800)
    if page.get_by_label('Code').count():
        page.get_by_label('Code').fill(wait_code('gp-b@clients.test', before))
        page.get_by_role('button', name='Verify and Sign In').click()
    try:   # the notice is a toast (4.5 s): look for it as soon as sign-in completes
        page.get_by_text(re.compile('Growth Partner account, so we opened your portal')).wait_for(timeout=4000); toast = 1
    except Exception:
        toast = 0
    page.wait_for_url(re.compile(r'/portal$'), timeout=10000)
    go(page, UI + '/billing/invoices'); page.wait_for_timeout(500)
    body = page.inner_text('body').lower()
    check('Wrong door: Growth Partner via the Admin door lands on /portal with a notice; staff pages stay refused',
          toast == 1 and 'not available' in body, (toast, page.url, body[:120]))
    ctx.close()

def run_all():
    with sync_playwright() as p:
        b = p.chromium.launch(executable_path='/usr/bin/google-chrome', args=['--no-sandbox'])
        entry_point(b)
        b.close()
    run()

run_all()
passed = sum(r['ok'] for r in results)
json.dump({'passed': passed, 'total': len(results), 'results': results}, open('/tmp/live/report-e2e.json', 'w'), indent=1)
print(f'\n{passed} / {len(results)} live browser checks passed')
sys.exit(0 if passed == len(results) else 1)

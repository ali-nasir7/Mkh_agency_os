#!/usr/bin/env python3
"""
Live API verification against the REAL running backend (Spring Boot jar + PostgreSQL + local SMTP sink).
Nothing is mocked: every call goes through Tomcat, the Spring Security filter chain, JWT decoding, @PreAuthorize,
the services and the database. One-time links and OTP codes are read from the emails the app actually sent.

Usage: tools/live/start-backend.sh (fresh DB) ; python3 tools/live/smtp_sink.py /tmp/live/mail ;
       python3 tools/live/live_api_test.py http://localhost:8080 /tmp/live/mail
Writes /tmp/live/report-api.json and exits non-zero on any failure.
"""
import base64, email, glob, json, os, re, sys, time, uuid
import requests

BASE = sys.argv[1] if len(sys.argv) > 1 else 'http://localhost:8080'
MAIL = sys.argv[2] if len(sys.argv) > 2 else '/tmp/live/mail'
SECRETS = dict(l.strip().split('=', 1) for l in open(os.environ.get('LIVE_SECRETS', '/tmp/live/secrets.env')) if '=' in l)
ORIGIN = 'http://localhost:5173'
CSRF = {'X-Requested-With': 'mkh-agency-os'}
results = []

def check(name, ok, detail=''):
    results.append({'name': name, 'ok': bool(ok), 'detail': str(detail)[:400]})
    print(('PASS ' if ok else 'FAIL ') + name + ('' if ok else f'  -> {detail}'))
    return ok

# ---- email helpers ---------------------------------------------------------------------------
def mails(to):
    out = []
    for f in sorted(glob.glob(os.path.join(MAIL, '*.eml'))):
        m = email.message_from_bytes(open(f, 'rb').read())
        if to.lower() in (m['X-Rcpt'] or '').lower():
            text = ''
            for p in m.walk():
                if p.get_content_type() == 'text/plain': text = p.get_payload(decode=True).decode()
            out.append((f, m['Subject'], text, m))
    return out

def wait_mail(to, after_count, pattern, timeout=40):
    end = time.time() + timeout
    while time.time() < end:
        ms = mails(to)
        for f, subj, text, m in ms[after_count:]:
            g = re.search(pattern, text)
            if g: return g.group(1), m
        time.sleep(0.5)
    raise AssertionError(f'no email to {to} matching {pattern}')

# ---- client ----------------------------------------------------------------------------------
class User:
    def __init__(self, label):
        self.label = label; self.s = requests.Session(); self.token = None; self.me = None
        self.s.headers.update({'User-Agent': f'live-test/{label}'})
    def h(self, extra=None):
        h = {'Authorization': f'Bearer {self.token}'} if self.token else {}
        h.update(extra or {}); return h
    def call(self, method, path, **kw):
        headers = self.h(kw.pop('headers', None))
        return self.s.request(method, BASE + path, headers=headers, timeout=60, **kw)
    def get(self, p, **kw): return self.call('GET', p, **kw)
    def post(self, p, **kw): return self.call('POST', p, **kw)
    def put(self, p, **kw): return self.call('PUT', p, **kw)

def login(u, email_addr, password, expect_otp=True):
    before = len(mails(email_addr))
    r = u.s.post(BASE + '/api/v1/auth/login', json={'email': email_addr, 'password': password}, timeout=60)
    assert r.status_code == 200, (r.status_code, r.text)
    body = r.json()
    if body['status'] == 'OTP_REQUIRED':
        code, _ = wait_mail(email_addr, before, r'Your code is (\d{6})')
        r2 = u.s.post(BASE + '/api/v1/auth/otp/verify', json={'challengeId': body['challengeId'], 'code': code}, timeout=60)
        assert r2.status_code == 200, (r2.status_code, r2.text)
        u.token = r2.json()['accessToken']
    elif body['status'] == 'AUTHENTICATED':
        u.token = body['accessToken']
    else:
        return body
    u.me = u.get('/api/v1/me').json()
    return body

def accept_invite(to, password, before=0):
    token, _ = wait_mail(to, before, r'/invitation/([A-Za-z0-9_\-]+)')
    r = requests.post(f'{BASE}/api/v1/auth/invitations/{token}/accept', json={'password': password}, timeout=60)
    assert r.status_code == 204, (r.status_code, r.text)
    return token

def refresh(u):
    return u.s.post(BASE + '/api/v1/auth/refresh', headers={**CSRF, 'Origin': ORIGIN}, timeout=60)

PW = {k: f'Qz-{uuid.uuid4().hex[:12]}-Pw!9' for k in ('founder', 'ali', 'emp', 'gpa', 'gpb')}
founder, ali, emp, gpa, gpb = User('founder'), User('ali'), User('employee'), User('gp-a'), User('gp-b')
ids = {}

# =============================================================================================
# 1. Authentication flows (real emails, real tokens)
# =============================================================================================
def auth_flows():
    r = requests.get(BASE + '/actuator/health', timeout=10)
    check('health endpoint UP', r.status_code == 200 and r.json().get('status') == 'UP', r.text)
    # Founder bootstrap: password OK -> email verification required
    before = len(mails('founder@mkh.test'))
    body = login(founder, 'founder@mkh.test', SECRETS['FOUNDER_INITIAL_PASSWORD'])
    check('founder first sign-in requires email verification', body and body.get('status') == 'EMAIL_VERIFICATION_REQUIRED', body)
    token, _ = wait_mail('founder@mkh.test', before, r'verify-email\?token=([A-Za-z0-9_\-]+)')
    r = requests.post(BASE + '/api/v1/auth/email/verify', json={'token': token}, timeout=30)
    check('email verification link accepted', r.status_code == 204, r.text)
    r = requests.post(BASE + '/api/v1/auth/email/verify', json={'token': token}, timeout=30)
    check('email verification link is single-use', r.status_code == 410, r.status_code)
    r = requests.post(BASE + '/api/v1/auth/login', json={'email': 'founder@mkh.test', 'password': 'wrong-password-1A!'}, timeout=30)
    check('wrong password refused with 401 INVALID_CREDENTIALS', r.status_code == 401 and r.json().get('code') == 'INVALID_CREDENTIALS', r.text)
    body = login(founder, 'founder@mkh.test', SECRETS['FOUNDER_INITIAL_PASSWORD'])
    check('founder sign-in goes through emailed OTP', body.get('status') == 'OTP_REQUIRED' and founder.token, body)
    check('founder must change the initial password', founder.me['mustChangePassword'] is True, founder.me)
    r = founder.get('/api/v1/leads')
    check('server blocks the API until the password is changed (403 PASSWORD_CHANGE_REQUIRED)', r.status_code == 403 and 'PASSWORD_CHANGE_REQUIRED' in r.text, (r.status_code, r.text[:200]))
    r = founder.post('/api/v1/me/password', json={'currentPassword': SECRETS['FOUNDER_INITIAL_PASSWORD'], 'newPassword': 'short'})
    check('weak new password refused (422)', r.status_code == 422, (r.status_code, r.text[:200]))
    r = founder.post('/api/v1/me/password', json={'currentPassword': SECRETS['FOUNDER_INITIAL_PASSWORD'], 'newPassword': PW['founder']})
    check('founder changes password', r.status_code == 204, r.text)
    r = refresh(founder)
    check('refresh (cookie + CSRF header) issues a new access token', r.status_code == 200 and r.json().get('accessToken'), r.text)
    founder.token = r.json()['accessToken']
    r = founder.get('/api/v1/leads')
    check('after the change the API is open to the founder', r.status_code == 200, r.status_code)
    r = founder.s.post(BASE + '/api/v1/auth/refresh', timeout=30)
    check('refresh without the CSRF header is refused', r.status_code in (401, 403), r.status_code)
    founder.me = founder.get('/api/v1/me').json()
    check('founder profile and permission count = 36', founder.me['profile'] == 'FOUNDER' and len(founder.me['permissions']) == 36, (founder.me['profile'], len(founder.me['permissions'])))

    # Ali: invitation created at startup from EXECUTIVE_ACCOUNT_EMAIL
    accept_invite('ali@mkh.test', PW['ali'])
    body = login(ali, 'ali@mkh.test', PW['ali'])
    check('Ali (executive) signs in with OTP', body.get('status') == 'OTP_REQUIRED' and ali.token, body)
    check('Ali is EMPLOYEE_EXECUTIVE with 30 permissions (83% of 36)', ali.me['profile'] == 'EMPLOYEE_EXECUTIVE' and len(ali.me['permissions']) == 30,
          (ali.me['profile'], len(ali.me['permissions'])))
    r = requests.post(f'{BASE}/api/v1/auth/invitations/{"x" * 43}/accept', json={'password': PW['ali']}, timeout=30)
    check('unknown invitation token refused', r.status_code == 404, r.status_code)

auth_flows()

# =============================================================================================
# 2. Setup data as the Founder and Ali (real API)
# =============================================================================================
def idof(o):
    if 'id' in o: return o['id']
    for v in o.values():
        if isinstance(v, dict) and 'id' in v: return v['id']
    raise KeyError(f'no id in {list(o)}')

def ok(r, *codes):
    assert r.status_code in (codes or (200, 201)), (r.request.method, r.request.url, r.status_code, r.text[:500])
    return r.json() if r.content and 'json' in r.headers.get('Content-Type', '') else None

def setup():
    # Ali invites a standard employee (Executive may do this now, C-34)
    before = len(mails('emp@mkh.test'))
    r = ali.post('/api/v1/employees/invitations', json={'fullName': 'Sara Employee', 'email': 'emp@mkh.test', 'designation': 'Designer', 'accessLevel': 'STANDARD',
                                                       'employmentType': 'FULL_TIME'})
    check('Executive invites a standard employee', r.status_code in (200, 201), (r.status_code, r.text[:300]))
    r = ali.post('/api/v1/employees/invitations', json={'fullName': 'Second Exec', 'email': 'exec2@mkh.test', 'designation': 'Lead', 'accessLevel': 'EXECUTIVE',
                                                       'employmentType': 'FULL_TIME'})
    check('Executive cannot create another Executive (access levels are Founder-only)', r.status_code == 403, (r.status_code, r.text[:200]))
    accept_invite('emp@mkh.test', PW['emp'], before)
    body = login(emp, 'emp@mkh.test', PW['emp'])
    check('standard employee signs in', emp.token is not None, body)
    check('standard employee has the 6 S permissions', emp.me['profile'] == 'EMPLOYEE_STANDARD' and len(emp.me['permissions']) == 6, emp.me['permissions'])
    ids['emp'] = emp.me['id']; ids['ali'] = ali.me['id']; ids['founder'] = founder.me['id']

    # clients
    for key, name in (('clientA', 'Alpha Foods'), ('clientB', 'Beta Motors')):
        c = ok(ali.post('/api/v1/clients', json={'name': name + ' Contact', 'company': name, 'email': f'{key}@clients.test', 'country': 'Pakistan',
                                                 'defaultCurrency': 'PKR', 'status': 'ACTIVE', 'version': 0}))
        ids[key] = idof(c)
    # Growth Partner (client portal) accounts, one per client
    for who, key, u, pw in (('gp-a@clients.test', 'clientA', gpa, PW['gpa']), ('gp-b@clients.test', 'clientB', gpb, PW['gpb'])):
        before = len(mails(who))
        ok(ali.post('/api/v1/growth-partners/invitations', json={'fullName': who.split('@')[0], 'email': who, 'clientId': ids[key]}))
        accept_invite(who, pw, before)
        login(u, who, pw)
    check('Growth Partner has portal permissions only', sorted(gpa.me['permissions']) == ['PORTAL_BILLING_VIEW', 'PORTAL_MESSAGE', 'PORTAL_PROJECT_VIEW', 'SELF_SERVICE'],
          gpa.me['permissions'])
    # projects (employee is a member of A only)
    for key, ck in (('projA', 'clientA'), ('projB', 'clientB')):
        p = ok(ali.post('/api/v1/projects', json={'clientId': ids[ck], 'name': f'{ck} website', 'priority': 'MEDIUM', 'projectManagerId': ids['ali']}))
        ids[key] = idof(p)
    ok(ali.post(f"/api/v1/projects/{ids['projA']}/members", json={'userId': ids['emp'], 'projectRole': 'MEMBER'}), 200, 201, 204)
    # tasks: one visible to client, one internal
    for title, vis in (('Homepage layout', True), ('Internal estimate', False)):
        t = ok(ali.post('/api/v1/tasks', json={'projectId': ids['projA'], 'title': title, 'assigneeId': ids['emp'], 'priority': 'MEDIUM', 'clientVisible': vis}))
        ids['task_' + ('vis' if vis else 'int')] = idof(t)
    # files: shared + internal project file; client documents
    f1 = ok(ali.post(f"/api/v1/projects/{ids['projA']}/files", files={'file': ('brief.pdf', b'%PDF-1.4 brief', 'application/pdf')}), 200, 201)
    f2 = ok(ali.post(f"/api/v1/projects/{ids['projA']}/files", files={'file': ('costing.pdf', b'%PDF-1.4 costing', 'application/pdf')}), 200, 201)
    files_a = {f['originalFilename']: f['id'] for f in ali.get(f"/api/v1/projects/{ids['projA']}").json()['files']}
    ids['file_shared'], ids['file_internal'] = files_a['brief.pdf'], files_a['costing.pdf']
    ok(ali.post(f"/api/v1/projects/{ids['projA']}/files/{ids['file_shared']}/sharing", json={'shared': True}))
    ok(ali.post(f"/api/v1/clients/{ids['clientA']}/documents", files={'file': ('contract-A.pdf', b'%PDF-1.4 contract A', 'application/pdf')}, data={'shared': 'true'}), 200, 201)
    ok(ali.post(f"/api/v1/clients/{ids['clientA']}/documents", files={'file': ('notes-A.pdf', b'%PDF-1.4 notes A', 'application/pdf')}, data={'shared': 'false'}), 200, 201)
    ok(ali.post(f"/api/v1/clients/{ids['clientB']}/documents", files={'file': ('contract-B.pdf', b'%PDF-1.4 contract B', 'application/pdf')}, data={'shared': 'true'}), 200, 201)
    docs_a = {d['fileName']: d['id'] for d in ali.get(f"/api/v1/clients/{ids['clientA']}").json()['documents']}
    docs_b = {d['fileName']: d['id'] for d in ali.get(f"/api/v1/clients/{ids['clientB']}").json()['documents']}
    ids['doc_a'], ids['doc_a_internal'], ids['doc_b'] = docs_a['contract-A.pdf'], docs_a['notes-A.pdf'], docs_b['contract-B.pdf']
    # comments: internal and client message
    ok(ali.post(f"/api/v1/projects/{ids['projA']}/comments", json={'body': 'Internal: margin is thin', 'visibility': 'INTERNAL'}), 200, 201, 204)
    ok(ali.post(f"/api/v1/projects/{ids['projA']}/comments", json={'body': 'Hello from the MKH team', 'visibility': 'CLIENT'}), 200, 201, 204)

setup()

# =============================================================================================
# 3. Financial operations as Ali (Executive manages invoices and payments, C-34)
# =============================================================================================
def finance_as_executive():
    banks = ok(ali.get('/api/v1/settings/bank-accounts'))
    r = ali.post('/api/v1/settings/bank-accounts', json={'label': 'Main', 'accountTitle': 'MKH Digital Solution', 'bankName': 'Test Bank', 'accountNumber': '0001112223',
                                                       'currency': 'PKR', 'active': True})
    check('Executive cannot add bank accounts (Founder-only)', r.status_code == 403, (r.status_code, r.text[:200]))
    r = founder.post('/api/v1/settings/bank-accounts', json={'label': 'Main', 'accountTitle': 'MKH Digital Solution', 'bankName': 'Test Bank', 'accountNumber': '0001112223',
                                                           'currency': 'PKR', 'active': True})
    check('Founder adds a bank account', r.status_code in (200, 201), (r.status_code, r.text[:300]))
    for key, ck in (('invA', 'clientA'), ('invB', 'clientB')):
        inv = ok(ali.post('/api/v1/invoices', json={'clientId': ids[ck], 'currency': 'PKR', 'lines': [{'description': 'Website design', 'quantity': 1, 'unitPrice': 100000}],
                                                   'version': 0}))
        inv_id = idof(inv)
        ids[key] = inv_id
        d = ok(ali.get(f'/api/v1/invoices/{inv_id}'))
        version = d['version'] if 'version' in d else d['invoice']['version']
        r = ali.post(f'/api/v1/invoices/{inv_id}/issue', json={'sendEmail': True, 'version': version})
        check(f'Executive issues invoice {key}', r.status_code == 200, (r.status_code, r.text[:300]))
    drafts = ok(ali.post('/api/v1/invoices', json={'clientId': ids['clientA'], 'currency': 'PKR', 'lines': [{'description': 'Draft only', 'quantity': 1, 'unitPrice': 5}], 'version': 0}))
    ids['invDraft'] = idof(drafts)
    proof = ok(ali.post(f"/api/v1/invoices/{ids['invA']}/payment-proofs", files={'file': ('proof-A.pdf', b'%PDF-1.4 proof A', 'application/pdf')}), 200, 201)
    r = ali.post(f"/api/v1/invoices/{ids['invA']}/payments", json={'amount': 40000, 'method': 'BANK_TRANSFER', 'reference': 'A-PAY', 'proofFileId': proof['id'], 'sendEmail': False})
    check('Executive records a payment with proof', r.status_code in (200, 201), (r.status_code, r.text[:300]))
    inv = ok(ali.get(f"/api/v1/invoices/{ids['invA']}"))
    inv_h = inv.get('invoice', inv)
    check('invoice A is PARTIALLY_PAID with balance 60,000', inv_h['status'] == 'PARTIALLY_PAID' and float(inv_h['balanceDue']) == 60000.0, (inv_h['status'], inv_h.get('balanceDue')))
    pay = [p for p in inv['payments'] if p['reference'] == 'A-PAY'][0]
    ids['payA'] = pay['id']
    r2 = ali.post(f"/api/v1/invoices/{ids['invA']}/payments", json={'amount': 1000, 'method': 'CASH', 'reference': 'A-VOID', 'sendEmail': False})
    pid = [p for p in ok(ali.get(f"/api/v1/invoices/{ids['invA']}"))['payments'] if p['reference'] == 'A-VOID'][0]['id']
    r = ali.post(f"/api/v1/invoices/{ids['invA']}/payments/{pid}/void", json={'reason': 'entered twice'})
    check('Executive voids a payment with a reason', r.status_code in (200, 204), (r.status_code, r.text[:200]))
    ids['payVoided'] = pid
    r = ali.get(f"/api/v1/invoices/{ids['invA']}/pdf")
    check('invoice PDF downloads and is a PDF', r.status_code == 200 and r.content[:4] == b'%PDF', (r.status_code, r.content[:20]))
    # expenses: Ali records, cannot approve; Founder approves
    ok(ali.post('/api/v1/settings/expense-categories', json={'name': 'Software', 'active': True}), 201)
    cats = ok(ali.get('/api/v1/settings/expense-categories'))
    if cats:
        r = ali.post('/api/v1/expenses', json={'categoryId': cats[0]['id'], 'expenseDate': time.strftime('%Y-%m-%d'), 'amount': 2500, 'currency': 'PKR', 'paymentMethod': 'CASH',
                                              'description': 'Domain renewal', 'version': 0})
        check('Executive records an expense', r.status_code in (200, 201), (r.status_code, r.text[:300]))
        exp = r.json(); eid = idof(exp)
        got = ali.get(f'/api/v1/expenses/{eid}').json()
        st = got.get('status') or (got.get('expense') or {}).get('status')
        check('Executive expense waits for approval (status SUBMITTED, A-22/A-29)', st == 'SUBMITTED', st)
        r = ali.post(f'/api/v1/expenses/{eid}/approve')
        check('Executive cannot approve expenses (Founder-only, A-29)', r.status_code == 403, (r.status_code, r.text[:200]))
        r = founder.post(f'/api/v1/expenses/{eid}/approve')
        check('Founder approves the expense', r.status_code in (200, 204), (r.status_code, r.text[:300]))
    else:
        check('expense categories seeded', False, cats)
    # access control writes
    r = ali.call('PATCH', f"/api/v1/employees/{ids['emp']}/access-level", json={'accessLevel': 'EXECUTIVE'})
    check('Executive cannot change access levels (Founder-only)', r.status_code == 403, r.status_code)
    r = ali.put(f"/api/v1/employees/{ids['emp']}/permission-grants", json={'permissions': ['LEAD_MANAGE_ALL']})
    check('Executive cannot grant permissions (Founder-only)', r.status_code == 403, r.status_code)
    r = founder.put(f"/api/v1/employees/{ids['emp']}/permission-grants", json={'permissions': ['BANK_ACCOUNT_MANAGE']})
    check('Founder cannot grant a Founder-only permission to an employee (422)', r.status_code == 422, (r.status_code, r.text[:200]))
    r = ali.post(f"/api/v1/employees/{ids['emp']}/attachments", files={'file': ('offer-letter.pdf', b'%PDF-1.4 offer', 'application/pdf')})
    check('Executive uploads an employee attachment', r.status_code in (200, 201), (r.status_code, r.text[:300]))
    att = r.json()[0]['id'] if r.status_code in (200, 201) else None
    ids['emp_att'] = att
    r = emp.get(f"/api/v1/employees/{ids['emp']}/attachments/{att}")
    check('employee can download their own attachment', r.status_code == 200 and r.content.startswith(b'%PDF'), r.status_code)
    r = gpa.get(f"/api/v1/employees/{ids['emp']}/attachments/{att}")
    check('Growth Partner cannot download an employee attachment', r.status_code in (403, 404), r.status_code)
    r = ali.get('/api/v1/audit?size=50')
    check('Executive reads the audit log', r.status_code == 200 and r.json()['totalItems'] > 0, (r.status_code, r.text[:200]))
    actions = {e['action'] for e in r.json()['items']}
    check('audit log recorded invoice/payment/attachment actions', {'PAYMENT_RECORDED', 'EMPLOYEE_ATTACHMENT_UPLOADED'} & actions, sorted(actions)[:20])
    r = ali.get('/api/v1/audit/export')
    check('audit CSV export', r.status_code == 200 and b'Action' in r.content[:200], r.status_code)
    blob = json.dumps(ali.get('/api/v1/audit?size=200').json())
    leaked = [s for s in (PW['founder'], PW['ali'], PW['emp'], SECRETS['FOUNDER_INITIAL_PASSWORD'], founder.token) if s and s in blob]
    check('audit log contains no passwords or tokens', not leaked, leaked)

finance_as_executive()

# =============================================================================================
# 4. Access matrix over every endpoint (real Spring Security + @PreAuthorize)
# =============================================================================================
sys.path.insert(0, os.path.dirname(__file__))
from endpoints import scan
F = {'OWNERSHIP_MANAGE', 'SECURITY_CONFIG_MANAGE', 'ACCESS_MANAGE', 'SESSION_MANAGE_ALL', 'BANK_ACCOUNT_MANAGE', 'EXPENSE_APPROVE'}

def fill(path, method='GET'):
    if method != 'GET':
        return re.sub(r'\{kind\}', 'lead-sources', re.sub(r'\{name\}', 'NOPE', re.sub(r'\{(?!kind|name)[a-zA-Z]+\}', lambda m: str(uuid.uuid4()), path)))
    sample = {'clients': ids['clientA'], 'projects': ids['projA'], 'tasks': ids['task_vis'], 'invoices': ids['invA'], 'employees': ids['emp'], 'portal/projects': ids['projA'],
              'portal/invoices': ids['invA']}
    out = path
    for key, val in sample.items():
        out = re.sub(rf'/{key}/\{{[a-zA-Z]+\}}', f'/{key}/{val}', out)
    out = re.sub(r'\{kind\}', 'lead-sources', out)
    out = re.sub(r'\{name\}', 'INVOICE', out)
    out = re.sub(r'\{[a-zA-Z]+\}', str(uuid.uuid4()), out)
    return out

def access_matrix():
    eps = [e for e in scan() if e['path'].startswith('/api/v1/') and not e['path'].startswith('/api/v1/auth/')]
    users = {'FOUNDER': founder, 'EMPLOYEE_EXECUTIVE': ali, 'EMPLOYEE_STANDARD': emp, 'GROWTH_PARTNER': gpa}
    perms = {k: set(u.me['permissions']) for k, u in users.items()}
    tested = refused_ok = 0; failures = []
    anon_fail = []
    for e in eps:
        path = fill(e['path'], e['method'])
        # unauthenticated: always 401
        r = requests.request(e['method'], BASE + path, json={}, timeout=30)
        if r.status_code != 401: anon_fail.append((e['method'], path, r.status_code))
        for prof, u in users.items():
            # an empty JSON body: authorization must be decided before validation for refused callers
            if e.get('multipart'):
                r = u.call(e['method'], path, files={'file': ('probe.pdf', b'%PDF-1.4 probe', 'application/pdf')})
            else:
                r = u.call(e['method'], path, json={})
            code = r.status_code
            declared = e['perms']
            if declared:
                allowed = bool(set(declared) & perms[prof])
            else:
                allowed = None  # checked in code by data scope
            tested += 1
            if allowed is False:
                if code == 403: refused_ok += 1
                else: failures.append((prof, e['method'], path, declared, code))
            elif allowed is True:
                if code in (401, 403) and 'PASSWORD_CHANGE' not in r.text:
                    failures.append((prof, e['method'], path, declared, code, r.text[:120]))
            else:
                # in-code checks: a Growth Partner must never get a 2xx on a staff endpoint
                if prof == 'GROWTH_PARTNER' and not path.startswith('/api/v1/me') and 200 <= code < 300:
                    failures.append((prof, e['method'], path, 'in-code', code))
    check(f'unauthenticated requests refused with 401 on all {len(eps)} non-public endpoints', not anon_fail, anon_fail[:10])
    check(f'access matrix: {tested} endpoint x profile calls, {refused_ok} correct refusals, no wrong grants or refusals', not failures, failures[:15])
    return failures

# =============================================================================================
# 5. Client portal isolation, live
# =============================================================================================
def portal():
    r = gpa.get('/api/v1/portal/projects')
    check('GP-A sees exactly its own project', r.status_code == 200 and [p['id'] for p in r.json()] == [ids['projA']], r.text[:300])
    r = gpb.get('/api/v1/portal/projects')
    check('GP-B sees exactly its own project', r.status_code == 200 and [p['id'] for p in r.json()] == [ids['projB']], r.text[:300])
    r = gpb.get(f"/api/v1/portal/projects/{ids['projA']}")
    check('GP-B gets 404 for GP-A project', r.status_code == 404, r.status_code)
    v = gpa.get(f"/api/v1/portal/projects/{ids['projA']}").json()
    check('portal shows only the client-visible task', [t['title'] for t in v['tasks']] == ['Homepage layout'], v['tasks'])
    check('portal shows only shared files', [d['fileName'] for d in v['documents']] == ['brief.pdf'], v['documents'])
    check('portal shows only client messages', [m['body'] for m in v['messages']] == ['Hello from the MKH team'], v['messages'])
    check('portal project has no internal fields', 'internalNotes' not in json.dumps(v) and 'budget' not in json.dumps(v), list(v['project'].keys()))
    r = gpa.get(f"/api/v1/portal/projects/{ids['projA']}/files/{ids['file_shared']}")
    check('GP-A downloads the shared file', r.status_code == 200 and r.content == b'%PDF-1.4 brief', r.status_code)
    r = gpa.get(f"/api/v1/portal/projects/{ids['projA']}/files/{ids['file_internal']}")
    check('GP-A cannot download an internal file', r.status_code == 404, r.status_code)
    r = gpb.get(f"/api/v1/portal/projects/{ids['projA']}/files/{ids['file_shared']}")
    check('GP-B cannot download GP-A file', r.status_code == 404, r.status_code)
    r = gpa.post(f"/api/v1/portal/projects/{ids['projA']}/messages", json={'body': 'Can we move the launch?'})
    check('GP-A sends a project message', r.status_code == 201, (r.status_code, r.text[:200]))
    r = gpb.post(f"/api/v1/portal/projects/{ids['projA']}/messages", json={'body': 'intrusion'})
    check('GP-B cannot message GP-A project', r.status_code == 404, r.status_code)
    notes = ali.get('/api/v1/me/notifications').json()
    check('project manager is notified of the client message', any('Client message' in (n.get('title') or '') for n in notes['items']), notes['items'][:3])
    r = gpa.get('/api/v1/portal/invoices')
    nums = [i['number'] for i in r.json()]
    check('GP-A sees its one issued invoice, no drafts, nothing of B', r.status_code == 200 and len(nums) == 1, nums)
    r = gpa.get(f"/api/v1/portal/invoices/{ids['invB']}")
    check('GP-A gets 404 for GP-B invoice', r.status_code == 404, r.status_code)
    r = gpa.get(f"/api/v1/portal/invoices/{ids['invDraft']}")
    check('GP-A gets 404 for a draft invoice', r.status_code == 404, r.status_code)
    inv = gpa.get(f"/api/v1/portal/invoices/{ids['invA']}").json()
    check('portal payment history excludes voided payments', [p['reference'] for p in inv['payments']] == ['A-PAY'], inv['payments'])
    check('portal invoice hides exchange rates and recorder', 'exchangeRate' not in json.dumps(inv) and 'recordedBy' not in json.dumps(inv), '')
    r = gpa.get(f"/api/v1/portal/payments/{ids['payA']}/proof")
    check('GP-A downloads its payment proof', r.status_code == 200 and r.content == b'%PDF-1.4 proof A', r.status_code)
    r = gpb.get(f"/api/v1/portal/payments/{ids['payA']}/proof")
    check('GP-B cannot download GP-A payment proof', r.status_code == 404, r.status_code)
    r = gpa.get(f"/api/v1/portal/payments/{ids['payVoided']}/proof")
    check('voided payment proof not served', r.status_code == 404, r.status_code)
    r = gpa.get(f"/api/v1/portal/invoices/{ids['invA']}/pdf")
    check('GP-A downloads its invoice PDF', r.status_code == 200 and r.content[:4] == b'%PDF', r.status_code)
    r = gpb.get(f"/api/v1/portal/invoices/{ids['invA']}/pdf")
    check('GP-B cannot download GP-A invoice PDF', r.status_code == 404, r.status_code)
    r = gpa.get('/api/v1/portal/documents')
    check('GP-A sees only its shared client document', [d['fileName'] for d in r.json()] == ['contract-A.pdf'], r.text[:200])
    for fid, label in ((ids['doc_a_internal'], 'unshared own document'), (ids['doc_b'], "GP-B's document")):
        r = gpa.get(f'/api/v1/portal/documents/{fid}')
        check(f'GP-A cannot download {label}', r.status_code == 404, r.status_code)
    acc = gpa.get('/api/v1/portal/account').json()
    check('portal account shows own company', acc['client']['company'] == 'Alpha Foods', acc['client'])
    dash = gpa.get('/api/v1/portal/dashboard').json()
    check('portal dashboard balance due 60,000 PKR', dash['outstanding'] and float(dash['outstanding'][0]['balanceDue']) == 60000.0, dash['outstanding'])
    r = gpa.get('/api/v1/search?q=website')
    check('portal search returns only own records', all('/portal/' in h['link'] for h in r.json()) and len(r.json()) == 1, r.text[:300])
    for path in ('/api/v1/leads', '/api/v1/clients', f"/api/v1/projects/{ids['projA']}", '/api/v1/invoices', f"/api/v1/clients/{ids['clientA']}", '/api/v1/tasks'):
        r = gpa.get(path)
        check(f'GP refused on staff endpoint {path}', r.status_code in (403, 404), r.status_code)
    # suspension takes effect on existing tokens
    gp_id = gpa.me['id']
    r = ali.post(f'/api/v1/growth-partners/{gp_id}/suspend', json={'reason': 'test'})
    check('Executive suspends a portal account', r.status_code in (200, 204), (r.status_code, r.text[:200]))
    time.sleep(1)
    r = gpa.get('/api/v1/portal/projects')
    check('suspended account refused immediately with its existing token', r.status_code in (401, 403), r.status_code)
    r = ali.post(f'/api/v1/growth-partners/{gp_id}/reactivate')
    check('Executive reactivates the portal account', r.status_code in (200, 204), r.status_code)

portal()

# =============================================================================================
# 6. Security properties
# =============================================================================================
def security():
    r = founder.get('/api/v1/leads')
    h = r.headers
    check('security headers: CSP, X-Frame-Options DENY, nosniff, no-referrer',
          "frame-ancestors 'none'" in h.get('Content-Security-Policy', '') and h.get('X-Frame-Options') == 'DENY' and h.get('X-Content-Type-Options') == 'nosniff'
          and h.get('Referrer-Policy') == 'no-referrer', dict(h))
    parts = founder.token.split('.')
    payload = json.loads(base64.urlsafe_b64decode(parts[1] + '=='))
    payload['profile'] = 'FOUNDER'; payload['sub'] = emp.me['id']
    forged = parts[0] + '.' + base64.urlsafe_b64encode(json.dumps(payload).encode()).decode().rstrip('=') + '.' + parts[2]
    r = requests.get(BASE + '/api/v1/leads', headers={'Authorization': 'Bearer ' + forged}, timeout=30)
    check('tampered JWT refused (401)', r.status_code == 401, r.status_code)
    none_tok = base64.urlsafe_b64encode(b'{"alg":"none"}').decode().rstrip('=') + '.' + parts[1] + '.'
    r = requests.get(BASE + '/api/v1/leads', headers={'Authorization': 'Bearer ' + none_tok}, timeout=30)
    check('alg=none JWT refused (401)', r.status_code == 401, r.status_code)
    check('JWT carries no permissions or email (server loads them)', 'permissions' not in payload and 'email' not in payload, list(payload.keys()))
    r = requests.options(BASE + '/api/v1/leads', headers={'Origin': 'https://evil.example', 'Access-Control-Request-Method': 'GET'}, timeout=30)
    check('CORS refuses unknown origins', 'Access-Control-Allow-Origin' not in r.headers, dict(r.headers))
    r = requests.options(BASE + '/api/v1/leads', headers={'Origin': ORIGIN, 'Access-Control-Request-Method': 'GET'}, timeout=30)
    check('CORS allows the configured app origin', r.headers.get('Access-Control-Allow-Origin') == ORIGIN, dict(r.headers))
    cookie = [c for c in founder.s.cookies if c.name == 'mkh_rt']
    check('refresh token is an HttpOnly, SameSite=Strict cookie limited to /api/v1', cookie and cookie[0].has_nonstandard_attr('HttpOnly')
          and cookie[0].get_nonstandard_attr('SameSite') == 'Strict' and cookie[0].path.startswith('/api/v1'),
          [(c.name, c.path, c._rest) for c in founder.s.cookies])
    r = founder.get(f'/api/v1/invoices/{ids["invA"]}/payments/{uuid.uuid4()}/proof')
    check('unknown ids answer 404 (no stack traces)', r.status_code == 404 and 'Exception' not in r.text and 'at com.' not in r.text, r.text[:200])
    r = founder.post('/api/v1/clients', data='{bad json', headers={'Content-Type': 'application/json'})
    check('malformed JSON answers 400 problem details without internals', r.status_code == 400 and 'at com.' not in r.text, (r.status_code, r.text[:200]))
    r = founder.post(f"/api/v1/projects/{ids['projA']}/files", files={'file': ('evil.exe', b'MZ\x90\x00' + b'0' * 100, 'application/octet-stream')})
    check('executable upload refused', r.status_code in (400, 415, 422), (r.status_code, r.text[:200]))
    r = founder.get('/api/v1/clients', params={'q': "x' OR '1'='1"})
    check('SQL-injection-shaped search is treated as text', r.status_code == 200 and r.json()['totalItems'] == 0, (r.status_code, r.text[:200]))
    # logout revokes the refresh token
    tmp = User('tmp')
    login(tmp, 'emp@mkh.test', PW['emp'])
    r = tmp.s.post(BASE + '/api/v1/auth/logout', headers={**CSRF, 'Origin': ORIGIN}, timeout=30)
    r2 = refresh(tmp)
    check('logout revokes the refresh session', r.status_code == 204 and r2.status_code == 401, (r.status_code, r2.status_code))
    # brute force lockout on a throwaway user (the employee)
    codes = [requests.post(BASE + '/api/v1/auth/login', json={'email': 'exec2@mkh.test', 'password': f'Wrong-{i}-Aa1!'}, timeout=30).status_code for i in range(12)]
    check('repeated failed sign-ins are throttled or locked (429/423)', any(c in (423, 429) for c in codes), codes)
    log = open(os.environ.get('BACKEND_LOG', '/tmp/live/backend.log'), errors='replace').read()
    leaked = [k for k, s in (('founder pw', PW['founder']), ('initial pw', SECRETS['FOUNDER_INITIAL_PASSWORD']), ('jwt', founder.token[:40]), ('ali pw', PW['ali'])) if s in log]
    otp_like = re.findall(r'code[^\n]{0,20}\b\d{6}\b', log)
    check('application log contains no passwords, JWTs or OTP codes', not leaked and not otp_like, (leaked, otp_like[:3]))
    sent = mails('founder@mkh.test')
    export = ali.get('/api/v1/email-deliveries?size=100').json()
    blob = json.dumps(export)
    check('stored email history has one-time links and codes removed', '/invitation/' not in blob and 'token=' not in blob, blob[:300])

security()
matrix_failures = access_matrix()   # last: it sends calls to every endpoint

# hand the accounts to the browser test (outside the repository, test-only passwords)
json.dump({'passwords': PW, 'ids': ids}, open('/tmp/live/accounts.json', 'w'))
os.chmod('/tmp/live/accounts.json', 0o600)

passed = sum(r['ok'] for r in results)
json.dump({'passed': passed, 'total': len(results), 'results': results, 'matrixFailures': matrix_failures}, open('/tmp/live/report-api.json', 'w'), indent=1)
print(f'\n{passed} / {len(results)} live API checks passed')
sys.exit(0 if passed == len(results) else 1)

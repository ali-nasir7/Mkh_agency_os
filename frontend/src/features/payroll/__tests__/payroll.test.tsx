import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { server } from '@/test/server';
import { renderApp } from '@/test/render';
import { cents, monthLabel, payslipTotals } from '@/features/payroll/PayrollPages';

const founder = { id: 'f1', email: 'kashanmuhammad391@gmail.com', fullName: 'Founder', profile: 'FOUNDER', designation: null,
  permissions: ['PAYROLL_MANAGE', 'PAYSLIP_VIEW_OWN', 'SELF_SERVICE', 'INVOICE_MANAGE', 'FINANCE_VIEW'], mustChangePassword: false };
const employee = { id: 'e1', email: 'staff@mkh.test', fullName: 'Staff Member', profile: 'EMPLOYEE_STANDARD', designation: 'Designer',
  permissions: ['PAYSLIP_VIEW_OWN', 'SELF_SERVICE', 'WORK_VIEW_OWN'], mustChangePassword: false };

function signedIn(me: object) {
  server.use(http.post('/api/v1/auth/refresh', () => HttpResponse.json({ accessToken: 't' })), http.get('/api/v1/me', () => HttpResponse.json(me)));
}
function track() {
  const urls: string[] = [];
  server.events.on('request:start', ({ request }) => { urls.push(`${request.method} ${new URL(request.url).pathname}`); });
  return urls;
}

describe('payslip totals preview', () => {
  it('adds the reference figures exactly: 80,000 - 1,370 = 78,630', () => {
    const t = payslipTotals({ basicSalary: '50000', houseRent: '20000', conveyance: '5000', medical: '5000', overtime: '',
      incomeTax: '1000', eobi: '370', advanceRecovery: '', absentDeduction: '', otherDeductions: '' });
    expect(t).toEqual({ gross: 8_000_000, deductions: 137_000, net: 7_863_000, invalid: [] });
  });
  it('works in whole paisa and flags invalid amounts', () => {
    expect(cents('1250.5')).toBe(125050);
    expect(cents('0.01')).toBe(1);
    expect(cents('-5')).toBeNull();
    expect(cents('1.005')).toBeNull();
    expect(cents('12,000')).toBeNull();
  });
  it('labels months', () => expect(monthLabel('2026-10')).toBe('October 2026'));
});

describe('payroll access in the UI', () => {
  it('an employee sees only My payslips and is refused the payroll screen', async () => {
    signedIn(employee);
    server.use(http.get('/api/v1/me/payslips', () => HttpResponse.json([
      { id: 'p1', month: '2026-10', payDate: '2026-10-31', status: 'ISSUED', corrected: false, replaced: false, grossEarnings: 80000, totalDeductions: 1370, netPay: 78630, issuedAt: '2026-10-31T10:00:00Z' },
    ])));
    const urls = track();
    renderApp('/payslips');
    expect(await screen.findByRole('heading', { name: 'My payslips' }, { timeout: 10000 })).toBeInTheDocument();
    expect(await screen.findByText('October 2026')).toBeInTheDocument();
    expect(screen.getByText(/78,630/)).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Payroll' })).not.toBeInTheDocument();
    expect(urls.filter((u) => u.includes('/payroll/'))).toEqual([]);
    server.events.removeAllListeners();
  }, 20000);

  it('the payroll route is refused to an employee without PAYROLL_MANAGE', async () => {
    signedIn(employee);
    const urls = track();
    renderApp('/payroll');
    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Payroll' })).not.toBeInTheDocument());
    await new Promise((r) => setTimeout(r, 300));
    expect(urls.filter((u) => u.includes('/api/v1/payroll'))).toEqual([]);
    server.events.removeAllListeners();
  }, 20000);

  it('the Founder sees the payroll list', async () => {
    signedIn(founder);
    server.use(http.get('/api/v1/payroll/payslips', () => HttpResponse.json([])));
    renderApp('/payroll');
    expect(await screen.findByRole('heading', { name: 'Payroll' }, { timeout: 10000 })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /New payslip/ })).toBeInTheDocument();
  }, 20000);
});

const draftRow = { id: 'p1', employeeId: 'e1', employeeName: 'Kashan', employeeCode: 'EMP-001', designation: 'Designer', department: null, month: '2026-10',
  payDate: '2026-10-31', status: 'DRAFT', supersedesId: null, supersededById: null, correctionReason: null, totalDays: 31, absentDays: 0, paidDays: 31,
  bankName: 'HBL', paymentMode: 'Bank Transfer', basicSalary: 100000, houseRent: 0, conveyance: 0, medical: 0, overtime: 0, incomeTax: 0, eobi: 0,
  advanceRecovery: 0, absentDeduction: 0, otherDeductions: 0, grossEarnings: 100000, totalDeductions: 0, netPay: 100000, preparedByName: null,
  preparedByTitle: null, signatoryName: 'Muhammad Kashan Hamid', signatoryTitle: 'Founder', hasPdf: false, issuedAt: null, version: 1 };

describe('payroll actions with void endpoints (server answers 200 with an empty body)', () => {
  it('Issue succeeds without a JSON error', async () => {
    signedIn(founder);
    let issuedWith: unknown = null;
    server.use(
      http.get('/api/v1/payroll/payslips', () => HttpResponse.json([draftRow])),
      http.post('/api/v1/payroll/payslips/p1/issue', async ({ request }) => { issuedWith = await request.json(); return new HttpResponse(null, { status: 200 }); }),
    );
    renderApp('/payroll');
    await userEvent.click(await screen.findByRole('button', { name: 'Issue' }, { timeout: 10000 }));
    const dialog = await screen.findByRole('dialog');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Issue' }));
    expect(await screen.findByText(/Payslip issued/)).toBeInTheDocument();
    expect(issuedWith).toEqual({ version: 1 });
    expect(screen.queryByText(/JSON|Unexpected end/i)).not.toBeInTheDocument();
  }, 30000);

  it('Save draft (update) closes the drawer without a JSON error', async () => {
    signedIn(founder);
    let body: Record<string, unknown> | null = null;
    server.use(
      http.get('/api/v1/payroll/payslips', () => HttpResponse.json([draftRow])),
      http.put('/api/v1/payroll/payslips/p1', async ({ request }) => { body = (await request.json()) as Record<string, unknown>; return new HttpResponse(null, { status: 200 }); }),
    );
    renderApp('/payroll');
    await userEvent.click(await screen.findByRole('button', { name: 'Edit' }, { timeout: 10000 }));
    const house = await screen.findByLabelText('House rent allowance');
    await userEvent.type(house, '20000');
    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }));
    expect(await screen.findByText(/Draft saved/)).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByLabelText('House rent allowance')).not.toBeInTheDocument());
    expect(body!['houseRent']).toBe('20000');
    expect(body!['basicSalary']).toBe('100000');
    expect(body!['version']).toBe(1);
    expect(screen.queryByText(/JSON|Unexpected end/i)).not.toBeInTheDocument();
  }, 30000);
});

describe('editable invoice number', () => {
  it('sends the typed number with the draft', async () => {
    signedIn(founder);
    let body: Record<string, unknown> | null = null;
    server.use(
      http.get('/api/v1/clients/options', () => HttpResponse.json([{ id: 'c1', name: 'Client One' }])),
      http.get('/api/v1/settings/bank-accounts', () => HttpResponse.json([])),
      http.get('/api/v1/catalog/services', () => HttpResponse.json({ items: [], page: 0, size: 100, totalItems: 0, totalPages: 0 })),
      http.get('/api/v1/me/notifications', () => HttpResponse.json({ items: [], page: 0, size: 20, totalItems: 0, totalPages: 0, unread: 0 })),
      http.post('/api/v1/invoices', async ({ request }) => { body = (await request.json()) as Record<string, unknown>; return HttpResponse.json({ id: 'i1' }, { status: 201 }); }),
      http.get('/api/v1/invoices/i1', () => HttpResponse.json({}, { status: 404 })),
    );
    renderApp('/billing/invoices/new');
    const num = await screen.findByLabelText(/Invoice number/, {}, { timeout: 10000 });
    await userEvent.type(num, '276');
    expect(num).toHaveValue('276');
    await userEvent.selectOptions(screen.getByLabelText(/^Client/), 'c1');
    await userEvent.type(screen.getByLabelText('Line 1 description'), 'Website build');
    await userEvent.type(screen.getByLabelText('Line 1 unit price'), '1000');
    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }));
    await waitFor(() => expect(body).not.toBeNull());
    expect(body!['number']).toBe('276');
  }, 30000);
});

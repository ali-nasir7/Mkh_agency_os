import { useQuery } from '@tanstack/react-query';
import { Download, Plus } from 'lucide-react';
import { useMemo, useState } from 'react';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { ConfirmDialog, Drawer } from '@/components/ui/Dialog';
import { SelectField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { Status } from '@/components/ui/StatusBadge';
import { api, download } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { formatDate } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { pkr, type Amount } from '@/lib/money';

/*
 * Payroll V1 (V14): the Founder enters each month's lines of the approved payslip template; the server adds them up
 * (gross, deductions, net) and renders the PDF. No tax or salary rules are applied here or on the server.
 */

export const EARNINGS = [
  ['basicSalary', 'Basic salary'], ['houseRent', 'House rent allowance'], ['conveyance', 'Conveyance allowance'],
  ['medical', 'Medical allowance'], ['overtime', 'Overtime / bonus'],
] as const;
export const DEDUCTIONS = [
  ['incomeTax', 'Income tax'], ['eobi', 'EOBI (employee contribution)'], ['advanceRecovery', 'Advance / loan recovery'],
  ['absentDeduction', 'Absent / late deduction'], ['otherDeductions', 'Other deductions'],
] as const;
type MoneyKey = (typeof EARNINGS)[number][0] | (typeof DEDUCTIONS)[number][0];

export interface PayslipRow {
  id: string; employeeId: string; employeeName: string; employeeCode: string; designation: string; department: string | null; month: string; payDate: string;
  status: 'DRAFT' | 'ISSUED' | 'SUPERSEDED'; supersedesId: string | null; supersededById: string | null; correctionReason: string | null;
  totalDays: number; absentDays: number; paidDays: number; bankName: string | null; paymentMode: string;
  basicSalary: Amount; houseRent: Amount; conveyance: Amount; medical: Amount; overtime: Amount; incomeTax: Amount; eobi: Amount; advanceRecovery: Amount;
  absentDeduction: Amount; otherDeductions: Amount; grossEarnings: Amount; totalDeductions: Amount; netPay: Amount;
  preparedByName: string | null; preparedByTitle: string | null; signatoryName: string | null; signatoryTitle: string | null; hasPdf: boolean; issuedAt: string | null; version: number;
}
interface OwnRow { id: string; month: string; payDate: string; status: string; corrected: boolean; replaced: boolean; grossEarnings: Amount; totalDeductions: Amount; netPay: Amount; issuedAt: string }
interface EmployeeOption { id: string; name: string; code: string; designation: string }

/** "2026-10" -> "October 2026". */
function ymParts(ym: string): [number, number] {
  return [Number(ym.slice(0, 4)), Number(ym.slice(5, 7))];
}

export function monthLabel(ym: string): string {
  const [y, m] = ymParts(ym);
  return new Date(Date.UTC(y, m - 1, 1)).toLocaleDateString('en-GB', { month: 'long', year: 'numeric', timeZone: 'UTC' });
}

/** Whole cents of a typed amount; null when it is not a valid non-negative amount with at most 2 decimals. */
export function cents(v: string): number | null {
  const t = v.trim();
  if (t === '') return 0;
  if (!/^\d{1,12}(\.\d{1,2})?$/.test(t)) return null;
  const [whole, frac = ''] = t.split('.');
  return Number(whole) * 100 + Number(frac.padEnd(2, '0'));
}

/** Preview of the server's sums (PayslipFigures). The server recalculates on save; its figures are stored and printed. */
export function payslipTotals(values: Record<MoneyKey, string>): { gross: number; deductions: number; net: number; invalid: MoneyKey[] } {
  const invalid: MoneyKey[] = [];
  const sum = (keys: readonly (readonly [MoneyKey, string])[]) => keys.reduce((s, [k]) => { const c = cents(values[k]); if (c === null) { invalid.push(k); return s; } return s + c; }, 0);
  const gross = sum(EARNINGS);
  const deductions = sum(DEDUCTIONS);
  return { gross, deductions, net: gross - deductions, invalid };
}

const fromCents = (c: number) => pkr((c / 100).toFixed(2));
const thisMonth = () => new Date().toISOString().slice(0, 7);
const lastDay = (ym: string) => { const [y, m] = ymParts(ym); return new Date(Date.UTC(y, m, 0)).toISOString().slice(0, 10); };
const daysIn = (ym: string) => Number(lastDay(ym).slice(8, 10));
const str = (a: Amount) => (a === null || a === undefined || Number(a) === 0 ? '' : String(Number(a)));

export function PayrollPage() {
  const [month, setMonth] = useState('');
  const [status, setStatus] = useState('');
  const [editing, setEditing] = useState<PayslipRow | 'new' | null>(null);
  const [issuing, setIssuing] = useState<PayslipRow | null>(null);
  const [correcting, setCorrecting] = useState<PayslipRow | null>(null);
  const [deleting, setDeleting] = useState<PayslipRow | null>(null);
  const q = useQuery({ queryKey: ['payroll', month, status], queryFn: () => api<PayslipRow[]>('/payroll/payslips', { query: { month: month || undefined, status: status || undefined } }) });
  const inv = [['payroll']];
  const issue = useApiMutation((r: PayslipRow) => api(`/payroll/payslips/${r.id}/issue`, { method: 'POST', body: { version: r.version } }),
    { success: 'Payslip issued. The employee can now download it.', invalidate: inv, onSuccess: () => setIssuing(null) });
  const correct = useApiMutation((v: { row: PayslipRow; reason: string }) => api<{ id: string }>(`/payroll/payslips/${v.row.id}/corrections`, { method: 'POST', body: { reason: v.reason } }),
    { success: 'Correction draft created. Edit it, then issue it to replace the original.', invalidate: inv, onSuccess: () => setCorrecting(null) });
  const remove = useApiMutation((r: PayslipRow) => api(`/payroll/payslips/${r.id}`, { method: 'DELETE' }), { success: 'Draft deleted.', invalidate: inv, onSuccess: () => setDeleting(null) });

  const columns: Column<PayslipRow>[] = [
    { id: 'emp', header: 'Employee', cell: (r) => <div><p className="font-semibold">{r.employeeName}</p><p className="text-[13px] text-steel">{r.employeeCode} · {r.designation}</p></div> },
    { id: 'month', header: 'Month', cell: (r) => <div>{monthLabel(r.month)}{r.supersedesId && <p className="text-[13px] text-steel">Correction: {r.correctionReason}</p>}</div> },
    { id: 'pay', header: 'Pay date', cell: (r) => formatDate(r.payDate) },
    { id: 'net', header: 'Net pay', align: 'right', cell: (r) => <span className="font-semibold tabular-nums">{pkr(r.netPay)}</span> },
    { id: 's', header: 'Status', cell: (r) => <Status value={r.status} /> },
    { id: 'act', header: '', align: 'right', cell: (r) => <span className="flex justify-end gap-1">
      <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(`/payroll/payslips/${r.id}/pdf`)}>{r.status === 'DRAFT' ? 'Preview' : 'PDF'}</Button>
      {r.status === 'DRAFT' && <>
        <Button size="sm" variant="ghost" onClick={() => setEditing(r)}>Edit</Button>
        <Button size="sm" variant="ghost" onClick={() => setIssuing(r)}>Issue</Button>
        <Button size="sm" variant="ghost" onClick={() => setDeleting(r)}>Delete</Button>
      </>}
      {r.status === 'ISSUED' && <Button size="sm" variant="ghost" onClick={() => setCorrecting(r)}>Correct</Button>}
    </span> },
  ];

  return (
    <>
      <PageHeader title="Payroll" subtitle="Monthly payslips. Enter the figures, preview the PDF, then issue it to the employee. Issued payslips are corrected, never edited."
        actions={<Button variant="primary" icon={<Plus size={16} />} onClick={() => setEditing('new')}>New payslip</Button>} />
      <div className="mb-4 flex flex-wrap gap-4">
        <TextField label="Month" type="month" value={month} onChange={(e) => setMonth(e.target.value)} />
        <SelectField label="Status" value={status} onChange={(e) => setStatus(e.target.value)} placeholder="All"
          options={[{ value: 'DRAFT', label: 'Draft' }, { value: 'ISSUED', label: 'Issued' }, { value: 'SUPERSEDED', label: 'Superseded' }]} />
      </div>
      <DataTable caption="Payslips" columns={columns} rows={q.data} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        empty={{ title: 'No payslips yet.', message: 'Create the first one with New payslip.' }} />
      {editing && <PayslipForm existing={editing === 'new' ? undefined : editing} onClose={() => setEditing(null)} />}
      <ConfirmDialog open={!!issuing} onOpenChange={() => setIssuing(null)} title="Issue this payslip?" confirmLabel="Issue"
        message={issuing ? `${issuing.employeeName}, ${monthLabel(issuing.month)}: net pay ${pkr(issuing.netPay)}. The PDF is stored and the employee is notified.${issuing.supersedesId ? ' It replaces the payslip it corrects.' : ''} Issued payslips cannot be edited.` : ''}
        onConfirm={() => { if (issuing) issue.mutate(issuing); }} />
      <ReasonDialog open={!!correcting} onOpenChange={() => setCorrecting(null)} title="Correct an issued payslip" confirmLabel="Start correction" pending={correct.isPending}
        message="A new draft is created with the same figures. Fix it and issue it: the original is then marked superseded and kept for the record."
        label="What is being corrected?" onConfirm={(reason) => { if (correcting) correct.mutate({ row: correcting, reason }); }} />
      <ConfirmDialog open={!!deleting} onOpenChange={() => setDeleting(null)} title="Delete this draft?" destructive confirmLabel="Delete"
        message={deleting ? `${deleting.employeeName}, ${monthLabel(deleting.month)}.` : ''} onConfirm={() => { if (deleting) remove.mutate(deleting); }} />
    </>
  );
}

export function PayslipForm({ existing, onClose }: { existing?: PayslipRow; onClose: () => void }) {
  const employees = useQuery({ queryKey: ['payroll', 'employees'], queryFn: () => api<EmployeeOption[]>('/payroll/employees'), enabled: !existing });
  const initialMonth = existing?.month ?? thisMonth();
  const [f, setF] = useState({
    employeeId: existing?.employeeId ?? '', month: initialMonth, payDate: existing?.payDate ?? lastDay(initialMonth),
    totalDays: String(existing?.totalDays ?? daysIn(initialMonth)), absentDays: String(existing?.absentDays ?? 0),
    bankName: existing?.bankName ?? '', paymentMode: existing?.paymentMode ?? 'Bank Transfer',
    preparedByName: existing?.preparedByName ?? '', preparedByTitle: existing?.preparedByTitle ?? 'HR / Administration',
    signatoryName: existing?.signatoryName ?? 'Muhammad Kashan Hamid', signatoryTitle: existing?.signatoryTitle ?? 'Founder, MKH Digital Solution Pvt-Ltd',
  });
  const [m, setM] = useState<Record<MoneyKey, string>>(() => Object.fromEntries([...EARNINGS, ...DEDUCTIONS].map(([k]) => [k, existing ? str(existing[k]) : ''])) as Record<MoneyKey, string>);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const setMoney = (k: MoneyKey) => (e: { target: { value: string } }) => setM((x) => ({ ...x, [k]: e.target.value }));
  const totals = useMemo(() => payslipTotals(m), [m]);
  const save = useApiMutation(() => {
    const body = { ...f, totalDays: Number(f.totalDays), absentDays: Number(f.absentDays), ...Object.fromEntries(Object.entries(m).map(([k, v]) => [k, v.trim() || '0'])),
      bankName: f.bankName.trim() || null, preparedByName: f.preparedByName.trim() || null, preparedByTitle: f.preparedByTitle.trim() || null,
      signatoryName: f.signatoryName.trim() || null, signatoryTitle: f.signatoryTitle.trim() || null, version: existing?.version ?? 0 };
    return existing ? api(`/payroll/payslips/${existing.id}`, { method: 'PUT', body }) : api('/payroll/payslips', { method: 'POST', body });
  }, { success: 'Draft saved. Preview the PDF, then issue it.', invalidate: [['payroll']], silentError: true, onSuccess: onClose });

  const submit = () => {
    const e: Record<string, string> = {};
    if (!f.employeeId) e.employeeId = 'Choose the employee.';
    if (!/^\d{4}-\d{2}$/.test(f.month)) e.month = 'Choose the month.';
    if (!f.payDate) e.payDate = 'Enter the payment date.';
    const td = Number(f.totalDays); const ad = Number(f.absentDays);
    if (!Number.isInteger(td) || td < 1 || td > daysIn(f.month)) e.totalDays = `Between 1 and ${daysIn(f.month)}.`;
    if (!Number.isInteger(ad) || ad < 0 || ad > td) e.absentDays = 'Between 0 and the total days.';
    for (const k of totals.invalid) e[k] = 'Enter an amount like 50000 or 1250.50.';
    if (totals.net < 0) e.totalDeductions = 'Deductions are larger than the gross earnings.';
    setErrors(e); if (Object.keys(e).length) return;
    save.mutate(undefined, { onError: (er) => setErrors(er instanceof ApiError && er.fieldErrors.length ? Object.fromEntries(er.fieldErrors.map((x) => [x.field, x.message])) : { form: er.message }) });
  };

  return (
    <Drawer open onOpenChange={onClose} title={existing ? `Edit payslip, ${existing.employeeName}` : 'New payslip'}
      description={existing?.supersedesId ? `Correction: ${existing.correctionReason ?? ''}. Issuing it replaces the original payslip.` : 'Employee details are copied from the employee profile when you save.'}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={submit}>Save draft</Button></>}>
      <div className="flex flex-col gap-5">
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        <Section title="Employee and period">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            {existing ? <p className="text-[14px] sm:col-span-2">{existing.employeeName} ({existing.employeeCode}), {monthLabel(existing.month)}. The employee and month of a payslip cannot change.</p> : <>
              <SelectField label="Employee" required value={f.employeeId} onChange={set('employeeId')} error={errors.employeeId} placeholder="Choose"
                options={(employees.data ?? []).map((x) => ({ value: x.id, label: `${x.name} (${x.code}), ${x.designation}` }))} />
              <TextField label="Payroll month" type="month" required value={f.month} error={errors.month}
                onChange={(e) => { const v = e.target.value; setF((x) => ({ ...x, month: v, payDate: v ? lastDay(v) : x.payDate, totalDays: v ? String(daysIn(v)) : x.totalDays })); }} />
            </>}
            <TextField label="Payment date" type="date" required value={f.payDate} onChange={set('payDate')} error={errors.payDate} />
            <TextField label="Payment mode" value={f.paymentMode} onChange={set('paymentMode')} maxLength={40} />
            <TextField label="Bank (name only)" value={f.bankName} onChange={set('bankName')} maxLength={80} hint="No account number or IBAN is stored or printed." />
            <div className="grid grid-cols-2 gap-4">
              <TextField label="Total days" type="number" value={f.totalDays} onChange={set('totalDays')} error={errors.totalDays} />
              <TextField label="Absent / LOP days" type="number" value={f.absentDays} onChange={set('absentDays')} error={errors.absentDays} />
            </div>
          </div>
        </Section>
        <div className="grid grid-cols-1 gap-5 md:grid-cols-2">
          <Section title="Earnings (PKR)">
            <div className="flex flex-col gap-3">{EARNINGS.map(([k, label]) => <TextField key={k} label={label} inputMode="decimal" value={m[k]} onChange={setMoney(k)} error={errors[k]} placeholder="0" />)}</div>
          </Section>
          <Section title="Deductions (PKR)">
            <div className="flex flex-col gap-3">{DEDUCTIONS.map(([k, label]) => <TextField key={k} label={label} inputMode="decimal" value={m[k]} onChange={setMoney(k)} error={errors[k]} placeholder="0" />)}</div>
          </Section>
        </div>
        <dl className="grid grid-cols-3 gap-3 rounded-[6px] bg-wash p-4 text-[14px]" aria-label="Totals">
          <div><dt className="text-steel">Gross earnings</dt><dd className="font-semibold tabular-nums">{fromCents(totals.gross)}</dd></div>
          <div><dt className="text-steel">Total deductions</dt><dd className="font-semibold tabular-nums">{fromCents(totals.deductions)}</dd></div>
          <div><dt className="text-steel">Net pay</dt><dd className={`font-semibold tabular-nums ${totals.net < 0 ? 'text-mkh-red' : ''}`}>{fromCents(totals.net)}</dd></div>
        </dl>
        {errors.totalDeductions && <p role="alert" className="text-[14px] text-mkh-red">{errors.totalDeductions}</p>}
        <Section title="Signatures">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <TextField label="Prepared by" value={f.preparedByName} onChange={set('preparedByName')} maxLength={120} />
            <TextField label="Prepared by, title" value={f.preparedByTitle} onChange={set('preparedByTitle')} maxLength={120} />
            <TextField label="Authorized signatory" value={f.signatoryName} onChange={set('signatoryName')} maxLength={120} />
            <TextField label="Signatory title" value={f.signatoryTitle} onChange={set('signatoryTitle')} maxLength={120} />
          </div>
        </Section>
      </div>
    </Drawer>
  );
}

export function MyPayslipsPage() {
  const q = useQuery({ queryKey: ['me', 'payslips'], queryFn: () => api<OwnRow[]>('/me/payslips') });
  const columns: Column<OwnRow>[] = [
    { id: 'month', header: 'Month', cell: (r) => <div><p className="font-semibold">{monthLabel(r.month)}</p>
      {r.replaced && <p className="text-[13px] text-steel">Replaced by a corrected payslip</p>}{r.corrected && !r.replaced && <p className="text-[13px] text-steel">Corrected</p>}</div> },
    { id: 'pay', header: 'Paid on', cell: (r) => formatDate(r.payDate) },
    { id: 'gross', header: 'Gross', align: 'right', cell: (r) => <span className="tabular-nums">{pkr(r.grossEarnings)}</span> },
    { id: 'ded', header: 'Deductions', align: 'right', cell: (r) => <span className="tabular-nums">{pkr(r.totalDeductions)}</span> },
    { id: 'net', header: 'Net pay', align: 'right', cell: (r) => <span className="font-semibold tabular-nums">{pkr(r.netPay)}</span> },
    { id: 'act', header: '', align: 'right', cell: (r) => <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(`/me/payslips/${r.id}/pdf`)}>PDF</Button> },
  ];
  return (
    <>
      <PageHeader title="My payslips" subtitle="Your issued payslips. Only you and the Founder can see them." />
      <DataTable caption="My payslips" columns={columns} rows={q.data} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        empty={{ title: 'No payslips yet.', message: 'Issued payslips appear here.' }} />
    </>
  );
}

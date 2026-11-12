import { useQuery } from '@tanstack/react-query';
import { Download, Plus } from 'lucide-react';
import { useState } from 'react';
import { ListToolbar } from '@/components/common/ListToolbar';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { Drawer } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { PageHeader } from '@/components/ui/PageHeader';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, download, type Page } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { asOption, useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';
import { CURRENCY_OPTIONS, money, pkr, type Amount } from '@/lib/money';
import { P } from '@/lib/permissions';

const METHODS = ['BANK_TRANSFER', 'CARD', 'CASH', 'CHEQUE', 'ONLINE_TRANSFER', 'OTHER'];
interface Row { id: string; categoryId: string; categoryName: string; expenseDate: string; amount: Amount; currency: string; exchangeRateToPkr: Amount; amountPkr: Amount;
  paymentMethod: string; vendor: string | null; description: string; receiptFileId: string | null; status: string; createdBy: string; createdByName: string;
  approvedByName: string | null; rejectionReason: string | null; createdAt: string; version: number }

export function ExpensesPage() {
  const { can, me } = useAuth();
  const lp = useListParams({ field: 'date', direction: 'desc' });
  const categories = useOptions('/settings/expense-categories', asOption('name'));
  const [editing, setEditing] = useState<Row | 'new' | null>(null);
  const [rejecting, setRejecting] = useState<string | null>(null);
  const q = useQuery({ queryKey: ['expenses', lp.query], queryFn: () => api<Page<Row>>('/expenses', { query: lp.query }), placeholderData: (p) => p });
  const inv = [['expenses'], ['reports'], ['dashboard']];
  const approve = useApiMutation((id: string) => api(`/expenses/${id}/approve`, { method: 'POST' }), { success: 'Expense approved.', invalidate: inv });
  const reject = useApiMutation((reason: string) => api(`/expenses/${rejecting}/reject`, { method: 'POST', body: { reason } }), { success: 'Expense rejected.', invalidate: inv, onSuccess: () => setRejecting(null) });
  const approver = can(P.EXPENSE_APPROVE);
  const columns: Column<Row>[] = [
    { id: 'date', header: 'Date', sortField: 'date', cell: (r) => formatDate(r.expenseDate) },
    { id: 'desc', header: 'Expense', cell: (r) => <div><p className="font-semibold">{r.description}</p><p className="text-[13px] text-steel">{r.categoryName}{r.vendor ? ` · ${r.vendor}` : ''} · {humanize(r.paymentMethod)}</p></div> },
    { id: 's', header: 'Status', sortField: 'status', cell: (r) => <Status value={r.status} /> },
    { id: 'amt', header: 'Amount', align: 'right', cell: (r) => money(r.amount, r.currency) },
    { id: 'pkr', header: 'PKR', sortField: 'amount', align: 'right', cell: (r) => pkr(r.amountPkr) },
    { id: 'act', header: '', align: 'right', cell: (r) => (
      <span className="flex justify-end gap-1" onClick={(e) => e.stopPropagation()}>
        {r.receiptFileId && <Button size="sm" variant="ghost" onClick={() => void download(`/expenses/${r.id}/receipt`)}>Receipt</Button>}
        {approver && r.status === 'SUBMITTED' && <><Button size="sm" onClick={() => approve.mutate(r.id)}>Approve</Button><Button size="sm" variant="ghost" onClick={() => setRejecting(r.id)}>Reject</Button></>}
        {can(P.EXPENSE_MANAGE) && (approver || (r.status === 'SUBMITTED' && r.createdBy === me?.id)) && <Button size="sm" variant="ghost" onClick={() => setEditing(r)}>Edit</Button>}
      </span>) },
  ];
  return (
    <>
      <PageHeader title="Expenses" subtitle="Only approved expenses count in reports. Foreign-currency expenses keep the rate used."
        actions={<>
          <Button icon={<Download size={16} />} onClick={() => void download('/expenses/export', lp.query)}>Export</Button>
          {can(P.EXPENSE_MANAGE) && <Button variant="primary" icon={<Plus size={16} />} onClick={() => setEditing('new')}>Record expense</Button>}
        </>} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search description or vendor"
        filters={[
          { label: 'Status', value: lp.get('status'), options: ['SUBMITTED', 'APPROVED', 'REJECTED'].map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) },
          { label: 'Category', value: lp.get('categoryId'), options: categories.data ?? [], onChange: (v) => lp.set({ categoryId: v }) },
        ]} />
      <DataTable caption="Expenses" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        sort={lp.sort} onSortChange={lp.setSort} page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={{ title: 'No expenses recorded.', message: 'Record business costs here so reports show real profit.' }} />
      {editing && <ExpenseForm existing={editing === 'new' ? undefined : editing} categories={categories.data ?? []} onClose={() => setEditing(null)} />}
      <ReasonDialog open={rejecting !== null} onOpenChange={() => setRejecting(null)} title="Reject expense" confirmLabel="Reject" destructive pending={reject.isPending} onConfirm={(r) => reject.mutate(r)} />
    </>
  );
}

function ExpenseForm({ existing, categories, onClose }: { existing?: Row; categories: { value: string; label: string }[]; onClose: () => void }) {
  const [f, setF] = useState({ categoryId: existing?.categoryId ?? '', expenseDate: existing?.expenseDate ?? karachiToday(),
    amount: existing ? String(existing.amount) : '', currency: existing?.currency ?? 'PKR', exchangeRateToPkr: existing && existing.currency !== 'PKR' ? String(existing.exchangeRateToPkr) : '',
    paymentMethod: existing?.paymentMethod ?? 'BANK_TRANSFER', vendor: existing?.vendor ?? '', description: existing?.description ?? '' });
  const [receipt, setReceipt] = useState<File | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const save = useApiMutation(async () => {
    let receiptFileId = existing?.receiptFileId ?? null;
    if (receipt) { const fd = new FormData(); fd.append('file', receipt); receiptFileId = (await api<{ id: string }>('/expenses/receipts', { method: 'POST', body: fd })).id; }
    const body = { ...f, vendor: f.vendor.trim() || null, description: f.description.trim(), exchangeRateToPkr: f.currency === 'PKR' ? null : f.exchangeRateToPkr || null, receiptFileId, version: existing?.version ?? 0 };
    return existing ? api(`/expenses/${existing.id}`, { method: 'PUT', body }) : api('/expenses', { method: 'POST', body });
  }, { success: 'Expense saved.', invalidate: [['expenses'], ['reports'], ['dashboard']], silentError: true, onSuccess: onClose });
  return (
    <Drawer open onOpenChange={onClose} title={existing ? 'Edit expense' : 'Record expense'}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={() => {
        const e: Record<string, string> = {};
        if (!f.categoryId) e.categoryId = 'Choose a category.';
        if (!(Number(f.amount) > 0)) e.amount = 'Enter an amount above zero.';
        if (f.currency !== 'PKR' && !(Number(f.exchangeRateToPkr) > 0)) e.exchangeRateToPkr = 'Enter the PKR rate used.';
        if (!f.description.trim()) e.description = 'Describe the expense.';
        setErrors(e); if (Object.keys(e).length) return;
        save.mutate(undefined, { onError: (er) => setErrors(er instanceof ApiError && er.fieldErrors.length ? Object.fromEntries(er.fieldErrors.map((x) => [x.field, x.message])) : { form: er.message }) });
      }}>Save expense</Button></>}>
      <div className="flex flex-col gap-4">
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        <SelectField label="Category" required value={f.categoryId} onChange={set('categoryId')} options={categories} placeholder="Choose" error={errors.categoryId} />
        <TextAreaField label="Description" required rows={2} value={f.description} onChange={set('description')} error={errors.description} maxLength={1000} />
        <div className="grid grid-cols-2 gap-3">
          <TextField label="Date" type="date" value={f.expenseDate} onChange={set('expenseDate')} />
          <TextField label="Vendor" value={f.vendor} onChange={set('vendor')} maxLength={160} />
          <TextField label="Amount" required inputMode="decimal" value={f.amount} onChange={set('amount')} error={errors.amount} />
          <SelectField label="Currency" value={f.currency} onChange={set('currency')} options={CURRENCY_OPTIONS} />
          {f.currency !== 'PKR' && <TextField label={`PKR per 1 ${f.currency}`} required inputMode="decimal" value={f.exchangeRateToPkr} onChange={set('exchangeRateToPkr')} error={errors.exchangeRateToPkr} />}
          <SelectField label="Paid by" value={f.paymentMethod} onChange={set('paymentMethod')} options={METHODS.map((m) => ({ value: m, label: humanize(m) }))} />
        </div>
        <label className="flex flex-col gap-1.5 text-[13px] font-semibold">Receipt (PDF or image){existing?.receiptFileId && <span className="font-normal text-steel">A receipt is attached; choose a file to replace it.</span>}
          <input type="file" accept="application/pdf,image/png,image/jpeg,image/webp" className="text-[14px] font-normal" onChange={(e) => setReceipt(e.target.files?.[0] ?? null)} /></label>
      </div>
    </Drawer>
  );
}

function karachiToday(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Karachi' }).format(new Date());
}

import { useQuery } from '@tanstack/react-query';
import { Download, FileDown, Pencil, Plus, Send } from 'lucide-react';
import { useMemo, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { ListToolbar } from '@/components/common/ListToolbar';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Timeline, statusChange } from '@/components/common/Timeline';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { ConfirmDialog, Modal } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, download, type Page } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate, formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';
import { CURRENCY_OPTIONS, money, pkr, type Amount } from '@/lib/money';
import { P } from '@/lib/permissions';
import { calculate } from './calc';
import { DOCUMENT_NUMBER } from './documentNumber';
import { LineItemsEditor, TotalsPreview, newLine, toLineBody, validateLines, type EditableLine } from './LineItemsEditor';
import { useServiceOptions } from './useServices';

export const INVOICE_STATUSES = ['DRAFT', 'ISSUED', 'PARTIALLY_PAID', 'OVERDUE', 'PAID', 'CANCELLED'];
const METHODS = ['BANK_TRANSFER', 'ONLINE_TRANSFER', 'CASH', 'CHEQUE', 'OTHER'];

interface Row { id: string; number: string | null; clientId: string; clientName: string; invoiceType: string; currency: string; status: string; issueDate: string | null;
  dueDate: string | null; total: Amount; amountPaid: Amount; balanceDue: Amount; totalPkr: Amount; createdAt: string; version: number }
interface Line { id: string; lineNo: number; serviceId: string | null; description: string; quantity: Amount; unitPrice: Amount; discountAmount: Amount; taxRate: Amount;
  lineSubtotal: Amount; lineTax: Amount; lineTotal: Amount }
interface Detail { invoice: Row; projectId: string | null; retainerId: string | null; periodStart: string | null; periodEnd: string | null; sourceQuotationId: string | null;
  discountType: string | null; discountValue: Amount; subtotal: Amount; discountTotal: Amount; taxTotal: Amount; amountCredited: Amount; exchangeRateToPkrAtIssue: Amount;
  notes: string | null; paymentInstructions: string | null; bankAccountId: string | null; pdfFileId: string | null; cancelReason: string | null; lines: Line[];
  payments: { id: string; amount: Amount; currency: string; exchangeRateToPkr: Amount; amountPkr: Amount; paymentDate: string; method: string; reference: string | null;
    proofFileId: string | null; notes: string | null; recordedByName: string; recordedAt: string; voidedAt: string | null; voidReason: string | null }[];
  creditNotes: { id: string; number: string; amount: Amount; reason: string; issuedAt: string; pdfFileId: string | null }[];
  history: { fromStatus: string | null; toStatus: string; changedByName: string | null; changedAt: string; reason: string | null }[] }

export function InvoicesPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const lp = useListParams({ field: 'createdAt', direction: 'desc' });
  const q = useQuery({ queryKey: ['invoices', lp.query], queryFn: () => api<Page<Row>>('/invoices', { query: lp.query }), placeholderData: (p) => p });
  const columns: Column<Row>[] = [
    { id: 'n', header: 'Invoice', sortField: 'number', cell: (r) => <div><Link to={`/billing/invoices/${r.id}`} className="font-semibold hover:underline">{r.number ? `No. ${r.number}` : 'Draft'}</Link><p className="text-[13px] text-steel">{humanize(r.invoiceType)}</p></div> },
    { id: 'c', header: 'Client', sortField: 'client', cell: (r) => r.clientName },
    { id: 's', header: 'Status', cell: (r) => <Status value={r.status} /> },
    { id: 'i', header: 'Issued', sortField: 'issueDate', cell: (r) => formatDate(r.issueDate) },
    { id: 'd', header: 'Due', sortField: 'dueDate', cell: (r) => formatDate(r.dueDate) },
    { id: 't', header: 'Total', sortField: 'total', align: 'right', cell: (r) => money(r.total, r.currency) },
    { id: 'b', header: 'Balance', sortField: 'balance', align: 'right', cell: (r) => money(r.balanceDue, r.currency) },
  ];
  return (
    <>
      <PageHeader title="Invoices" subtitle="Drafts, issued invoices, payments and balances. Status follows payments and due dates automatically."
        actions={<>
          <Button icon={<Download size={16} />} onClick={() => void download('/invoices/export', lp.query)}>Export</Button>
          {can(P.INVOICE_MANAGE) && <Button variant="primary" icon={<Plus size={16} />} onClick={() => navigate('/billing/invoices/new')}>New invoice</Button>}
        </>} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search number or client"
        filters={[
          { label: 'Status', value: lp.get('status'), options: INVOICE_STATUSES.map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) },
          { label: 'Type', value: lp.get('type'), options: ['ONE_TIME', 'RETAINER', 'MANUAL'].map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ type: v }) },
        ]} />
      <DataTable caption="Invoices" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        sort={lp.sort} onSortChange={lp.setSort} onRowClick={(r) => navigate(`/billing/invoices/${r.id}`)} page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={{ title: 'No invoices here.', message: 'Invoices come from accepted quotations, retainers, or can be created by hand.' }} />
    </>
  );
}

export function InvoiceEditorPage() {
  const { id } = useParams();
  const [sp] = useSearchParams();
  const existing = useQuery({ queryKey: ['invoices', id], queryFn: () => api<Detail>(`/invoices/${id}`), enabled: !!id });
  if (id && existing.error) return <ErrorState error={existing.error} />;
  if (id && !existing.data) return <Skeleton className="h-96" />;
  return <InvoiceEditor detail={existing.data} clientId={sp.get('clientId') ?? undefined} />;
}

function InvoiceEditor({ detail, clientId }: { detail?: Detail; clientId?: string }) {
  const navigate = useNavigate();
  const inv = detail?.invoice;
  const services = useServiceOptions();
  const clients = useOptions('/clients/options', (r) => ({ value: String(r.id), label: String(r.name) }));
  const banks = useQuery({ queryKey: ['settings', 'banks'], queryFn: () => api<{ id: string; label: string; currency: string; active: boolean }[]>('/settings/bank-accounts') });
  const [f, setF] = useState({ clientId: inv?.clientId ?? clientId ?? '', currency: inv?.currency ?? 'USD', discountType: (detail?.discountType ?? '') as '' | 'AMOUNT' | 'PERCENT',
    discountValue: detail?.discountValue != null ? String(detail.discountValue) : '', notes: detail?.notes ?? '', paymentInstructions: detail?.paymentInstructions ?? '', bankAccountId: detail?.bankAccountId ?? '', number: inv?.number ?? '' });
  const [lines, setLines] = useState<EditableLine[]>(() => detail?.lines.length ? detail.lines.map((l) => newLine({ serviceId: l.serviceId ?? '', description: l.description,
    quantity: String(l.quantity), unitPrice: String(l.unitPrice), discountAmount: Number(l.discountAmount) ? String(l.discountAmount) : '', taxRate: String(l.taxRate) })) : [newLine()]);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const totals = useMemo(() => calculate(lines.map((l) => ({ ...l, taxRate: l.taxRate || '0' })), f.discountType, f.discountValue), [lines, f.discountType, f.discountValue]);
  const save = useApiMutation(() => {
    const body = { clientId: f.clientId, projectId: detail?.projectId ?? null, currency: f.currency, discountType: f.discountType || null, discountValue: f.discountType ? f.discountValue || '0' : null,
      lines: lines.map(toLineBody), notes: f.notes.trim() || null, paymentInstructions: f.paymentInstructions.trim() || null, bankAccountId: f.bankAccountId || null, number: f.number.trim() || null, version: inv?.version ?? 0 };
    return inv ? api(`/invoices/${inv.id}`, { method: 'PUT', body }).then(() => inv.id) : api<{ id: string }>('/invoices', { method: 'POST', body }).then((r) => r.id);
  }, { success: 'Draft saved.', invalidate: [['invoices']], silentError: true, onSuccess: (id) => navigate(`/billing/invoices/${id}`, { replace: true }) });
  const submit = () => {
    const e: Record<string, string> = {};
    if (!f.clientId) e.clientId = 'Choose the client.';
    if (f.number.trim() && !DOCUMENT_NUMBER.test(f.number.trim())) e.number = 'Use 1-20 letters, digits, - / _ or . (for example 276).';
    const le = validateLines(lines) ?? totals.error; if (le) e.lines = le;
    setErrors(e); if (Object.keys(e).length) return;
    save.mutate(undefined, { onError: (er) => setErrors(er instanceof ApiError && er.fieldErrors.length ? Object.fromEntries(er.fieldErrors.map((x) => [x.field.startsWith('lines') ? 'lines' : x.field, x.message])) : { form: er.message }) });
  };
  return (
    <>
      <PageHeader title={inv ? 'Edit draft invoice' : 'New invoice'} subtitle="Drafts can change freely. Issuing keeps the number below (or assigns the next one) and freezes the invoice."
        actions={<><Button onClick={() => navigate(-1)}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={submit}>Save draft</Button></>} />
      {errors.form && <p role="alert" className="mb-4 text-[14px] text-mkh-red">{errors.form}</p>}
      <div className="flex flex-col gap-6">
        <Section title="Client">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
            <SelectField label="Client" required value={f.clientId} onChange={set('clientId')} options={clients.data ?? []} placeholder="Choose" error={errors.clientId} />
            <SelectField label="Currency" value={f.currency} onChange={set('currency')} options={CURRENCY_OPTIONS} />
            <TextField label="Invoice number" value={f.number} onChange={set('number')} error={errors.number} maxLength={20} placeholder="Automatic"
              hint="Leave empty to use the next number automatically (Settings → Numbering). Printed exactly as entered." />
            <SelectField label="Receiving bank account (internal record, not printed on the PDF)" value={f.bankAccountId} onChange={set('bankAccountId')} placeholder="Default for the currency"
              options={(banks.data ?? []).filter((b) => b.active).map((b) => ({ value: b.id, label: `${b.label} (${b.currency})` }))} />
          </div>
        </Section>
        <Section title="Lines">
          <LineItemsEditor lines={lines} onChange={setLines} currency={f.currency} services={services.data ?? []} errors={errors.lines} />
          <div className="mt-6 grid grid-cols-1 gap-6 md:grid-cols-2">
            <div className="grid grid-cols-2 gap-3 self-start">
              <SelectField label="Invoice discount" value={f.discountType} onChange={set('discountType')} options={[{ value: 'PERCENT', label: 'Percent' }, { value: 'AMOUNT', label: 'Amount' }]} placeholder="None" />
              {f.discountType && <TextField label={f.discountType === 'PERCENT' ? 'Percent' : `Amount (${f.currency})`} inputMode="decimal" value={f.discountValue} onChange={set('discountValue')} />}
            </div>
            <TotalsPreview currency={f.currency} rows={[['Subtotal', totals.gross], ['Discount', -totals.discount], ['Tax', totals.tax], ['Total', totals.total]]} />
          </div>
        </Section>
        <Section title="Notes">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <TextAreaField label="Notes for the client" rows={3} value={f.notes} onChange={set('notes')} maxLength={5000} />
            <TextAreaField label="Payment instructions" rows={3} value={f.paymentInstructions} onChange={set('paymentInstructions')} maxLength={2000} />
          </div>
        </Section>
      </div>
    </>
  );
}

export function InvoiceDetailPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const navigate = useNavigate();
  const q = useQuery({ queryKey: ['invoices', id], queryFn: () => api<Detail>(`/invoices/${id}`) });
  const [dialog, setDialog] = useState<null | 'issue' | 'pay' | 'credit' | 'cancel' | 'delete' | 'void'>(null);
  const [voiding, setVoiding] = useState<string | null>(null);
  const [form, setForm] = useState<Record<string, string>>({});
  const [proof, setProof] = useState<File | null>(null);
  const [sendEmail, setSendEmail] = useState(true);
  const inv = [['invoices'], ['clients'], ['dashboard'], ['reports']];
  const close = () => { setDialog(null); setForm({}); setProof(null); };
  const f = (k: string) => form[k] ?? '';
  const setF = (k: string) => (e: { target: { value: string } }) => setForm((x) => ({ ...x, [k]: e.target.value }));

  const issue = useApiMutation(() => api(`/invoices/${id}/issue`, { method: 'POST', body: { issueDate: f('issueDate') || null, dueDate: f('dueDate') || null, exchangeRateToPkr: f('rate') || null, sendEmail, version: q.data?.invoice.version } }),
    { success: sendEmail ? 'Invoice issued and emailed with the PDF.' : 'Invoice issued.', invalidate: inv, onSuccess: close });
  const pay = useApiMutation(async () => {
    let proofFileId: string | null = null;
    if (proof) { const fd = new FormData(); fd.append('file', proof); proofFileId = (await api<{ id: string }>(`/invoices/${id}/payment-proofs`, { method: 'POST', body: fd })).id; }
    return api(`/invoices/${id}/payments`, { method: 'POST', body: { amount: f('amount'), paymentDate: f('paymentDate') || null, method: f('method') || 'BANK_TRANSFER', reference: f('reference') || null,
      exchangeRateToPkr: f('rate') || null, proofFileId, notes: f('notes') || null, sendEmail } });
  }, { success: 'Payment recorded.', invalidate: inv, onSuccess: close });
  const voidPay = useApiMutation((reason: string) => api(`/invoices/${id}/payments/${voiding}/void`, { method: 'POST', body: { reason } }), { success: 'Payment voided.', invalidate: inv, onSuccess: () => setVoiding(null) });
  const credit = useApiMutation(() => api(`/invoices/${id}/credit-notes`, { method: 'POST', body: { amount: f('amount'), reason: f('reason') } }), { success: 'Credit note issued.', invalidate: inv, onSuccess: close });
  const cancel = useApiMutation((reason: string) => api(`/invoices/${id}/cancel`, { method: 'POST', body: { reason } }), { success: 'Invoice cancelled.', invalidate: inv, onSuccess: close });
  const remove = useApiMutation(() => api(`/invoices/${id}`, { method: 'DELETE' }), { success: 'Draft deleted.', invalidate: inv, onSuccess: () => navigate('/billing/invoices') });
  const resend = useApiMutation(() => api(`/invoices/${id}/resend`, { method: 'POST' }), { success: 'Invoice emailed again.' });

  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const r = d.invoice;
  const foreign = r.currency !== 'PKR';
  const payable = ['ISSUED', 'PARTIALLY_PAID', 'OVERDUE'].includes(r.status);
  return (
    <>
      <PageHeader title={r.number ? `Invoice ${r.number}` : 'Draft invoice'} subtitle={`${r.clientName} · ${humanize(r.invoiceType)}${d.periodStart ? ` · ${formatDate(d.periodStart)} to ${formatDate(d.periodEnd)}` : ''}`}
        actions={<>
          <Button icon={<FileDown size={16} />} onClick={() => void download(`/invoices/${id}/pdf`)}>{d.pdfFileId ? 'PDF' : 'Preview PDF'}</Button>
          {can(P.INVOICE_MANAGE) && r.status === 'DRAFT' && <>
            <Button onClick={() => setDialog('delete')}>Delete</Button>
            <Button icon={<Pencil size={16} />} onClick={() => navigate(`/billing/invoices/${id}/edit`)}>Edit</Button>
            <Button variant="primary" icon={<Send size={16} />} onClick={() => { setSendEmail(true); setDialog('issue'); }}>Issue</Button>
          </>}
          {can(P.INVOICE_MANAGE) && payable && <Button loading={resend.isPending} onClick={() => resend.mutate(undefined)}>Email again</Button>}
          {can(P.CREDIT_NOTE_MANAGE) && payable && <Button onClick={() => setDialog('credit')}>Credit note</Button>}
          {can(P.INVOICE_MANAGE) && r.status !== 'DRAFT' && r.status !== 'CANCELLED' && Number(r.amountPaid) === 0 && Number(d.amountCredited) === 0 && <Button onClick={() => setDialog('cancel')}>Cancel invoice</Button>}
          {can(P.PAYMENT_MANAGE) && payable && <Button variant="primary" onClick={() => { setSendEmail(true); setForm({ amount: String(r.balanceDue), method: 'BANK_TRANSFER' }); setDialog('pay'); }}>Record payment</Button>}
        </>} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <div className="flex flex-col gap-6">
          <Section title="Lines">
            <table className="w-full text-[14px]">
              <thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Description</th><th className="pb-2 text-right">Qty</th><th className="pb-2 text-right">Price</th><th className="pb-2 text-right">Discount</th><th className="pb-2 text-right">Tax</th><th className="pb-2 text-right">Total</th></tr></thead>
              <tbody>{d.lines.map((l) => <tr key={l.id} className="border-t border-line"><td className="py-2">{l.description}</td><td className="py-2 text-right">{String(l.quantity)}</td><td className="py-2 text-right tabular-nums">{money(l.unitPrice, r.currency)}</td><td className="py-2 text-right tabular-nums">{Number(l.discountAmount) ? money(l.discountAmount, r.currency) : '—'}</td><td className="py-2 text-right">{String(l.taxRate)}%</td><td className="py-2 text-right tabular-nums">{money(l.lineTotal, r.currency)}</td></tr>)}</tbody>
            </table>
            <dl className="ml-auto mt-4 flex max-w-xs flex-col gap-1 text-[14px]">
              <div className="flex justify-between"><dt>Subtotal</dt><dd className="tabular-nums">{money(d.subtotal, r.currency)}</dd></div>
              {Number(d.discountTotal) > 0 && <div className="flex justify-between"><dt>Discount</dt><dd className="tabular-nums">−{money(d.discountTotal, r.currency)}</dd></div>}
              <div className="flex justify-between"><dt>Tax</dt><dd className="tabular-nums">{money(d.taxTotal, r.currency)}</dd></div>
              <div className="flex justify-between border-t border-line pt-1 font-extrabold"><dt>Total</dt><dd className="tabular-nums">{money(r.total, r.currency)}</dd></div>
              {Number(r.amountPaid) > 0 && <div className="flex justify-between"><dt>Paid</dt><dd className="tabular-nums">{money(r.amountPaid, r.currency)}</dd></div>}
              {Number(d.amountCredited) > 0 && <div className="flex justify-between"><dt>Credited</dt><dd className="tabular-nums">{money(d.amountCredited, r.currency)}</dd></div>}
              <div className="flex justify-between font-extrabold"><dt>Balance due</dt><dd className="tabular-nums">{money(r.balanceDue, r.currency)}</dd></div>
            </dl>
          </Section>
          <Section title={`Payments (${d.payments.length})`}>
            {d.payments.length === 0 ? <p className="text-[14px] text-steel">No payments recorded.</p> : (
              <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Date</th><th className="pb-2">Method</th><th className="pb-2 text-right">Amount</th>{foreign && <th className="pb-2 text-right">Rate</th>}<th className="pb-2 text-right">PKR</th><th className="pb-2" /></tr></thead>
                <tbody>{d.payments.map((p) => (
                  <tr key={p.id} className={`border-t border-line align-top ${p.voidedAt ? 'text-steel' : ''}`}>
                    <td className="py-2">{formatDate(p.paymentDate)}<p className="text-[12px] text-steel">{p.recordedByName}{p.reference ? ` · ref ${p.reference}` : ''}</p>{p.voidedAt && <p className="text-[12px]">Voided: {p.voidReason}</p>}</td>
                    <td className="py-2">{humanize(p.method)}</td>
                    <td className={`py-2 text-right tabular-nums ${p.voidedAt ? 'line-through' : ''}`}>{money(p.amount, p.currency)}</td>
                    {foreign && <td className="py-2 text-right tabular-nums">{String(p.exchangeRateToPkr)}</td>}
                    <td className={`py-2 text-right tabular-nums ${p.voidedAt ? 'line-through' : ''}`}>{pkr(p.amountPkr)}</td>
                    <td className="py-2 text-right">
                      {p.proofFileId && <Button size="sm" variant="ghost" onClick={() => void download(`/invoices/${id}/payments/${p.id}/proof`)}>Proof</Button>}
                      {!p.voidedAt && can(P.PAYMENT_MANAGE) && <Button size="sm" variant="ghost" onClick={() => setVoiding(p.id)}>Void</Button>}
                    </td>
                  </tr>))}</tbody></table>
            )}
          </Section>
          {d.creditNotes.length > 0 && <Section title="Credit notes">
            <ul className="divide-y divide-line">{d.creditNotes.map((c) => (
              <li key={c.id} className="flex items-center justify-between gap-3 py-2 text-[14px]"><span><span className="font-semibold">No. {c.number}</span> · {money(c.amount, r.currency)} · {c.reason} <span className="text-steel">· {formatDateTime(c.issuedAt)}</span></span>
                {c.pdfFileId && <Button size="sm" variant="ghost" onClick={() => void download(`/invoices/${id}/credit-notes/${c.id}/pdf`)}>PDF</Button>}</li>))}</ul>
          </Section>}
        </div>
        <div className="flex flex-col gap-6">
          <Section title="Details">
            <DetailList columns={1} items={[['Status', <Status value={r.status} />], ['Client', <Link className="underline" to={`/clients/${r.clientId}`}>{r.clientName}</Link>],
              ['Issued', formatDate(r.issueDate)], ['Due', formatDate(r.dueDate)], ['Currency', r.currency],
              ...(foreign && d.exchangeRateToPkrAtIssue ? [['PKR rate at issue', `${String(d.exchangeRateToPkrAtIssue)} (total ${pkr(r.totalPkr)})`] as [string, string]] : []),
              ...(d.sourceQuotationId ? [['From quotation', <Link className="underline" to={`/sales/quotations/${d.sourceQuotationId}`}>Open quotation</Link>] as [string, React.ReactNode]] : []),
              ...(d.retainerId ? [['Retainer', <Link className="underline" to={`/billing/retainers/${d.retainerId}`}>Open retainer</Link>] as [string, React.ReactNode]] : []),
              ...(d.cancelReason ? [['Cancelled because', d.cancelReason] as [string, string]] : [])]} />
          </Section>
          <Section title="History"><Timeline entries={d.history.map((h) => ({ at: h.changedAt, who: h.changedByName, text: statusChange(h.fromStatus, h.toStatus), note: h.reason }))} /></Section>
        </div>
      </div>

      <Modal open={dialog === 'issue'} onOpenChange={close} title="Issue invoice" description="Assigns the next invoice number and stores the PDF. The invoice cannot be edited afterwards."
        footer={<><Button onClick={close}>Cancel</Button><Button variant="primary" disabled={foreign && !f('rate')} loading={issue.isPending} onClick={() => issue.mutate(undefined)}>Issue invoice</Button></>}>
        <div className="flex flex-col gap-4">
          <div className="grid grid-cols-2 gap-3">
            <TextField label="Issue date" type="date" value={f('issueDate')} onChange={setF('issueDate')} hint="Defaults to today." />
            <TextField label="Due date" type="date" value={f('dueDate')} onChange={setF('dueDate')} hint="Defaults to the company term." />
          </div>
          {foreign && <TextField label={`PKR per 1 ${r.currency} on the issue date`} required inputMode="decimal" value={f('rate')} onChange={setF('rate')} hint="Used for reporting this invoice in PKR. It never changes later." />}
          <label className="flex items-center gap-2 text-[14px]"><input type="checkbox" checked={sendEmail} onChange={(e) => setSendEmail(e.target.checked)} /> Email the invoice PDF to the client</label>
        </div>
      </Modal>
      <Modal open={dialog === 'pay'} onOpenChange={close} title="Record payment" description={`Balance due: ${money(r.balanceDue, r.currency)}. Overpayments are refused.`}
        footer={<><Button onClick={close}>Cancel</Button><Button variant="primary" disabled={!f('amount') || (foreign && !f('rate'))} loading={pay.isPending} onClick={() => pay.mutate(undefined)}>Record payment</Button></>}>
        <div className="flex flex-col gap-4">
          <div className="grid grid-cols-2 gap-3">
            <TextField label={`Amount (${r.currency})`} required inputMode="decimal" value={f('amount')} onChange={setF('amount')} />
            <TextField label="Payment date" type="date" value={f('paymentDate')} onChange={setF('paymentDate')} hint="Defaults to today." />
            <SelectField label="Method" value={f('method')} onChange={setF('method')} options={METHODS.map((m) => ({ value: m, label: humanize(m) }))} />
            <TextField label="Reference" value={f('reference')} onChange={setF('reference')} maxLength={120} />
          </div>
          {foreign && <TextField label={`PKR received per 1 ${r.currency}`} required inputMode="decimal" value={f('rate')} onChange={setF('rate')} hint="The rate of this payment, stored with it permanently." />}
          <label className="flex flex-col gap-1.5 text-[13px] font-semibold">Proof (PDF or image, optional)<input type="file" accept="application/pdf,image/png,image/jpeg,image/webp" className="text-[14px] font-normal" onChange={(e) => setProof(e.target.files?.[0] ?? null)} /></label>
          <TextAreaField label="Notes" rows={2} value={f('notes')} onChange={setF('notes')} maxLength={1000} />
          <label className="flex items-center gap-2 text-[14px]"><input type="checkbox" checked={sendEmail} onChange={(e) => setSendEmail(e.target.checked)} /> Email a receipt to the client</label>
        </div>
      </Modal>
      <Modal open={dialog === 'credit'} onOpenChange={close} title="Issue credit note" description={`Reduces the balance (${money(r.balanceDue, r.currency)}). Numbered and stored as a PDF.`}
        footer={<><Button onClick={close}>Cancel</Button><Button variant="primary" disabled={!f('amount') || !f('reason').trim()} loading={credit.isPending} onClick={() => credit.mutate(undefined)}>Issue credit note</Button></>}>
        <div className="flex flex-col gap-4">
          <TextField label={`Amount (${r.currency})`} required inputMode="decimal" value={f('amount')} onChange={setF('amount')} />
          <TextAreaField label="Reason" required rows={2} value={f('reason')} onChange={setF('reason')} maxLength={500} />
        </div>
      </Modal>
      <ReasonDialog open={voiding !== null} onOpenChange={() => setVoiding(null)} title="Void payment" message="The payment stays on record, crossed out, and the balance goes back up." confirmLabel="Void payment" destructive pending={voidPay.isPending} onConfirm={(reason) => voidPay.mutate(reason)} />
      <ReasonDialog open={dialog === 'cancel'} onOpenChange={close} title="Cancel invoice" message="The number stays used and the invoice is kept as cancelled." confirmLabel="Cancel invoice" destructive pending={cancel.isPending} onConfirm={(reason) => cancel.mutate(reason)} />
      <ConfirmDialog open={dialog === 'delete'} onOpenChange={close} title="Delete this draft?" message="Drafts have no number yet." confirmLabel="Delete draft" destructive onConfirm={() => remove.mutate(undefined)} />
    </>
  );
}

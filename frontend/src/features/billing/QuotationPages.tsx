import { useQuery } from '@tanstack/react-query';
import { Copy, FileDown, Pencil, Plus, Send } from 'lucide-react';
import { useMemo, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { ListToolbar } from '@/components/common/ListToolbar';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { ConfirmDialog, Modal } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, download, type Page } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { asOption, useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';
import { CURRENCY_OPTIONS, money, type Amount } from '@/lib/money';
import { P } from '@/lib/permissions';
import { calculate } from './calc';
import { DOCUMENT_NUMBER } from './documentNumber';
import { LineItemsEditor, TotalsPreview, newLine, toLineBody, validateLines, type EditableLine } from './LineItemsEditor';
import { useServiceOptions } from './useServices';

const STATUSES = ['DRAFT', 'SENT', 'EXPIRED', 'REJECTED', 'CANCELLED', 'CONVERTED'];

interface Row { id: string; number: string | null; title: string; leadId: string | null; clientId: string | null; partyName: string | null; currency: string;
  status: string; issueDate: string | null; validUntil: string | null; totalOneTime: Amount; totalMonthly: Amount; createdAt: string; version: number }
interface Item { id: string; lineNo: number; serviceId: string | null; packageId: string | null; description: string; billingType: 'ONE_TIME' | 'MONTHLY'; quantity: Amount; unitPrice: Amount;
  discountAmount: Amount; taxRate: Amount; lineSubtotal: Amount; lineTax: Amount; lineTotal: Amount; retainerStartDate: string | null }
interface Detail { quotation: Row; discountType: string | null; discountValue: Amount; subtotalOneTime: Amount; subtotalMonthly: Amount; discountTotal: Amount;
  taxOneTime: Amount; taxMonthly: Amount; notes: string | null; terms: string | null; rejectionReason: string | null; pdfFileId: string | null; items: Item[];
  createdRecords: { id: string; kind: string; code: string }[] }

export function QuotationsPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const lp = useListParams({ field: 'createdAt', direction: 'desc' });
  const q = useQuery({ queryKey: ['quotations', lp.query], queryFn: () => api<Page<Row>>('/quotations', { query: lp.query }), placeholderData: (p) => p });
  const columns: Column<Row>[] = [
    { id: 'n', header: 'Quotation', sortField: 'number', cell: (r) => <div><Link to={`/sales/quotations/${r.id}`} className="font-semibold hover:underline">{r.number ? `No. ${r.number}` : 'Draft'}</Link><p className="text-[13px] text-steel">{r.title}</p></div> },
    { id: 'party', header: 'For', sortField: 'party', cell: (r) => <span>{r.partyName}{r.leadId && !r.clientId && <span className="text-steel"> (lead)</span>}</span> },
    { id: 's', header: 'Status', cell: (r) => <Status value={r.status} /> },
    { id: 'one', header: 'One-time', sortField: 'total', align: 'right', cell: (r) => Number(r.totalOneTime) ? money(r.totalOneTime, r.currency) : '—' },
    { id: 'mo', header: 'Monthly', align: 'right', cell: (r) => Number(r.totalMonthly) ? money(r.totalMonthly, r.currency) : '—' },
    { id: 'valid', header: 'Valid until', sortField: 'validUntil', cell: (r) => formatDate(r.validUntil) },
  ];
  return (
    <>
      <PageHeader title="Quotations" subtitle="Proposals for leads and clients. Accepting one creates the client, invoice, retainers and project."
        actions={can(P.QUOTATION_MANAGE) ? <Button variant="primary" icon={<Plus size={16} />} onClick={() => navigate('/sales/quotations/new')}>New quotation</Button> : undefined} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search number, title, client or lead"
        filters={[{ label: 'Status', value: lp.get('status'), options: STATUSES.map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) }]} />
      <DataTable caption="Quotations" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        sort={lp.sort} onSortChange={lp.setSort} onRowClick={(r) => navigate(`/sales/quotations/${r.id}`)} page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={{ title: 'No quotations yet.', message: 'Create one from a lead or a client.' }} />
    </>
  );
}

export function QuotationEditorPage() {
  const { id } = useParams();
  const [sp] = useSearchParams();
  const existing = useQuery({ queryKey: ['quotations', id], queryFn: () => api<Detail>(`/quotations/${id}`), enabled: !!id });
  if (id && existing.error) return <ErrorState error={existing.error} />;
  if (id && !existing.data) return <Skeleton className="h-96" />;
  return <QuotationEditor detail={existing.data} leadId={sp.get('leadId') ?? undefined} clientId={sp.get('clientId') ?? undefined} />;
}

function QuotationEditor({ detail, leadId, clientId }: { detail?: Detail; leadId?: string; clientId?: string }) {
  const navigate = useNavigate();
  const q = detail?.quotation;
  const services = useServiceOptions();
  const clients = useOptions('/clients/options', (r) => ({ value: String(r.id), label: String(r.name) }));
  const leads = useQuery({ queryKey: ['leads', 'open-options'], queryFn: () => api<Page<{ id: string; name: string; company: string | null }>>('/leads', { query: { status: ['NEW', 'CONTACTED', 'QUALIFIED', 'PROPOSAL_SENT', 'NEGOTIATION'], size: 100, sort: 'name,asc' } }) });
  const [party, setParty] = useState<'client' | 'lead'>(q?.leadId && !q.clientId ? 'lead' : leadId ? 'lead' : 'client');
  const [f, setF] = useState({ clientId: q?.clientId ?? clientId ?? '', leadId: q?.leadId ?? leadId ?? '', title: q?.title ?? '', currency: q?.currency ?? 'USD',
    discountType: (detail?.discountType ?? '') as '' | 'AMOUNT' | 'PERCENT', discountValue: detail?.discountValue != null ? String(detail.discountValue) : '',
    validUntil: q?.validUntil ?? '', notes: detail?.notes ?? '', terms: detail?.terms ?? '', number: q?.number ?? '' });
  const [lines, setLines] = useState<EditableLine[]>(() => detail?.items.length ? detail.items.map((i) => newLine({ serviceId: i.serviceId ?? '', description: i.description,
    billingType: i.billingType, quantity: String(i.quantity), unitPrice: String(i.unitPrice), discountAmount: Number(i.discountAmount) ? String(i.discountAmount) : '',
    taxRate: String(i.taxRate), retainerStartDate: i.retainerStartDate ?? '' })) : [newLine({ billingType: 'ONE_TIME' })]);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));

  const totals = useMemo(() => {
    const one = lines.filter((l) => l.billingType !== 'MONTHLY').map((l) => ({ ...l, taxRate: l.taxRate || '0' }));
    const mo = lines.filter((l) => l.billingType === 'MONTHLY').map((l) => ({ ...l, taxRate: l.taxRate || '0' }));
    return { one: calculate(one, f.discountType, f.discountValue), mo: calculate(mo, '', '') };
  }, [lines, f.discountType, f.discountValue]);

  const save = useApiMutation(() => {
    const body = { leadId: party === 'lead' ? f.leadId || null : null, clientId: party === 'client' ? f.clientId || null : null, title: f.title.trim(), currency: f.currency,
      discountType: f.discountType || null, discountValue: f.discountType ? f.discountValue || '0' : null, validUntil: f.validUntil || null,
      items: lines.map((l) => ({ ...toLineBody(l), packageId: null, billingType: l.billingType ?? 'ONE_TIME', retainerStartDate: l.billingType === 'MONTHLY' ? l.retainerStartDate || null : null })),
      notes: f.notes.trim() || null, terms: f.terms.trim() || null, number: f.number.trim() || null, version: q?.version ?? 0 };
    return q ? api(`/quotations/${q.id}`, { method: 'PUT', body }).then(() => q.id) : api<{ id: string }>('/quotations', { method: 'POST', body }).then((r) => r.id);
  }, { success: 'Quotation saved as a draft.', invalidate: [['quotations']], silentError: true, onSuccess: (id) => navigate(`/sales/quotations/${id}`, { replace: true }) });

  const submit = () => {
    const e: Record<string, string> = {};
    if (party === 'client' && !f.clientId) e.party = 'Choose the client.';
    if (party === 'lead' && !f.leadId) e.party = 'Choose the lead.';
    if (!f.title.trim()) e.title = 'Give the quotation a title.';
    if (f.number.trim() && !DOCUMENT_NUMBER.test(f.number.trim())) e.number = 'Use 1-20 letters, digits, - / _ or . (for example 276).';
    const le = validateLines(lines); if (le) e.lines = le;
    if (totals.one.error) e.lines = totals.one.error;
    setErrors(e); if (Object.keys(e).length) return;
    save.mutate(undefined, { onError: (er) => setErrors(er instanceof ApiError && er.fieldErrors.length ? Object.fromEntries(er.fieldErrors.map((x) => [x.field.startsWith('items') ? 'lines' : x.field, x.message])) : { form: er.message }) });
  };
  const hasMonthly = lines.some((l) => l.billingType === 'MONTHLY');

  return (
    <>
      <PageHeader title={q ? 'Edit quotation' : 'New quotation'} subtitle="Saved as a draft. Numbers are assigned when you send it."
        actions={<><Button onClick={() => navigate(-1)}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={submit}>Save draft</Button></>} />
      {errors.form && <p role="alert" className="mb-4 text-[14px] text-mkh-red">{errors.form}</p>}
      <div className="flex flex-col gap-6">
        <Section title="For">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
            <SelectField label="Quotation for" value={party} onChange={(e) => setParty(e.target.value as 'client' | 'lead')} options={[{ value: 'client', label: 'Existing client' }, { value: 'lead', label: 'Lead (not a client yet)' }]} />
            {party === 'client' ? <SelectField label="Client" required value={f.clientId} onChange={set('clientId')} options={clients.data ?? []} placeholder="Choose" error={errors.party} />
              : <SelectField label="Lead" required value={f.leadId} onChange={set('leadId')} options={(leads.data?.items ?? []).map((l) => ({ value: l.id, label: l.company ? `${l.company} (${l.name})` : l.name }))} placeholder="Choose" error={errors.party} />}
            <SelectField label="Currency" value={f.currency} onChange={set('currency')} options={CURRENCY_OPTIONS} />
            <div className="md:col-span-2"><TextField label="Title" required value={f.title} onChange={set('title')} error={errors.title} maxLength={200} placeholder="e.g. Website redesign and monthly SEO" /></div>
            <TextField label="Quotation number" value={f.number} onChange={set('number')} error={errors.number} maxLength={20} placeholder="Automatic"
              hint="Leave empty to use the next number automatically (Settings → Numbering). Printed exactly as entered." />
            <TextField label="Valid until" type="date" value={f.validUntil} onChange={set('validUntil')} hint="Defaults to the company validity period." />
          </div>
        </Section>
        <Section title="Lines">
          <LineItemsEditor lines={lines} onChange={setLines} currency={f.currency} services={services.data ?? []} monthly errors={errors.lines} />
          <div className="mt-6 grid grid-cols-1 gap-6 md:grid-cols-2">
            <div className="grid grid-cols-[1fr_1fr] gap-3 self-start">
              <SelectField label="Discount on one-time lines" value={f.discountType} onChange={set('discountType')} options={[{ value: 'PERCENT', label: 'Percent' }, { value: 'AMOUNT', label: 'Amount' }]} placeholder="None" />
              {f.discountType && <TextField label={f.discountType === 'PERCENT' ? 'Percent' : `Amount (${f.currency})`} inputMode="decimal" value={f.discountValue} onChange={set('discountValue')} />}
            </div>
            <div className="flex flex-col gap-4">
              <TotalsPreview currency={f.currency} rows={[['One-time subtotal', totals.one.gross], ['Discount', -totals.one.discount], ['Tax', totals.one.tax], ['One-time total', totals.one.total]]} />
              {hasMonthly && <TotalsPreview currency={f.currency} rows={[['Monthly subtotal', totals.mo.gross - totals.mo.discount], ['Tax', totals.mo.tax], ['Monthly total', totals.mo.total]]} />}
            </div>
          </div>
        </Section>
        <Section title="Notes and terms">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <TextAreaField label="Notes" rows={4} value={f.notes} onChange={set('notes')} maxLength={5000} />
            <TextAreaField label="Terms" rows={4} value={f.terms} onChange={set('terms')} maxLength={10000} />
          </div>
        </Section>
      </div>
    </>
  );
}

export function QuotationDetailPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const navigate = useNavigate();
  const q = useQuery({ queryKey: ['quotations', id], queryFn: () => api<Detail>(`/quotations/${id}`) });
  const [dialog, setDialog] = useState<null | 'send' | 'reject' | 'cancel' | 'accept' | 'delete'>(null);
  const [sendEmail, setSendEmail] = useState(true);
  const [accept, setAccept] = useState({ createProject: true, projectManagerId: '', projectStartDate: '' });
  const employees = useOptions('/employees/options', asOption('name'), dialog === 'accept');
  const inv = [['quotations'], ['leads'], ['clients'], ['invoices'], ['retainers'], ['projects']];
  const send = useApiMutation(() => api(`/quotations/${id}/send`, { method: 'POST', body: { sendEmail, version: q.data?.quotation.version } }), { success: sendEmail ? 'Quotation sent to the client with the PDF.' : 'Quotation numbered and marked sent.', invalidate: inv, onSuccess: () => setDialog(null) });
  const reject = useApiMutation((reason: string) => api(`/quotations/${id}/reject`, { method: 'POST', body: { reason } }), { success: 'Marked as rejected.', invalidate: inv, onSuccess: () => setDialog(null) });
  const cancel = useApiMutation(() => api(`/quotations/${id}/cancel`, { method: 'POST' }), { success: 'Quotation cancelled.', invalidate: inv, onSuccess: () => setDialog(null) });
  const remove = useApiMutation(() => api(`/quotations/${id}`, { method: 'DELETE' }), { success: 'Draft deleted.', invalidate: inv, onSuccess: () => navigate('/sales/quotations') });
  const duplicate = useApiMutation(() => api<{ id: string }>(`/quotations/${id}/duplicate`, { method: 'POST' }), { success: 'Copied to a new draft.', invalidate: inv, onSuccess: (r) => navigate(`/sales/quotations/${r.id}/edit`) });
  const convert = useApiMutation(() => api<{ clientId: string; invoiceId: string | null; retainerIds: string[]; projectId: string | null }>(`/quotations/${id}/accept`, { method: 'POST',
    body: { createProject: accept.createProject, projectManagerId: accept.projectManagerId || null, projectStartDate: accept.projectStartDate || null } }),
  { success: (r) => `Accepted. Created ${[r.invoiceId && 'a draft invoice', r.retainerIds.length && `${r.retainerIds.length} retainer(s)`, r.projectId && 'a project'].filter(Boolean).join(', ') || 'the client'}.`, invalidate: inv, onSuccess: () => setDialog(null) });

  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const r = d.quotation;
  const manage = can(P.QUOTATION_MANAGE);
  const open = r.status === 'SENT' || r.status === 'EXPIRED';
  return (
    <>
      <PageHeader title={r.number ? `Quotation ${r.number}` : 'Draft quotation'} subtitle={`${r.title} · ${r.partyName ?? ''}`}
        actions={<>
          <Button icon={<FileDown size={16} />} onClick={() => void download(`/quotations/${id}/pdf`)}>{d.pdfFileId ? 'PDF' : 'Preview PDF'}</Button>
          {manage && <Button icon={<Copy size={16} />} loading={duplicate.isPending} onClick={() => duplicate.mutate(undefined)}>Duplicate</Button>}
          {manage && r.status === 'DRAFT' && <>
            <Button onClick={() => setDialog('delete')}>Delete</Button>
            <Button icon={<Pencil size={16} />} onClick={() => navigate(`/sales/quotations/${id}/edit`)}>Edit</Button>
            <Button variant="primary" icon={<Send size={16} />} onClick={() => setDialog('send')}>Send</Button>
          </>}
          {manage && open && <><Button onClick={() => setDialog('reject')}>Mark rejected</Button><Button onClick={() => setDialog('cancel')}>Cancel</Button></>}
          {can(P.QUOTATION_CONVERT) && open && <Button variant="primary" onClick={() => setDialog('accept')}>Accept and convert</Button>}
        </>} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <Section title="Lines">
          <table className="w-full text-[14px]">
            <thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Description</th><th className="pb-2">Billing</th><th className="pb-2 text-right">Qty</th><th className="pb-2 text-right">Price</th><th className="pb-2 text-right">Tax</th><th className="pb-2 text-right">Total</th></tr></thead>
            <tbody>{d.items.map((i) => <tr key={i.id} className="border-t border-line"><td className="py-2">{i.description}</td><td className="py-2">{i.billingType === 'MONTHLY' ? 'Monthly' : 'One-time'}</td><td className="py-2 text-right">{String(i.quantity)}</td><td className="py-2 text-right tabular-nums">{money(i.unitPrice, r.currency)}</td><td className="py-2 text-right">{String(i.taxRate)}%</td><td className="py-2 text-right tabular-nums">{money(i.lineTotal, r.currency)}</td></tr>)}</tbody>
          </table>
          <dl className="ml-auto mt-4 flex max-w-xs flex-col gap-1 text-[14px]">
            {Number(d.discountTotal) > 0 && <div className="flex justify-between"><dt>Discount</dt><dd>{money(d.discountTotal, r.currency)}</dd></div>}
            {Number(r.totalOneTime) > 0 && <div className="flex justify-between font-extrabold"><dt>One-time total</dt><dd>{money(r.totalOneTime, r.currency)}</dd></div>}
            {Number(r.totalMonthly) > 0 && <div className="flex justify-between font-extrabold"><dt>Monthly total</dt><dd>{money(r.totalMonthly, r.currency)}</dd></div>}
          </dl>
        </Section>
        <div className="flex flex-col gap-6">
          <Section title="Details">
            <DetailList columns={1} items={[['Status', <Status value={r.status} />], ['For', r.clientId ? <Link className="underline" to={`/clients/${r.clientId}`}>{r.partyName}</Link> : r.leadId ? <Link className="underline" to={`/leads/${r.leadId}`}>{r.partyName} (lead)</Link> : r.partyName],
              ['Currency', r.currency], ['Issued', formatDate(r.issueDate)], ['Valid until', formatDate(r.validUntil)], ...(d.rejectionReason ? [['Rejected because', d.rejectionReason] as [string, string]] : [])]} />
          </Section>
          {d.createdRecords.length > 0 && <Section title="Created from this quotation">
            <ul className="flex flex-col gap-1 text-[14px]">{d.createdRecords.map((c) => <li key={c.id}><Link className="font-semibold underline" to={c.kind === 'INVOICE' ? `/billing/invoices/${c.id}` : c.kind === 'RETAINER' ? `/billing/retainers/${c.id}` : `/projects/${c.id}`}>{humanize(c.kind)} {c.code}</Link></li>)}</ul>
          </Section>}
          {(d.notes || d.terms) && <Section title="Notes and terms">{d.notes && <p className="whitespace-pre-wrap text-[14px]">{d.notes}</p>}{d.terms && <p className="mt-3 whitespace-pre-wrap text-[14px] text-steel">{d.terms}</p>}</Section>}
        </div>
      </div>

      <Modal open={dialog === 'send'} onOpenChange={() => setDialog(null)} title="Send quotation" description="Assigns the next quotation number, stores the PDF and, if you choose, emails it."
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" loading={send.isPending} onClick={() => send.mutate(undefined)}>Send</Button></>}>
        <label className="flex items-center gap-2 text-[14px]"><input type="checkbox" checked={sendEmail} onChange={(e) => setSendEmail(e.target.checked)} /> Email the PDF to the client or lead</label>
      </Modal>
      <Modal open={dialog === 'accept'} onOpenChange={() => setDialog(null)} title="Accept and convert"
        description="Creates the client (if this is for a lead), a draft invoice for one-time lines and one retainer per monthly line. Nothing is re-entered."
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" loading={convert.isPending} onClick={() => convert.mutate(undefined)}>Accept</Button></>}>
        <div className="flex flex-col gap-4">
          <label className="flex items-center gap-2 text-[14px]"><input type="checkbox" checked={accept.createProject} onChange={(e) => setAccept((a) => ({ ...a, createProject: e.target.checked }))} /> Also create a project</label>
          {accept.createProject && <>
            <SelectField label="Project manager" value={accept.projectManagerId} onChange={(e) => setAccept((a) => ({ ...a, projectManagerId: e.target.value }))} options={employees.data ?? []} placeholder="Assign later" />
            <TextField label="Project start" type="date" value={accept.projectStartDate} onChange={(e) => setAccept((a) => ({ ...a, projectStartDate: e.target.value }))} hint="Defaults to today." />
          </>}
        </div>
      </Modal>
      <ReasonDialog open={dialog === 'reject'} onOpenChange={() => setDialog(null)} title="Mark as rejected" optional confirmLabel="Mark rejected" pending={reject.isPending} onConfirm={(reason) => reject.mutate(reason)} />
      <ConfirmDialog open={dialog === 'cancel'} onOpenChange={() => setDialog(null)} title="Cancel this quotation?" message="The client can no longer accept it. You can duplicate it later." confirmLabel="Cancel quotation" destructive onConfirm={() => cancel.mutate(undefined)} />
      <ConfirmDialog open={dialog === 'delete'} onOpenChange={() => setDialog(null)} title="Delete this draft?" message="Drafts have no number yet, so nothing is lost from the sequence." confirmLabel="Delete draft" destructive onConfirm={() => remove.mutate(undefined)} />
    </>
  );
}

import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { ListToolbar } from '@/components/common/ListToolbar';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { Drawer, Modal } from '@/components/ui/Dialog';
import { SelectField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, type Page } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';
import { CURRENCY_OPTIONS, money, pkr, type Amount } from '@/lib/money';
import { P } from '@/lib/permissions';
import { useServiceOptions } from './useServices';

interface Row { id: string; code: string; clientId: string; clientName: string; title: string; currency: string; monthlyAmount: Amount; taxRate: Amount; billingDay: number;
  startDate: string; nextBillingDate: string | null; renewalDate: string | null; status: string; monthlyPkrEstimate: Amount; createdAt: string; version: number }
interface Detail { retainer: Row; serviceId: string | null; serviceName: string | null; sourceQuotationId: string | null; sourceQuotationNumber: string | null; cancelReason: string | null;
  invoices: { id: string; number: string | null; status: string; periodStart: string; periodEnd: string; total: Amount; balanceDue: Amount }[] }

export function RetainersPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const lp = useListParams({ field: 'next', direction: 'asc' });
  const [creating, setCreating] = useState(false);
  const q = useQuery({ queryKey: ['retainers', lp.query], queryFn: () => api<Page<Row>>('/retainers', { query: lp.query }), placeholderData: (p) => p });
  const columns: Column<Row>[] = [
    { id: 'title', header: 'Retainer', sortField: 'code', cell: (r) => <div><Link to={`/billing/retainers/${r.id}`} className="font-semibold hover:underline">{r.title}</Link><p className="text-[13px] text-steel">{r.code}</p></div> },
    { id: 'client', header: 'Client', sortField: 'client', cell: (r) => r.clientName },
    { id: 's', header: 'Status', cell: (r) => <Status value={r.status} /> },
    { id: 'amt', header: 'Monthly (before tax)', sortField: 'amount', align: 'right', cell: (r) => money(r.monthlyAmount, r.currency) },
    { id: 'next', header: 'Next billing', sortField: 'next', cell: (r) => formatDate(r.nextBillingDate) },
    { id: 'renew', header: 'Renewal', sortField: 'renewal', cell: (r) => formatDate(r.renewalDate) },
  ];
  return (
    <>
      <PageHeader title="Retainers" subtitle="Monthly services. A draft invoice is prepared before each billing date for review."
        actions={can(P.RETAINER_MANAGE) ? <Button variant="primary" icon={<Plus size={16} />} onClick={() => setCreating(true)}>New retainer</Button> : undefined} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search title, client or code"
        filters={[{ label: 'Status', value: lp.get('status'), options: ['ACTIVE', 'PAUSED', 'CANCELLED', 'ENDED'].map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) }]} />
      <DataTable caption="Retainers" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        sort={lp.sort} onSortChange={lp.setSort} onRowClick={(r) => navigate(`/billing/retainers/${r.id}`)} page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={{ title: 'No retainers yet.', message: 'Retainers are created from monthly quotation lines, or by hand here.' }} />
      {creating && <RetainerForm onClose={() => setCreating(false)} onSaved={(id) => navigate(`/billing/retainers/${id}`)} />}
    </>
  );
}

function RetainerForm({ onClose, onSaved, existing }: { onClose: () => void; onSaved: (id: string) => void; existing?: Detail }) {
  const r = existing?.retainer;
  const clients = useOptions('/clients/options', (x) => ({ value: String(x.id), label: String(x.name) }), !r);
  const services = useServiceOptions();
  const [f, setF] = useState({ clientId: r?.clientId ?? '', serviceId: existing?.serviceId ?? '', title: r?.title ?? '', currency: r?.currency ?? 'USD',
    monthlyAmount: r ? String(r.monthlyAmount) : '', taxRate: r ? String(r.taxRate) : '', billingDay: String(r?.billingDay ?? 1), startDate: r?.startDate ?? '', renewalDate: r?.renewalDate ?? '' });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const save = useApiMutation(() => r
    ? api(`/retainers/${r.id}`, { method: 'PUT', body: { title: f.title.trim(), monthlyAmount: f.monthlyAmount, taxRate: f.taxRate || null, billingDay: Number(f.billingDay), renewalDate: f.renewalDate || null, version: r.version } }).then(() => r.id)
    : api<{ id: string }>('/retainers', { method: 'POST', body: { clientId: f.clientId, serviceId: f.serviceId || null, title: f.title.trim(), currency: f.currency, monthlyAmount: f.monthlyAmount,
      taxRate: f.taxRate || null, billingDay: Number(f.billingDay), startDate: f.startDate || null, renewalDate: f.renewalDate || null } }).then((x) => x.id),
  { success: r ? 'Retainer updated. Changes apply to the next draft.' : 'Retainer created.', invalidate: [['retainers']], silentError: true, onSuccess: (id) => { onClose(); onSaved(id); } });
  return (
    <Drawer open onOpenChange={onClose} title={r ? 'Edit retainer' : 'New retainer'}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={() => {
        const e: Record<string, string> = {};
        if (!r && !f.clientId) e.clientId = 'Choose the client.';
        if (!f.title.trim()) e.title = 'Enter a title.';
        if (!(Number(f.monthlyAmount) > 0)) e.monthlyAmount = 'Enter a monthly amount above zero.';
        const day = Number(f.billingDay); if (!(day >= 1 && day <= 28)) e.billingDay = 'Choose a day from 1 to 28.';
        setErrors(e); if (Object.keys(e).length) return;
        save.mutate(undefined, { onError: (er) => setErrors(er instanceof ApiError && er.fieldErrors.length ? Object.fromEntries(er.fieldErrors.map((x) => [x.field, x.message])) : { form: er.message }) });
      }}>{r ? 'Save changes' : 'Create retainer'}</Button></>}>
      <div className="flex flex-col gap-4">
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        {!r && <SelectField label="Client" required value={f.clientId} onChange={set('clientId')} options={clients.data ?? []} placeholder="Choose" error={errors.clientId} />}
        {!r && <SelectField label="Service" value={f.serviceId} onChange={set('serviceId')} options={services.data ?? []} placeholder="Not linked" />}
        <TextField label="Title (shown on invoices)" required value={f.title} onChange={set('title')} error={errors.title} maxLength={200} />
        <div className="grid grid-cols-[1fr_120px] gap-3">
          <TextField label="Monthly amount before tax" required inputMode="decimal" value={f.monthlyAmount} onChange={set('monthlyAmount')} error={errors.monthlyAmount} />
          <SelectField label="Currency" value={f.currency} onChange={set('currency')} options={CURRENCY_OPTIONS} disabled={!!r} />
        </div>
        <div className="grid grid-cols-2 gap-3">
          <TextField label="Tax %" inputMode="decimal" value={f.taxRate} onChange={set('taxRate')} placeholder="Default" />
          <TextField label="Billing day (1–28)" type="number" min={1} max={28} value={f.billingDay} onChange={set('billingDay')} error={errors.billingDay} />
          {!r && <TextField label="Start date" type="date" value={f.startDate} onChange={set('startDate')} hint="Defaults to today." />}
          <TextField label="Renewal date" type="date" value={f.renewalDate} onChange={set('renewalDate')} hint="No drafts after this date until renewed." />
        </div>
      </div>
    </Drawer>
  );
}

export function RetainerDetailPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const navigate = useNavigate();
  const q = useQuery({ queryKey: ['retainers', id], queryFn: () => api<Detail>(`/retainers/${id}`) });
  const [dialog, setDialog] = useState<null | 'edit' | 'cancel' | 'renew'>(null);
  const [renewal, setRenewal] = useState('');
  const inv = [['retainers'], ['invoices']];
  const pause = useApiMutation(() => api(`/retainers/${id}/pause`, { method: 'POST' }), { success: 'Retainer paused. No drafts until resumed.', invalidate: inv });
  const resume = useApiMutation(() => api(`/retainers/${id}/resume`, { method: 'POST' }), { success: 'Retainer resumed.', invalidate: inv });
  const cancel = useApiMutation((reason: string) => api(`/retainers/${id}/cancel`, { method: 'POST', body: { reason } }), { success: 'Retainer cancelled.', invalidate: inv, onSuccess: () => setDialog(null) });
  const renew = useApiMutation(() => api(`/retainers/${id}/renew`, { method: 'POST', body: { renewalDate: renewal } }), { success: 'Renewal date extended.', invalidate: inv, onSuccess: () => setDialog(null) });
  const generate = useApiMutation(() => api<{ id: string }>(`/retainers/${id}/generate-draft`, { method: 'POST' }), { success: 'Draft invoice created.', invalidate: inv, onSuccess: (r) => navigate(`/billing/invoices/${r.id}`) });
  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const r = d.retainer; const manage = can(P.RETAINER_MANAGE);
  const open = r.status === 'ACTIVE' || r.status === 'PAUSED';
  return (
    <>
      <PageHeader title={r.title} subtitle={`${r.code} · ${r.clientName}`}
        actions={manage && open ? <>
          <Button onClick={() => setDialog('edit')}>Edit</Button>
          {r.status === 'ACTIVE' ? <Button loading={pause.isPending} onClick={() => pause.mutate(undefined)}>Pause</Button> : <Button loading={resume.isPending} onClick={() => resume.mutate(undefined)}>Resume</Button>}
          <Button onClick={() => { setRenewal(''); setDialog('renew'); }}>Renew</Button>
          <Button onClick={() => setDialog('cancel')}>Cancel retainer</Button>
          {r.status === 'ACTIVE' && <Button variant="primary" loading={generate.isPending} onClick={() => generate.mutate(undefined)}>Create next draft now</Button>}
        </> : undefined} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[1fr_2fr]">
        <Section title="Terms">
          <DetailList columns={1} items={[['Status', <Status value={r.status} />], ['Client', <Link className="underline" to={`/clients/${r.clientId}`}>{r.clientName}</Link>],
            ['Monthly amount', `${money(r.monthlyAmount, r.currency)} + ${String(r.taxRate)}% tax`], ...(r.currency !== 'PKR' && r.monthlyPkrEstimate != null ? [['About in PKR', `${pkr(r.monthlyPkrEstimate)} (latest payment rate)`] as [string, string]] : []),
            ['Billing day', `Day ${r.billingDay} of each month`], ['Started', formatDate(r.startDate)], ['Next billing', formatDate(r.nextBillingDate)], ['Renewal', formatDate(r.renewalDate)],
            ['Service', d.serviceName], ...(d.sourceQuotationId ? [['From quotation', <Link className="underline" to={`/sales/quotations/${d.sourceQuotationId}`}>No. {d.sourceQuotationNumber}</Link>] as [string, React.ReactNode]] : []),
            ...(d.cancelReason ? [['Cancelled because', d.cancelReason] as [string, string]] : [])]} />
        </Section>
        <Section title="Invoices">
          {d.invoices.length === 0 ? <p className="text-[14px] text-steel">No invoices yet. The first draft appears before the next billing date.</p> : (
            <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Invoice</th><th className="pb-2">Period</th><th className="pb-2">Status</th><th className="pb-2 text-right">Total</th><th className="pb-2 text-right">Balance</th></tr></thead>
              <tbody>{d.invoices.map((i) => <tr key={i.id} className="border-t border-line"><td className="py-2"><Link className="font-semibold hover:underline" to={`/billing/invoices/${i.id}`}>{i.number ?? 'Draft'}</Link></td><td className="py-2">{formatDate(i.periodStart)} – {formatDate(i.periodEnd)}</td><td className="py-2"><Status value={i.status} /></td><td className="py-2 text-right tabular-nums">{money(i.total, r.currency)}</td><td className="py-2 text-right tabular-nums">{money(i.balanceDue, r.currency)}</td></tr>)}</tbody></table>
          )}
        </Section>
      </div>
      {dialog === 'edit' && <RetainerForm existing={d} onClose={() => setDialog(null)} onSaved={() => undefined} />}
      <ReasonDialog open={dialog === 'cancel'} onOpenChange={() => setDialog(null)} title="Cancel retainer" message="No more drafts will be created. Existing invoices are not changed." confirmLabel="Cancel retainer" destructive pending={cancel.isPending} onConfirm={(reason) => cancel.mutate(reason)} />
      <Modal open={dialog === 'renew'} onOpenChange={() => setDialog(null)} title="Renew retainer"
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" disabled={!renewal} loading={renew.isPending} onClick={() => renew.mutate(undefined)}>Renew</Button></>}>
        <TextField label="New renewal date" type="date" value={renewal} onChange={(e) => setRenewal(e.target.value)} hint={`Current: ${formatDate(r.renewalDate)}`} />
      </Modal>
    </>
  );
}

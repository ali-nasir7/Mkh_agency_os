import { useQuery } from '@tanstack/react-query';
import { Download, Pencil, Plus, Upload } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { ListToolbar } from '@/components/common/ListToolbar';
import { Notes } from '@/components/common/Notes';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { ConfirmDialog, Drawer } from '@/components/ui/Dialog';
import { SelectField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status } from '@/components/ui/StatusBadge';
import { Tabs } from '@/components/ui/Tabs';
import { api, download, type Page } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';
import { CURRENCY_OPTIONS, money, pkr, type Amount } from '@/lib/money';
import { P } from '@/lib/permissions';
import { fileSize } from '@/features/projects/types';
import { PartnerForm } from '@/features/team/PartnerPages';

export interface ClientRow {
  id: string; clientCode: string; name: string; company: string | null; email: string | null; phone: string | null; country: string | null;
  defaultCurrency: string; status: string; portalAccounts: number; activeProjects: number; activeRetainers: number;
  outstandingPkr: Amount; createdAt: string; version: number;
}
interface Ref { id: string; code: string; name: string; status: string }
interface ClientDetail {
  client: ClientRow; addressLine1: string | null; addressLine2: string | null; city: string | null; postalCode: string | null; taxNumber: string | null; taxLabel: string | null;
  sourceLeadId: string | null; projects: Ref[]; retainers: Ref[];
  invoices: { id: string; number: string | null; status: string; issueDate: string | null; dueDate: string | null; currency: string; total: Amount; balanceDue: Amount }[];
  payments: { id: string; invoiceNumber: string; paymentDate: string; currency: string; amount: Amount; method: string; voided: boolean }[];
  notes: { id: string; authorName: string | null; body: string; createdAt: string }[];
  documents: ClientDocument[];
  portalAccounts: { id: string; fullName: string; email: string; status: string; lastLoginAt: string | null }[];
}
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const isClientId = (v: unknown): v is string => typeof v === 'string' && UUID_RE.test(v);

/** POST /clients returns a ClientDetail: the persisted id is nested at `client.id`, not top-level. Throws rather than return a missing id. */
export function createdClientId(r: unknown): string {
  const id = (r as { client?: { id?: unknown } } | null | undefined)?.client?.id;
  if (!isClientId(id)) throw new Error('The client was saved, but the server response did not include its id. Refresh the client list to open it.');
  return id;
}

interface ClientDocument { id: string; fileName: string; contentType: string; sizeBytes: number; uploadedBy: string | null; uploadedAt: string; sharedWithClient: boolean }

export function ClientsPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const lp = useListParams({ field: 'name', direction: 'asc' });
  const [creating, setCreating] = useState(false);
  const q = useQuery({ queryKey: ['clients', lp.query], queryFn: () => api<Page<ClientRow>>('/clients', { query: lp.query }), placeholderData: (p) => p });
  const finance = can(P.FINANCE_VIEW);
  const columns: Column<ClientRow>[] = [
    { id: 'name', header: 'Client', sortField: 'name', cell: (r) => <div><Link to={`/clients/${r.id}`} className="font-semibold hover:underline">{r.company ?? r.name}</Link><p className="text-[13px] text-steel">{r.clientCode}{r.company ? ` · ${r.name}` : ''}</p></div> },
    { id: 'status', header: 'Status', cell: (r) => <Status value={r.status} /> },
    { id: 'country', header: 'Country', cell: (r) => r.country ?? '—' },
    { id: 'currency', header: 'Currency', cell: (r) => r.defaultCurrency },
    { id: 'projects', header: 'Active projects', align: 'right', cell: (r) => r.activeProjects },
    { id: 'retainers', header: 'Retainers', align: 'right', cell: (r) => r.activeRetainers },
    ...(finance ? [{ id: 'outstanding', header: 'Outstanding', align: 'right' as const, cell: (r: ClientRow) => pkr(r.outstandingPkr) }] : []),
  ];
  return (
    <>
      <PageHeader title="Clients" subtitle="Everyone we work for, with their projects, invoices and payments."
        actions={can(P.CLIENT_MANAGE) ? <>
          <Button icon={<Download size={16} />} onClick={() => void download('/clients/export', lp.query)}>Export</Button>
          <Button variant="primary" icon={<Plus size={16} />} onClick={() => setCreating(true)}>New client</Button>
        </> : undefined} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search name, company, email or code"
        filters={[{ label: 'Status', value: lp.get('status'), options: [{ value: 'ACTIVE', label: 'Active' }, { value: 'INACTIVE', label: 'Inactive' }], onChange: (v) => lp.set({ status: v }) }]} />
      <DataTable caption="Clients" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        sort={lp.sort} onSortChange={lp.setSort} onRowClick={(r) => navigate(`/clients/${r.id}`)} page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={{ title: 'No clients yet.', message: 'Clients are created when a quotation is accepted or a lead is converted, or you can add one here.' }} />
      {creating && <ClientForm open onOpenChange={setCreating} onSaved={(id) => navigate(`/clients/${id}`)} />}
    </>
  );
}

export function ClientDetailPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const navigate = useNavigate();
  const [editing, setEditing] = useState(false);
  const [inviting, setInviting] = useState(false);
  const valid = isClientId(id);
  const q = useQuery({ queryKey: ['clients', id], queryFn: () => api<ClientDetail>(`/clients/${id}`), enabled: valid });
  const addNote = useApiMutation((v: { body: string; done: () => void }) => api(`/clients/${id}/notes`, { method: 'POST', body: { body: v.body } }),
    { success: 'Note added.', invalidate: [['clients', id]], onSuccess: (_r, v) => v.done() });
  if (!valid) return <ErrorState error={new Error('This client link is invalid.')} />;
  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const c = d.client;
  const manage = can(P.CLIENT_MANAGE);
  return (
    <>
      <PageHeader title={c.company ?? c.name} subtitle={`${c.clientCode}${c.company ? ` · ${c.name}` : ''}`}
        actions={<>
          {manage && <Button icon={<Pencil size={16} />} onClick={() => setEditing(true)}>Edit</Button>}
          {can(P.QUOTATION_MANAGE) && <Button onClick={() => navigate(`/sales/quotations/new?clientId=${c.id}`)}>New quotation</Button>}
          {can(P.INVOICE_MANAGE) && <Button onClick={() => navigate(`/billing/invoices/new?clientId=${c.id}`)}>New invoice</Button>}
          {can(P.PROJECT_MANAGE_ALL) && <Button variant="primary" onClick={() => navigate(`/projects/new?clientId=${c.id}`)}>New project</Button>}
        </>} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <Section title="Details">
          <DetailList items={[
            ['Status', <Status value={c.status} />], ['Billing currency', c.defaultCurrency], ['Email', c.email], ['Phone', c.phone],
            ['Address', [d.addressLine1, d.addressLine2, d.city, d.postalCode, c.country].filter(Boolean).join(', ')],
            ['Tax number', d.taxNumber ? `${d.taxLabel ?? 'Tax no.'} ${d.taxNumber}` : null], ['Portal accounts', String(d.portalAccounts.length)],
            ['Client since', formatDate(c.createdAt)],
            ...(d.sourceLeadId ? [['Source lead', <Link className="underline" to={`/leads/${d.sourceLeadId}`}>Open lead</Link>] as [string, React.ReactNode]] : []),
          ]} />
        </Section>
        <Section title="Summary">
          <DetailList columns={1} items={[['Active projects', c.activeProjects], ['Active retainers', c.activeRetainers], ...(can(P.FINANCE_VIEW) ? [['Outstanding', pkr(c.outstandingPkr)] as [string, string]] : [])]} />
        </Section>
      </div>
      <div className="mt-6">
        <Tabs tabs={[
          { value: 'projects', label: `Projects (${d.projects.length})`, content: <RefList rows={d.projects} to={(r) => `/projects/${r.id}`} empty="No projects yet." /> },
          ...(can(P.FINANCE_VIEW) ? [
            { value: 'invoices', label: `Invoices (${d.invoices.length})`, content: d.invoices.length === 0 ? <p className="text-[14px] text-steel">No invoices yet.</p> : (
              <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Invoice</th><th className="pb-2">Status</th><th className="pb-2">Issued</th><th className="pb-2">Due</th><th className="pb-2 text-right">Total</th><th className="pb-2 text-right">Balance</th></tr></thead>
                <tbody>{d.invoices.map((i) => <tr key={i.id} className="border-t border-line"><td className="py-2"><Link className="font-semibold hover:underline" to={`/billing/invoices/${i.id}`}>{i.number ?? 'Draft'}</Link></td><td className="py-2"><Status value={i.status} /></td><td className="py-2">{formatDate(i.issueDate)}</td><td className="py-2">{formatDate(i.dueDate)}</td><td className="py-2 text-right tabular-nums">{money(i.total, i.currency)}</td><td className="py-2 text-right tabular-nums">{money(i.balanceDue, i.currency)}</td></tr>)}</tbody></table>) },
            { value: 'payments', label: `Payments (${d.payments.length})`, content: d.payments.length === 0 ? <p className="text-[14px] text-steel">No payments yet.</p> : (
              <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Date</th><th className="pb-2">Invoice</th><th className="pb-2">Method</th><th className="pb-2 text-right">Amount</th></tr></thead>
                <tbody>{d.payments.map((p) => <tr key={p.id} className={`border-t border-line ${p.voided ? 'text-steel line-through' : ''}`}><td className="py-2">{formatDate(p.paymentDate)}</td><td className="py-2">{p.invoiceNumber}</td><td className="py-2">{p.method.replace(/_/g, ' ').toLowerCase()}</td><td className="py-2 text-right tabular-nums">{money(p.amount, p.currency)}</td></tr>)}</tbody></table>) },
            { value: 'retainers', label: `Retainers (${d.retainers.length})`, content: <RefList rows={d.retainers} to={(r) => `/billing/retainers/${r.id}`} empty="No retainers." /> },
          ] : []),
          { value: 'documents', label: `Documents (${d.documents.length})`, content: <ClientDocuments clientId={c.id} docs={d.documents} manage={manage} /> },
          { value: 'portal', label: `Portal accounts (${d.portalAccounts.length})`, content: (
            <div className="flex flex-col gap-3">
              <p className="text-[14px] text-steel">People from this client who sign in to the portal (Growth Partners). They see only this client’s projects, shared documents, invoices and payments.</p>
              {d.portalAccounts.length === 0 ? <p className="text-[14px] text-steel">No portal accounts yet.</p> : (
                <ul className="divide-y divide-line">{d.portalAccounts.map((a) => <li key={a.id} className="flex items-center justify-between py-2.5 text-[14px]">
                  <span><span className="font-semibold">{a.fullName}</span> <span className="text-steel">· {a.email} · last sign-in {a.lastLoginAt ? formatDate(a.lastLoginAt) : 'never'}</span></span><Status value={a.status} /></li>)}</ul>)}
              {can(P.GROWTH_PARTNER_MANAGE) && <div><Button size="sm" icon={<Plus size={14} />} onClick={() => setInviting(true)}>Invite to portal</Button></div>}
            </div>) },
          { value: 'notes', label: `Notes (${d.notes.length})`, content: <Notes canAdd={manage} items={d.notes.map((n) => ({ ...n, author: n.authorName }))} pending={addNote.isPending} onAdd={(body, done) => addNote.mutate({ body, done })} /> },
        ]} />
      </div>
      {editing && <ClientForm open client={d} onOpenChange={setEditing} onSaved={() => undefined} />}
      {inviting && <PartnerForm clients={[{ value: c.id, label: c.company ?? c.name }]} presetClientId={c.id} onClose={() => setInviting(false)} />}
    </>
  );
}

/** Client documents (C-35): contracts, briefs and the like. "Shared" makes a document visible in the client's portal (A-28). */
function ClientDocuments({ clientId, docs, manage }: { clientId: string; docs: ClientDocument[]; manage: boolean }) {
  const [share, setShare] = useState(false);
  const [removing, setRemoving] = useState<ClientDocument | null>(null);
  const inv = [['clients', clientId]];
  const upload = useApiMutation((f: File) => { const fd = new FormData(); fd.append('file', f); fd.append('shared', String(share)); return api(`/clients/${clientId}/documents`, { method: 'POST', body: fd }); },
    { success: share ? 'Document uploaded and shared with the client.' : 'Document uploaded (internal only).', invalidate: inv });
  const toggle = useApiMutation((d: ClientDocument) => api(`/clients/${clientId}/documents/${d.id}/sharing`, { method: 'POST', body: { shared: !d.sharedWithClient } }),
    { success: 'Sharing updated.', invalidate: inv });
  const remove = useApiMutation((d: ClientDocument) => api(`/clients/${clientId}/documents/${d.id}`, { method: 'DELETE' }), { success: 'Document deleted.', invalidate: inv, onSuccess: () => setRemoving(null) });
  return (
    <div className="flex flex-col gap-3">
      {manage && (
        <div className="flex flex-wrap items-center gap-4">
          <label className="inline-flex w-fit cursor-pointer items-center gap-2 rounded-[6px] border border-line px-3 py-1.5 text-[13px] font-semibold hover:bg-wash">
            <Upload size={14} /> Upload document<input type="file" className="sr-only" onChange={(e) => { const x = e.target.files?.[0]; if (x) upload.mutate(x); e.target.value = ''; }} />
          </label>
          <label className="inline-flex items-center gap-2 text-[14px]"><input type="checkbox" checked={share} onChange={(e) => setShare(e.target.checked)} /> Share with the client portal</label>
        </div>
      )}
      {docs.length === 0 ? <p className="text-[14px] text-steel">No documents yet.</p> : (
        <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">File</th><th className="pb-2">Uploaded</th><th className="pb-2">Portal</th><th className="pb-2" /></tr></thead>
          <tbody>{docs.map((d) => <tr key={d.id} className="border-t border-line">
            <td className="py-2"><button type="button" className="font-semibold hover:underline" onClick={() => void download(`/clients/${clientId}/documents/${d.id}`)}>{d.fileName}</button>
              <span className="text-steel"> · {fileSize(d.sizeBytes)}</span></td>
            <td className="py-2">{formatDate(d.uploadedAt)}{d.uploadedBy ? ` · ${d.uploadedBy}` : ''}</td>
            <td className="py-2">{d.sharedWithClient ? 'Shared' : 'Internal'}</td>
            <td className="py-2 text-right">{manage && <span className="flex justify-end gap-1">
              <Button size="sm" variant="ghost" onClick={() => toggle.mutate(d)}>{d.sharedWithClient ? 'Stop sharing' : 'Share'}</Button>
              <Button size="sm" variant="ghost" onClick={() => setRemoving(d)}>Delete</Button></span>}</td>
          </tr>)}</tbody></table>
      )}
      <ConfirmDialog open={!!removing} onOpenChange={() => setRemoving(null)} title="Delete this document?" message={`${removing?.fileName ?? ''} will be removed${removing?.sharedWithClient ? ' from the client portal too' : ''}.`}
        confirmLabel="Delete" destructive onConfirm={() => { if (removing) remove.mutate(removing); }} />
    </div>
  );
}

function RefList({ rows, to, empty }: { rows: Ref[]; to: (r: Ref) => string; empty: string }) {
  if (rows.length === 0) return <p className="text-[14px] text-steel">{empty}</p>;
  return <ul className="divide-y divide-line">{rows.map((r) => <li key={r.id} className="flex items-center justify-between py-2.5"><Link to={to(r)} className="text-[14px] font-semibold hover:underline">{r.code} · {r.name}</Link><Status value={r.status} /></li>)}</ul>;
}

function ClientForm({ open, onOpenChange, client, onSaved }: { open: boolean; onOpenChange: (o: boolean) => void; client?: ClientDetail; onSaved: (id: string) => void }) {
  const c = client?.client;
  const [f, setF] = useState({
    name: c?.name ?? '', company: c?.company ?? '', email: c?.email ?? '', phone: c?.phone ?? '', country: c?.country ?? '',
    addressLine1: client?.addressLine1 ?? '', addressLine2: client?.addressLine2 ?? '', city: client?.city ?? '', postalCode: client?.postalCode ?? '',
    taxNumber: client?.taxNumber ?? '', taxLabel: client?.taxLabel ?? '', defaultCurrency: c?.defaultCurrency ?? 'PKR', status: c?.status ?? 'ACTIVE',
  });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((p) => ({ ...p, [k]: e.target.value }));
  const body = () => Object.fromEntries(Object.entries(f).map(([k, v]) => [k, v.trim() === '' ? null : v.trim()]));
  const save = useApiMutation(() => c ? api<{ id: string }>(`/clients/${c.id}`, { method: 'PUT', body: { ...body(), version: c.version } }).then(() => ({ id: c.id }))
    : api<ClientDetail>('/clients', { method: 'POST', body: { ...body(), version: 0 } }).then((r) => ({ id: createdClientId(r) })),
  { success: c ? 'Client updated.' : 'Client created.', invalidate: [['clients']], silentError: true, onSuccess: (r) => { onOpenChange(false); onSaved(r.id); } });
  return (
    <Drawer open={open} onOpenChange={onOpenChange} title={c ? 'Edit client' : 'New client'}
      footer={<><Button onClick={() => onOpenChange(false)}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={() => {
        setErrors({}); if (!f.name.trim()) { setErrors({ name: 'Enter the contact name.' }); return; }
        save.mutate(undefined, { onError: (e) => setErrors(e instanceof ApiError && e.fieldErrors.length ? Object.fromEntries(e.fieldErrors.map((x) => [x.field, x.message])) : { form: e.message }) });
      }}>{c ? 'Save changes' : 'Create client'}</Button></>}>
      <div className="flex flex-col gap-4">
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        <TextField label="Contact name" required value={f.name} onChange={set('name')} error={errors.name} maxLength={160} />
        <TextField label="Company" value={f.company} onChange={set('company')} maxLength={160} hint="Shown first on invoices when present." />
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <TextField label="Email" type="email" value={f.email} onChange={set('email')} error={errors.email} hint="Invoices and quotations are emailed here." />
          <TextField label="Phone" value={f.phone} onChange={set('phone')} maxLength={40} />
        </div>
        <TextField label="Address line 1" value={f.addressLine1} onChange={set('addressLine1')} maxLength={200} />
        <TextField label="Address line 2" value={f.addressLine2} onChange={set('addressLine2')} maxLength={200} />
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
          <TextField label="City" value={f.city} onChange={set('city')} maxLength={80} />
          <TextField label="Postal code" value={f.postalCode} onChange={set('postalCode')} maxLength={20} />
          <TextField label="Country" value={f.country} onChange={set('country')} maxLength={80} />
        </div>
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <TextField label="Tax label" value={f.taxLabel} onChange={set('taxLabel')} placeholder="NTN, GST, VAT…" maxLength={20} />
          <TextField label="Tax number" value={f.taxNumber} onChange={set('taxNumber')} maxLength={60} />
          <SelectField label="Billing currency" value={f.defaultCurrency} onChange={set('defaultCurrency')} options={CURRENCY_OPTIONS} />
          {c && <SelectField label="Status" value={f.status} onChange={set('status')} options={[{ value: 'ACTIVE', label: 'Active' }, { value: 'INACTIVE', label: 'Inactive' }]} />}
        </div>
      </div>
    </Drawer>
  );
}

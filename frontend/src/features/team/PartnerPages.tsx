import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router';
import { ListToolbar } from '@/components/common/ListToolbar';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { Drawer } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { PageHeader } from '@/components/ui/PageHeader';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, type Page } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { asOption, useOptions } from '@/lib/api/options';
import { formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';

/** A Growth Partner is a client's portal account (C-33): it belongs to exactly one client and sees only that client's work. */
export interface PartnerRow { id: string; fullName: string; email: string; phone: string | null; partnerCode: string; clientId: string; clientName: string;
  clientCode: string; status: string; lastLoginAt: string | null; createdAt: string; notes: string | null }

export function PartnersPage() {
  const lp = useListParams();
  const [editing, setEditing] = useState<PartnerRow | 'new' | null>(null);
  const [suspending, setSuspending] = useState<string | null>(null);
  const clients = useOptions('/clients/options', asOption('name'));
  const q = useQuery({ queryKey: ['partners', lp.query], queryFn: () => api<Page<PartnerRow>>('/growth-partners', { query: lp.query }), placeholderData: (p) => p });
  const inv = [['partners'], ['clients']];
  const suspend = useApiMutation((reason: string) => api(`/growth-partners/${suspending}/suspend`, { method: 'POST', body: { reason } }), { success: 'Portal access suspended.', invalidate: inv, onSuccess: () => setSuspending(null) });
  const reactivate = useApiMutation((id: string) => api(`/growth-partners/${id}/reactivate`, { method: 'POST' }), { success: 'Portal access restored.', invalidate: inv });
  const reinvite = useApiMutation((id: string) => api(`/growth-partners/${id}/reinvite`, { method: 'POST' }), { success: 'New setup link emailed.', invalidate: inv });
  const columns: Column<PartnerRow>[] = [
    { id: 'name', header: 'Person', cell: (r) => <div><p className="font-semibold">{r.fullName}</p><p className="text-[13px] text-steel">{r.email} · {r.partnerCode}</p></div> },
    { id: 'client', header: 'Client', cell: (r) => <Link className="hover:underline" to={`/clients/${r.clientId}`}>{r.clientName}</Link> },
    { id: 's', header: 'Portal access', cell: (r) => <Status value={r.status} /> },
    { id: 'login', header: 'Last sign-in', cell: (r) => (r.lastLoginAt ? formatDateTime(r.lastLoginAt) : 'Never') },
    { id: 'act', header: '', align: 'right', cell: (r) => <span className="flex justify-end gap-1">
      <Button size="sm" variant="ghost" onClick={() => setEditing(r)}>Edit</Button>
      {(r.status === 'INVITED' || r.status === 'PENDING_VERIFICATION') && <Button size="sm" variant="ghost" onClick={() => reinvite.mutate(r.id)}>Resend link</Button>}
      {r.status === 'ACTIVE' && <Button size="sm" variant="ghost" onClick={() => setSuspending(r.id)}>Suspend</Button>}
      {r.status === 'SUSPENDED' && <Button size="sm" variant="ghost" onClick={() => reactivate.mutate(r.id)}>Reactivate</Button>}
    </span> },
  ];
  return (
    <>
      <PageHeader title="Growth Partners" subtitle="Client portal accounts. Each one sees only its own client's projects, documents, invoices and payments."
        actions={<Button variant="primary" icon={<Plus size={16} />} onClick={() => setEditing('new')}>Invite to portal</Button>} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search name, email, client or code"
        filters={[
          { label: 'Client', value: lp.get('clientId'), options: clients.data ?? [], onChange: (v) => lp.set({ clientId: v }) },
          { label: 'Access', value: lp.get('status'), options: ['INVITED', 'ACTIVE', 'SUSPENDED', 'DEACTIVATED'].map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) },
        ]} />
      <DataTable caption="Growth Partners" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        page={q.data && { ...q.data, onPageChange: lp.setPage }} empty={{ title: 'No portal accounts yet.', message: 'Invite a person from a client. They will see only that client’s work.' }} />
      {editing && <PartnerForm existing={editing === 'new' ? undefined : editing} clients={clients.data ?? []} onClose={() => setEditing(null)} />}
      <ReasonDialog open={suspending !== null} onOpenChange={() => setSuspending(null)} title="Suspend portal access" optional confirmLabel="Suspend" destructive pending={suspend.isPending} onConfirm={(r) => suspend.mutate(r)} />
    </>
  );
}

export function PartnerForm({ existing, clients, presetClientId, onClose }: { existing?: PartnerRow; clients: { value: string; label: string }[]; presetClientId?: string; onClose: () => void }) {
  const [f, setF] = useState({ fullName: existing?.fullName ?? '', email: existing?.email ?? '', phone: existing?.phone ?? '', clientId: existing?.clientId ?? presetClientId ?? '', notes: existing?.notes ?? '' });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const n = (s: string) => (s.trim() === '' ? null : s.trim());
  const save = useApiMutation(() => existing
    ? api(`/growth-partners/${existing.id}`, { method: 'PUT', body: { fullName: f.fullName.trim(), phone: n(f.phone), notes: n(f.notes) } })
    : api('/growth-partners/invitations', { method: 'POST', body: { fullName: f.fullName.trim(), email: f.email.trim(), phone: n(f.phone), clientId: f.clientId } }),
  { success: existing ? 'Portal account updated.' : 'Invitation sent.', invalidate: [['partners'], ['clients']], silentError: true, onSuccess: onClose });
  return (
    <Drawer open onOpenChange={onClose} title={existing ? 'Edit portal account' : 'Invite to client portal'}
      description={existing ? undefined : 'The person receives a link to set a password. They will see only the chosen client’s projects, documents, invoices and payments.'}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={() => {
        const e: Record<string, string> = {};
        if (!f.fullName.trim()) e.fullName = 'Enter the full name.';
        if (!existing && !/^\S+@\S+\.\S+$/.test(f.email.trim())) e.email = 'Enter a valid email.';
        if (!existing && !f.clientId) e.clientId = 'Choose the client this person belongs to.';
        setErrors(e); if (Object.keys(e).length) return;
        save.mutate(undefined, { onError: (er) => setErrors(er instanceof ApiError && er.fieldErrors.length ? Object.fromEntries(er.fieldErrors.map((x) => [x.field, x.message])) : { form: er.message }) });
      }}>{existing ? 'Save' : 'Send invitation'}</Button></>}>
      <div className="flex flex-col gap-4">
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        {existing ? <p className="text-[14px]">Client: <span className="font-semibold">{existing.clientName}</span>. The client of an account never changes; invite a new account instead.</p>
          : <SelectField label="Client" required value={f.clientId} onChange={set('clientId')} options={clients} placeholder="Choose a client" error={errors.clientId} />}
        <TextField label="Full name" required value={f.fullName} onChange={set('fullName')} error={errors.fullName} maxLength={120} />
        {!existing && <TextField label="Email" required type="email" value={f.email} onChange={set('email')} error={errors.email} />}
        <TextField label="Phone" value={f.phone} onChange={set('phone')} maxLength={40} />
        {existing && <TextAreaField label="Internal notes" value={f.notes} onChange={set('notes')} maxLength={2000} rows={3} hint="Never shown in the portal." />}
      </div>
    </Drawer>
  );
}

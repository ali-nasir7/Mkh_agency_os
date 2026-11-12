import { useQuery } from '@tanstack/react-query';
import { Download, Plus, Upload } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { ListToolbar } from '@/components/common/ListToolbar';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { ConfirmDialog, Drawer, Modal } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, download, type Page } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { asOption, useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate, formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';
import { P } from '@/lib/permissions';
import { fileSize } from '@/features/projects/types';

interface EmployeeRow { id: string; fullName: string; email: string; phone: string | null; employeeCode: string | null; designation: string | null; departmentId: string | null;
  department: string | null; accountStatus: string; accessLevel: string; employmentStatus: string | null; employmentType: string | null; joiningDate: string | null;
  openTasks: number; overdueTasks: number; activeProjects: number; lastLoginAt: string | null }
interface EmployeeDetail { employee: EmployeeRow; projects: { id: string; name: string; status: string; projectRole: string }[]; grants: string[];
  recentActivity: { action: string; entityType: string; entityId: string; occurredAt: string }[]; tasksDoneLast30Days: number; tasksDoneOnTimeLast30Days: number;
  attachments: { id: string; fileName: string; contentType: string; sizeBytes: number; uploadedAt: string }[] }

const TYPES = ['FULL_TIME', 'PART_TIME', 'CONTRACT', 'INTERN'];

export function EmployeesPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const lp = useListParams();
  const [inviting, setInviting] = useState(false);
  const q = useQuery({ queryKey: ['employees', lp.query], queryFn: () => api<Page<EmployeeRow>>('/employees', { query: lp.query }), placeholderData: (p) => p });
  const columns: Column<EmployeeRow>[] = [
    { id: 'name', header: 'Employee', cell: (r) => <div><Link to={`/team/employees/${r.id}`} className="font-semibold hover:underline">{r.fullName}</Link><p className="text-[13px] text-steel">{r.designation ?? '—'}{r.department ? ` · ${r.department}` : ''}</p></div> },
    { id: 'status', header: 'Account', cell: (r) => <Status value={r.accountStatus} /> },
    { id: 'tasks', header: 'Open tasks', align: 'right', cell: (r) => <span>{r.openTasks}{r.overdueTasks > 0 && <span className="text-mkh-red"> ({r.overdueTasks} late)</span>}</span> },
    { id: 'projects', header: 'Projects', align: 'right', cell: (r) => r.activeProjects },
    { id: 'login', header: 'Last sign-in', cell: (r) => r.lastLoginAt ? formatDateTime(r.lastLoginAt) : 'Never' },
  ];
  return (
    <>
      <PageHeader title="Employees" subtitle="Team accounts, roles and workload."
        actions={can(P.EMPLOYEE_ACCOUNT_MANAGE) ? <Button variant="primary" icon={<Plus size={16} />} onClick={() => setInviting(true)}>Invite employee</Button> : undefined} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search name, email or designation"
        filters={[{ label: 'Account', value: lp.get('status'), options: ['INVITED', 'PENDING_VERIFICATION', 'ACTIVE', 'SUSPENDED', 'DEACTIVATED'].map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) }]} />
      <DataTable caption="Employees" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        onRowClick={(r) => navigate(`/team/employees/${r.id}`)} page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={{ title: 'No employees yet.', message: 'Invite your first team member. They get a single-use setup link by email.' }} />
      {inviting && <EmployeeForm onClose={() => setInviting(false)} onSaved={(id) => navigate(`/team/employees/${id}`)} />}
    </>
  );
}

function EmployeeForm({ existing, onClose, onSaved }: { existing?: EmployeeRow; onClose: () => void; onSaved: (id: string) => void }) {
  const { can } = useAuth();
  const departments = useOptions('/settings/departments', asOption('name'));
  const [f, setF] = useState({ fullName: existing?.fullName ?? '', email: existing?.email ?? '', phone: existing?.phone ?? '', designation: existing?.designation ?? '',
    departmentId: existing?.departmentId ?? '', joiningDate: existing?.joiningDate ?? '', employmentType: existing?.employmentType ?? 'FULL_TIME',
    employmentStatus: existing?.employmentStatus ?? 'ACTIVE', accessLevel: 'STANDARD', notes: '' });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const n = (s: string) => (s.trim() === '' ? null : s.trim());
  const save = useApiMutation(() => existing
    ? api(`/employees/${existing.id}`, { method: 'PUT', body: { fullName: f.fullName.trim(), phone: n(f.phone), designation: f.designation.trim(), departmentId: n(f.departmentId), joiningDate: n(f.joiningDate),
      employmentStatus: f.employmentStatus, employmentType: f.employmentType, notes: n(f.notes) } }).then(() => existing.id)
    : api<{ id: string }>('/employees/invitations', { method: 'POST', body: { fullName: f.fullName.trim(), email: f.email.trim(), phone: n(f.phone), designation: f.designation.trim(),
      departmentId: n(f.departmentId), joiningDate: n(f.joiningDate), employmentType: f.employmentType, accessLevel: f.accessLevel } }).then((r) => r.id),
  { success: existing ? 'Employee updated.' : 'Invitation sent. The link expires and works once.', invalidate: [['employees']], silentError: true, onSuccess: (id) => { onClose(); onSaved(id); } });
  return (
    <Drawer open onOpenChange={onClose} title={existing ? 'Edit employee' : 'Invite employee'}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={() => {
        const e: Record<string, string> = {};
        if (!f.fullName.trim()) e.fullName = 'Enter the full name.';
        if (!existing && !/^\S+@\S+\.\S+$/.test(f.email.trim())) e.email = 'Enter a valid email.';
        if (!f.designation.trim()) e.designation = 'Enter the designation.';
        setErrors(e); if (Object.keys(e).length) return;
        save.mutate(undefined, { onError: (er) => setErrors(er instanceof ApiError && er.fieldErrors.length ? Object.fromEntries(er.fieldErrors.map((x) => [x.field, x.message])) : { form: er.message }) });
      }}>{existing ? 'Save changes' : 'Send invitation'}</Button></>}>
      <div className="flex flex-col gap-4">
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        <TextField label="Full name" required value={f.fullName} onChange={set('fullName')} error={errors.fullName} maxLength={120} />
        {!existing && <TextField label="Work email" type="email" required value={f.email} onChange={set('email')} error={errors.email} hint="The setup link is sent here. Email verification is required." />}
        <TextField label="Phone" value={f.phone} onChange={set('phone')} maxLength={40} />
        <TextField label="Designation" required value={f.designation} onChange={set('designation')} error={errors.designation} maxLength={80} placeholder="e.g. Senior Developer" />
        <div className="grid grid-cols-2 gap-3">
          <SelectField label="Department" value={f.departmentId} onChange={set('departmentId')} options={departments.data ?? []} placeholder="None" />
          <TextField label="Joining date" type="date" value={f.joiningDate} onChange={set('joiningDate')} />
          <SelectField label="Employment type" value={f.employmentType} onChange={set('employmentType')} options={TYPES.map((t) => ({ value: t, label: humanize(t) }))} />
          {existing && <SelectField label="Employment status" value={f.employmentStatus} onChange={set('employmentStatus')} options={['ACTIVE', 'ON_LEAVE', 'RESIGNED', 'TERMINATED'].map((t) => ({ value: t, label: humanize(t) }))} />}
          {!existing && can(P.ACCESS_MANAGE) && <SelectField label="Access level" value={f.accessLevel} onChange={set('accessLevel')} options={[{ value: 'STANDARD', label: 'Standard' }, { value: 'EXECUTIVE', label: 'Executive' }]}
            hint="Executive is reserved for the configured executive account; the server refuses it for anyone else." />}
        </div>
        {existing && <TextAreaField label="Notes" rows={2} value={f.notes} onChange={set('notes')} maxLength={2000} />}
        <p className="text-[13px] text-steel">CNIC and bank details are not collected (V1).</p>
      </div>
    </Drawer>
  );
}

export function EmployeeDetailPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const q = useQuery({ queryKey: ['employees', id], queryFn: () => api<EmployeeDetail>(`/employees/${id}`) });
  const grantable = useQuery({ queryKey: ['employees', 'grantable'], queryFn: () => api<{ code: string; description: string }[]>('/employees/grantable-permissions'), enabled: can(P.ACCESS_MANAGE) });
  const [dialog, setDialog] = useState<null | 'edit' | 'suspend' | 'grants'>(null);
  const [removing, setRemoving] = useState<{ id: string; fileName: string } | null>(null);
  const [grants, setGrants] = useState<Set<string>>(new Set());
  const inv = [['employees']];
  const suspend = useApiMutation((reason: string) => api(`/employees/${id}/suspend`, { method: 'POST', body: { reason } }), { success: 'Account suspended. Their sessions were ended.', invalidate: inv, onSuccess: () => setDialog(null) });
  const reactivate = useApiMutation(() => api(`/employees/${id}/reactivate`, { method: 'POST' }), { success: 'Account reactivated.', invalidate: inv });
  const reinvite = useApiMutation(() => api(`/employees/${id}/reinvite`, { method: 'POST' }), { success: 'A new setup link was emailed. The old one no longer works.', invalidate: inv });
  const saveGrants = useApiMutation(() => api(`/employees/${id}/permission-grants`, { method: 'PUT', body: { permissions: [...grants] } }), { success: 'Extra permissions saved. They apply immediately.', invalidate: inv, onSuccess: () => setDialog(null) });
  const attach = useApiMutation((f: File) => { const fd = new FormData(); fd.append('file', f); return api(`/employees/${id}/attachments`, { method: 'POST', body: fd }); },
    { success: 'Attachment uploaded.', invalidate: inv });
  const detach = useApiMutation((fileId: string) => api(`/employees/${id}/attachments/${fileId}`, { method: 'DELETE' }), { success: 'Attachment deleted.', invalidate: inv, onSuccess: () => setRemoving(null) });
  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const e = d.employee; const manage = can(P.EMPLOYEE_ACCOUNT_MANAGE);
  return (
    <>
      <PageHeader title={e.fullName} subtitle={`${e.designation ?? ''}${e.employeeCode ? ` · ${e.employeeCode}` : ''}`}
        actions={<>
          {manage && <Button onClick={() => setDialog('edit')}>Edit</Button>}
          {can(P.ACCESS_MANAGE) && e.accessLevel !== 'EXECUTIVE' && <Button onClick={() => { setGrants(new Set(d.grants)); setDialog('grants'); }}>Extra permissions</Button>}
          {manage && (e.accountStatus === 'INVITED' || e.accountStatus === 'PENDING_VERIFICATION') && <Button loading={reinvite.isPending} onClick={() => reinvite.mutate(undefined)}>Resend invitation</Button>}
          {manage && e.accountStatus === 'ACTIVE' && <Button onClick={() => setDialog('suspend')}>Suspend</Button>}
          {manage && e.accountStatus === 'SUSPENDED' && <Button variant="primary" loading={reactivate.isPending} onClick={() => reactivate.mutate(undefined)}>Reactivate</Button>}
        </>} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <Section title="Profile">
          <DetailList items={[['Account', <Status value={e.accountStatus} />], ['Access level', humanize(e.accessLevel)], ['Email', e.email], ['Phone', e.phone],
            ['Department', e.department], ['Employment', [e.employmentType && humanize(e.employmentType), e.employmentStatus && humanize(e.employmentStatus)].filter(Boolean).join(' · ')],
            ['Joined', formatDate(e.joiningDate)], ['Last sign-in', e.lastLoginAt ? formatDateTime(e.lastLoginAt) : 'Never'],
            ['Extra permissions', d.grants.length ? d.grants.map(humanize).join(', ') : 'None']]} />
        </Section>
        <Section title="Last 30 days">
          <DetailList columns={1} items={[['Open tasks', e.openTasks], ['Overdue tasks', e.overdueTasks], ['Tasks completed', d.tasksDoneLast30Days],
            ['Completed on time', d.tasksDoneLast30Days ? `${d.tasksDoneOnTimeLast30Days} (${Math.round((d.tasksDoneOnTimeLast30Days / d.tasksDoneLast30Days) * 100)}%)` : '—']]} />
        </Section>
        <Section title="Projects">
          {d.projects.length === 0 ? <p className="text-[14px] text-steel">Not on any project.</p> : (
            <ul className="divide-y divide-line">{d.projects.map((p) => <li key={p.id} className="flex items-center justify-between py-2"><Link className="text-[14px] font-semibold hover:underline" to={`/projects/${p.id}`}>{p.name}</Link><span className="flex items-center gap-2 text-[13px] text-steel">{humanize(p.projectRole)} <Status value={p.status} /></span></li>)}</ul>)}
        </Section>
        <Section title={`Attachments (${d.attachments.length})`}>
          {manage && (
            <div className="mb-3 flex flex-col gap-2">
              <p role="note" className="rounded-[6px] bg-wash p-2 text-[13px]">Contracts, offer letters and certificates only. Do not upload CNIC copies or bank details (IBAN): they are not collected in this version.</p>
              <label className="inline-flex w-fit cursor-pointer items-center gap-2 rounded-[6px] border border-line px-3 py-1.5 text-[13px] font-semibold hover:bg-wash">
                <Upload size={14} /> Upload attachment<input type="file" className="sr-only" onChange={(ev) => { const x = ev.target.files?.[0]; if (x) attach.mutate(x); ev.target.value = ''; }} />
              </label>
            </div>
          )}
          {d.attachments.length === 0 ? <p className="text-[14px] text-steel">No attachments.</p> : (
            <ul className="divide-y divide-line">{d.attachments.map((a) => (
              <li key={a.id} className="flex items-center justify-between gap-2 py-2 text-[14px]"><span className="truncate">{a.fileName} <span className="text-steel">· {fileSize(a.sizeBytes)} · {formatDate(a.uploadedAt)}</span></span>
                <span className="flex gap-1">
                  <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(`/employees/${id}/attachments/${a.id}`)}>Download</Button>
                  {manage && <Button size="sm" variant="ghost" onClick={() => setRemoving(a)}>Delete</Button>}</span></li>))}</ul>)}
        </Section>
        <Section title="Recent activity">
          {d.recentActivity.length === 0 ? <p className="text-[14px] text-steel">No recorded activity.</p> : (
            <ul className="flex flex-col gap-2 text-[14px]">{d.recentActivity.map((a, i) => <li key={i}>{humanize(a.action)} <span className="text-steel">· {humanize(a.entityType)} · {formatDateTime(a.occurredAt)}</span></li>)}</ul>)}
        </Section>
      </div>
      <ConfirmDialog open={!!removing} onOpenChange={() => setRemoving(null)} title="Delete this attachment?" message={removing?.fileName ?? ''} confirmLabel="Delete" destructive
        onConfirm={() => { if (removing) detach.mutate(removing.id); }} />
      {dialog === 'edit' && <EmployeeForm existing={e} onClose={() => setDialog(null)} onSaved={() => undefined} />}
      <ReasonDialog open={dialog === 'suspend'} onOpenChange={() => setDialog(null)} title="Suspend account" message="They are signed out everywhere and cannot sign in until reactivated." optional confirmLabel="Suspend" destructive pending={suspend.isPending} onConfirm={(r) => suspend.mutate(r)} />
      <Modal open={dialog === 'grants'} onOpenChange={() => setDialog(null)} title="Extra permissions" description="Added on top of the Standard employee profile. Founder-only permissions cannot be granted."
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" loading={saveGrants.isPending} onClick={() => saveGrants.mutate(undefined)}>Save</Button></>}>
        <ul className="flex max-h-80 flex-col gap-2 overflow-y-auto">{(grantable.data ?? []).map((g) => (
          <li key={g.code}><label className="flex items-start gap-2 text-[14px]"><input type="checkbox" className="mt-1" checked={grants.has(g.code)}
            onChange={(ev) => setGrants((s) => { const nx = new Set(s); if (ev.target.checked) nx.add(g.code); else nx.delete(g.code); return nx; })} />
            <span><span className="font-semibold">{humanize(g.code)}</span><br /><span className="text-steel">{g.description}</span></span></label></li>))}</ul>
      </Modal>
    </>
  );
}

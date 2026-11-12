import { useQuery } from '@tanstack/react-query';
import { ArrowRightLeft, Pencil, UserPlus } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { Notes } from '@/components/common/Notes';
import { Timeline, statusChange } from '@/components/common/Timeline';
import { Button } from '@/components/ui/Button';
import { Modal } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { Tabs } from '@/components/ui/Tabs';
import { api } from '@/lib/api/client';
import { asOption, useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { CURRENCY_OPTIONS, money } from '@/lib/money';
import { P } from '@/lib/permissions';
import { LeadForm, fromLocalInput, toLocalInput } from './LeadForm';
import { LEAD_STATUSES, type LeadDetail } from './types';

export function LeadDetailPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const navigate = useNavigate();
  const all = can(P.LEAD_MANAGE_ALL);
  const internal = all || can(P.LEAD_WORK_ASSIGNED);
  const key = ['leads', id];
  const q = useQuery({ queryKey: key, queryFn: () => api<LeadDetail>(`/leads/${id}`) });
  const [dialog, setDialog] = useState<null | 'edit' | 'status' | 'assign' | 'follow' | 'convert'>(null);
  const employees = useOptions('/employees/options', asOption('name'), all && dialog === 'assign');
  const [statusForm, setStatusForm] = useState({ status: '', note: '', lostReason: '' });
  const [assignee, setAssignee] = useState('');
  const [follow, setFollow] = useState('');
  const [currency, setCurrency] = useState('PKR');
  const inv = [['leads']];

  const changeStatus = useApiMutation(() => api(`/leads/${id}/status`, { method: 'POST', body: { status: statusForm.status, note: statusForm.note || null,
    lostReason: statusForm.status === 'LOST' ? statusForm.lostReason : null, version: q.data?.lead.version } }), { success: 'Status changed.', invalidate: inv, onSuccess: () => setDialog(null) });
  const assign = useApiMutation(() => api(`/leads/${id}/assign`, { method: 'POST', body: { employeeId: assignee || null } }), { success: 'Lead assigned.', invalidate: inv, onSuccess: () => setDialog(null) });
  const setFollowUp = useApiMutation(() => api(`/leads/${id}/follow-up`, { method: 'POST', body: { followUpAt: follow ? fromLocalInput(follow) : null } }), { success: 'Follow-up saved.', invalidate: inv, onSuccess: () => setDialog(null) });
  const convert = useApiMutation(() => api<{ clientId: string }>(`/leads/${id}/convert`, { method: 'POST', body: { currency } }),
    { success: 'Lead converted to a client.', invalidate: [['leads'], ['clients']], onSuccess: (r) => navigate(`/clients/${r.clientId}`) });
  const addNote = useApiMutation((v: { body: string; done: () => void }) => api(`/leads/${id}/notes`, { method: 'POST', body: { body: v.body } }),
    { success: 'Note added.', invalidate: inv, onSuccess: (_r, v) => v.done() });

  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const { lead, notes, history, possibleDuplicates } = q.data;
  const open = lead.status !== 'WON' && lead.status !== 'LOST';

  return (
    <>
      <PageHeader title={lead.name} subtitle={[lead.company, lead.email, lead.phone].filter(Boolean).join(' · ')}
        actions={internal ? <>
          <Button icon={<Pencil size={16} />} onClick={() => setDialog('edit')}>Edit</Button>
          {all && <Button icon={<UserPlus size={16} />} onClick={() => { setAssignee(lead.assignedEmployeeId ?? ''); setDialog('assign'); }}>Assign</Button>}
          <Button onClick={() => { setFollow(lead.followUpAt ? toLocalInput(lead.followUpAt) : ''); setDialog('follow'); }}>Follow-up</Button>
          {open && <Button onClick={() => { setStatusForm({ status: lead.status, note: '', lostReason: '' }); setDialog('status'); }}>Change status</Button>}
          {can(P.QUOTATION_MANAGE) && open && <Button onClick={() => navigate(`/sales/quotations/new?leadId=${lead.id}`)}>New quotation</Button>}
          {all && !lead.convertedClientId && lead.status !== 'LOST' && <Button variant="primary" icon={<ArrowRightLeft size={16} />} onClick={() => setDialog('convert')}>Convert to client</Button>}
        </> : undefined} />

      {possibleDuplicates.length > 0 && internal && (
        <div role="note" className="mb-6 rounded-[6px] border border-mkh-red bg-paper p-4 text-[14px]">
          <p className="font-semibold">Possible duplicates</p>
          <ul className="mt-1 list-disc pl-5">{possibleDuplicates.map((d) => <li key={d.id}><Link className="underline" to={`/leads/${d.id}`}>{d.name}</Link> — {d.reason} ({humanize(d.status)})</li>)}</ul>
        </div>
      )}

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <Section title="Details">
          <DetailList items={[
            ['Status', <Status value={lead.status} />], ['Priority', humanize(lead.priority)],
            ['Service needed', lead.requiredService], ['Estimated budget', lead.estimatedBudget != null ? money(lead.estimatedBudget, lead.budgetCurrency) : null],
            ['Source', lead.leadSource], ['Assigned to', lead.assignedEmployee ?? (internal ? 'Unassigned' : null)],
            ['Next follow-up', lead.followUpAt ? formatDateTime(lead.followUpAt) : null],
            ['Country', lead.country], ['Industry', lead.industry], ['Created', formatDateTime(lead.createdAt)],
            ...(lead.lostReason ? [['Lost reason', lead.lostReason] as [string, string]] : []),
            ...(lead.convertedClientId ? [['Client', <Link className="font-semibold underline" to={`/clients/${lead.convertedClientId}`}>Open client</Link>] as [string, React.ReactNode]] : []),
          ]} />
        </Section>
        <Section title="Status history">
          <Timeline entries={history.map((h) => ({ at: h.changedAt, who: h.changedBy, text: statusChange(h.fromStatus, h.toStatus), note: h.note }))} />
        </Section>
      </div>
      {internal && (
        <div className="mt-6">
          <Tabs tabs={[{ value: 'notes', label: `Notes (${notes.length})`, content: (
            <Notes items={notes} pending={addNote.isPending} onAdd={(body, done) => addNote.mutate({ body, done })} />
          ) }]} />
        </div>
      )}

      {dialog === 'edit' && <LeadForm open lead={lead} onOpenChange={() => setDialog(null)} onSaved={() => undefined} />}
      <Modal open={dialog === 'status'} onOpenChange={() => setDialog(null)} title="Change status"
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" loading={changeStatus.isPending}
          disabled={!statusForm.status || (statusForm.status === 'LOST' && !statusForm.lostReason.trim())} onClick={() => changeStatus.mutate(undefined)}>Save status</Button></>}>
        <div className="flex flex-col gap-4">
          <SelectField label="Status" value={statusForm.status} onChange={(e) => setStatusForm((s) => ({ ...s, status: e.target.value }))}
            options={LEAD_STATUSES.filter((s) => s !== 'WON').map((s) => ({ value: s, label: humanize(s) }))} hint="A lead becomes Won when it is converted to a client." />
          {statusForm.status === 'LOST' && <TextField label="Why was it lost?" required value={statusForm.lostReason} maxLength={300} onChange={(e) => setStatusForm((s) => ({ ...s, lostReason: e.target.value }))} />}
          <TextAreaField label="Note" rows={2} value={statusForm.note} maxLength={1000} onChange={(e) => setStatusForm((s) => ({ ...s, note: e.target.value }))} />
        </div>
      </Modal>
      <Modal open={dialog === 'assign'} onOpenChange={() => setDialog(null)} title="Assign lead" description="The employee is notified by email and in the app."
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" loading={assign.isPending} onClick={() => assign.mutate(undefined)}>Assign</Button></>}>
        <SelectField label="Employee" value={assignee} onChange={(e) => setAssignee(e.target.value)} options={employees.data ?? []} placeholder="Unassigned" />
      </Modal>
      <Modal open={dialog === 'follow'} onOpenChange={() => setDialog(null)} title="Next follow-up"
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" loading={setFollowUp.isPending} onClick={() => setFollowUp.mutate(undefined)}>Save</Button></>}>
        <TextField label="Date and time (Karachi)" type="datetime-local" value={follow} onChange={(e) => setFollow(e.target.value)} hint="Leave empty to clear the follow-up." />
      </Modal>
      <Modal open={dialog === 'convert'} onOpenChange={() => setDialog(null)} title="Convert to client"
        description="Creates the client record from this lead and marks the lead Won. Usually this happens by accepting a quotation."
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" loading={convert.isPending} onClick={() => convert.mutate(undefined)}>Create client</Button></>}>
        <SelectField label="Client's billing currency" value={currency} onChange={(e) => setCurrency(e.target.value)} options={CURRENCY_OPTIONS} />
      </Modal>
    </>
  );
}

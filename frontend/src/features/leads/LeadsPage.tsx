import { useQuery } from '@tanstack/react-query';
import { Columns3, Download, List, Plus, Upload } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { KanbanBoard } from '@/components/common/KanbanBoard';
import { ListToolbar } from '@/components/common/ListToolbar';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { PageHeader } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, download, type Page } from '@/lib/api/client';
import { asOption, useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate, formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';
import { money } from '@/lib/money';
import { P } from '@/lib/permissions';
import { LeadForm } from './LeadForm';
import { LEAD_STATUSES, PRIORITIES, type LeadRow } from './types';

const DEFAULT_SORT = { field: 'createdAt', direction: 'desc' as const };

export function LeadsPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const all = can(P.LEAD_MANAGE_ALL);
  const lp = useListParams(DEFAULT_SORT);
  const [creating, setCreating] = useState(false);
  const employees = useOptions('/employees/options', asOption('name'), all);
  const q = useQuery({ queryKey: ['leads', lp.query], queryFn: () => api<Page<LeadRow>>('/leads', { query: lp.query }), placeholderData: (p) => p });

  const columns: Column<LeadRow>[] = [
    { id: 'name', header: 'Lead', sortField: 'name', cell: (r) => <div><Link to={`/leads/${r.id}`} className="font-semibold hover:underline">{r.name}</Link>{r.company && <p className="text-[13px] text-steel">{r.company}</p>}</div> },
    { id: 'status', header: 'Status', sortField: 'status', cell: (r) => <Status value={r.status} /> },
    { id: 'priority', header: 'Priority', sortField: 'priority', cell: (r) => humanize(r.priority) },
    ...([
      { id: 'service', header: 'Service', cell: (r: LeadRow) => r.requiredService ?? '—' },
      { id: 'budget', header: 'Budget', sortField: 'estimatedBudget', align: 'right' as const, cell: (r: LeadRow) => money(r.estimatedBudget, r.budgetCurrency) },
      { id: 'owner', header: 'Assigned', cell: (r: LeadRow) => r.assignedEmployee ?? 'Unassigned' },
      { id: 'follow', header: 'Follow-up', sortField: 'followUpAt', cell: (r: LeadRow) => r.followUpAt ? formatDateTime(r.followUpAt) : '—' },
    ]),
    { id: 'created', header: 'Created', sortField: 'createdAt', cell: (r) => formatDate(r.createdAt) },
  ];

  return (
    <>
      <PageHeader title="Leads" subtitle="Every enquiry from first contact to won or lost."
        actions={<>
          <Button icon={<Columns3 size={16} />} onClick={() => navigate('/leads/board')}>Board</Button>
          {all && <Button icon={<Upload size={16} />} onClick={() => navigate('/leads/import')}>Import CSV</Button>}
          {all && <Button icon={<Download size={16} />} onClick={() => void download('/leads/export', lp.query)}>Export</Button>}
          <Button variant="primary" icon={<Plus size={16} />} onClick={() => setCreating(true)}>New lead</Button>
        </>} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search name, company, email or phone"
        filters={[
          { label: 'Status', value: lp.get('status'), options: LEAD_STATUSES.map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) },
          { label: 'Priority', value: lp.get('priority'), options: PRIORITIES.map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ priority: v }) },
          ...(all ? [{ label: 'Assigned', value: lp.get('assignedEmployeeId'), options: employees.data ?? [], onChange: (v: string) => lp.set({ assignedEmployeeId: v }) }] : []),
        ]} />
      <DataTable caption="Leads" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        sort={lp.sort} onSortChange={lp.setSort} onRowClick={(r) => navigate(`/leads/${r.id}`)}
        page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={lp.get('q') || lp.get('status') ? { title: 'No leads match.', message: 'Change the search or filters.' }
          : { title: 'No leads yet.', message: 'Add a lead or import a CSV to start the pipeline.' }} />
      {creating && <LeadForm open onOpenChange={setCreating} onSaved={(id) => navigate(`/leads/${id}`)} />}
    </>
  );
}

interface LeadBoardColumn { status: string; count: number; leads: LeadRow[] }

/** Pipeline board (C-35): one column per lead status. A won lead is converted from its detail page; LOST asks for the reason. */
export function LeadBoardPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const all = can(P.LEAD_MANAGE_ALL);
  const lp = useListParams(DEFAULT_SORT);
  const employees = useOptions('/employees/options', asOption('name'), all);
  const query = { q: lp.get('q') || undefined, assignedEmployeeId: lp.get('assignedEmployeeId') || undefined };
  const q = useQuery({ queryKey: ['leads', 'board', query], queryFn: () => api<LeadBoardColumn[]>('/leads/board', { query }), placeholderData: (p) => p });
  const [losing, setLosing] = useState<LeadRow | null>(null);
  const move = useApiMutation((v: { lead: LeadRow; status: string; lostReason?: string }) => api(`/leads/${v.lead.id}/status`, { method: 'POST',
    body: { status: v.status, lostReason: v.lostReason ?? null, version: v.lead.version } }),
  { success: 'Lead moved.', invalidate: [['leads'], ['dashboard']], onSuccess: () => setLosing(null) });
  const onMove = (lead: LeadRow, status: string) => {
    if (status === 'LOST') { setLosing(lead); return; }
    if (status === 'WON') { navigate(`/leads/${lead.id}`); return; }
    move.mutate({ lead, status });
  };
  return (
    <>
      <PageHeader title="Lead board" subtitle="Drag a card, or use “Move to”, to change its status. Won leads are converted from the lead page."
        actions={<Button icon={<List size={16} />} onClick={() => navigate('/leads')}>List</Button>} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search name, company, email or phone"
        filters={all ? [{ label: 'Assigned', value: lp.get('assignedEmployeeId'), options: employees.data ?? [], onChange: (v: string) => lp.set({ assignedEmployeeId: v }) }] : []} />
      {q.error ? <ErrorState error={q.error} onRetry={() => void q.refetch()} /> : !q.data ? <Skeleton className="h-96" /> : (
        <KanbanBoard label="Lead pipeline" columns={q.data.map((c) => ({ status: c.status, total: c.count, items: c.leads }))} cardKey={(l) => l.id}
          canMove={(l) => l.status !== 'WON'} onMove={onMove}
          renderCard={(l) => (
            <div>
              <Link to={`/leads/${l.id}`} className="font-semibold hover:underline">{l.name}</Link>
              {l.company && <p className="text-[13px] text-steel">{l.company}</p>}
              <p className="mt-1 text-[12px] text-steel">{humanize(l.priority)} · {l.assignedEmployee ?? 'Unassigned'}{l.estimatedBudget ? ` · ${money(l.estimatedBudget, l.budgetCurrency)}` : ''}</p>
            </div>
          )} />
      )}
      <ReasonDialog open={!!losing} onOpenChange={() => setLosing(null)} title="Mark lead lost" label="Why was it lost?" confirmLabel="Mark lost" destructive
        pending={move.isPending} onConfirm={(reason) => losing && move.mutate({ lead: losing, status: 'LOST', lostReason: reason })} />
    </>
  );
}

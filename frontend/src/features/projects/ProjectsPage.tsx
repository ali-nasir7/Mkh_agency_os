import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { ListToolbar } from '@/components/common/ListToolbar';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { PageHeader } from '@/components/ui/PageHeader';
import { Status, StatusBadge, humanize } from '@/components/ui/StatusBadge';
import { api, type Page } from '@/lib/api/client';
import { asOption, useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate } from '@/lib/format';
import { useListParams } from '@/lib/hooks/useListParams';
import { P } from '@/lib/permissions';
import { ProjectForm } from './ProjectForm';
import { PROJECT_STATUSES, type ProjectRow } from './types';

export function ProjectsPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const [sp] = useSearchParams();
  const all = can(P.PROJECT_MANAGE_ALL);
  const lp = useListParams({ field: 'createdAt', direction: 'desc' });
  const [creating, setCreating] = useState(false);
  const managers = useOptions('/employees/options', asOption('name'), all);
  const q = useQuery({ queryKey: ['projects', lp.query], queryFn: () => api<Page<ProjectRow>>('/projects', { query: lp.query }), placeholderData: (p) => p });
  const columns: Column<ProjectRow>[] = [
    { id: 'name', header: 'Project', sortField: 'name', cell: (r) => <div><Link to={`/projects/${r.id}`} className="font-semibold hover:underline">{r.name}</Link><p className="text-[13px] text-steel">{r.projectCode} · {r.clientName}</p></div> },
    { id: 'status', header: 'Status', sortField: 'status', cell: (r) => <div className="flex flex-wrap gap-1"><Status value={r.status} />{r.delayed && <StatusBadge label="Delayed" tone="critical" />}</div> },
    { id: 'pm', header: 'Manager', cell: (r) => r.projectManager ?? '—' },
    { id: 'progress', header: 'Progress', sortField: 'progress', cell: (r) => <span className="flex items-center gap-2"><span className="h-2 w-20 rounded-full bg-wash"><span className="block h-2 rounded-full bg-ink" style={{ width: `${r.progressPercent}%` }} /></span><span className="text-[13px] tabular-nums">{r.progressPercent}%</span></span> },
    { id: 'tasks', header: 'Open tasks', align: 'right', cell: (r) => <span>{r.openTasks}{r.overdueTasks > 0 && <span className="text-mkh-red"> ({r.overdueTasks} late)</span>}</span> },
    { id: 'due', header: 'Delivery', sortField: 'expectedDeliveryDate', cell: (r) => formatDate(r.expectedDeliveryDate) },
  ];
  return (
    <>
      <PageHeader title={all ? 'Projects' : 'My projects'} subtitle="Delivery work for clients, from planning to completion."
        actions={all ? <Button variant="primary" icon={<Plus size={16} />} onClick={() => setCreating(true)}>New project</Button> : undefined} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search project, code or client"
        filters={[
          { label: 'Status', value: lp.get('status'), options: PROJECT_STATUSES.map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) },
          { label: 'Delayed', value: lp.get('delayed'), options: [{ value: 'true', label: 'Delayed only' }], onChange: (v) => lp.set({ delayed: v }) },
          ...(all ? [{ label: 'Manager', value: lp.get('projectManagerId'), options: managers.data ?? [], onChange: (v: string) => lp.set({ projectManagerId: v }) }] : []),
        ]} />
      <DataTable caption="Projects" columns={columns} rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        sort={lp.sort} onSortChange={lp.setSort} onRowClick={(r) => navigate(`/projects/${r.id}`)} page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={{ title: 'No projects here.', message: all ? 'Create a project, or accept a quotation with “create project”.' : 'You will see projects here once you are added to one.' }} />
      {(creating || sp.get('new') === '1') && <ProjectForm open onOpenChange={setCreating} onSaved={(id) => navigate(`/projects/${id}`)} />}
    </>
  );
}

/** /projects/new?clientId=… opens the form preselected. */
export function NewProjectPage() {
  const navigate = useNavigate();
  const [sp] = useSearchParams();
  return <ProjectForm open clientId={sp.get('clientId') ?? undefined} onOpenChange={() => navigate(-1)} onSaved={(id) => navigate(`/projects/${id}`, { replace: true })} />;
}

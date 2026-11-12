import { useQuery } from '@tanstack/react-query';
import { Columns3, Download, List, Pencil, Trash2, Upload, X } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { KanbanBoard } from '@/components/common/KanbanBoard';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { ListToolbar } from '@/components/common/ListToolbar';
import { Notes } from '@/components/common/Notes';
import { Timeline, statusChange } from '@/components/common/Timeline';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { ConfirmDialog, Modal } from '@/components/ui/Dialog';
import { SelectField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, download, type Page } from '@/lib/api/client';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate, formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { useListParams } from '@/lib/hooks/useListParams';
import { P } from '@/lib/permissions';
import { TaskForm } from './TaskForm';
import { PRIORITIES, TASK_STATUSES, fileSize, type ProjectDetail, type TaskDetail, type TaskRow } from './types';

export function TasksPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const lp = useListParams({ field: 'dueDate', direction: 'asc' });
  const all = can(P.TASK_MANAGE_ALL);
  const mine = lp.get('scope') !== 'all' || !all;
  const query = { ...lp.query, mine: String(mine) };
  delete (query as Record<string, string>).scope;
  const q = useQuery({ queryKey: ['tasks', query], queryFn: () => api<Page<TaskRow>>('/tasks', { query }), placeholderData: (p) => p });
  const columns: Column<TaskRow>[] = [
    { id: 'title', header: 'Task', sortField: 'title', cell: (t) => <div><Link to={`/projects/${t.projectId}/tasks/${t.id}`} className="font-semibold hover:underline">{t.title}</Link><p className="text-[13px] text-steel">{t.projectName}</p></div> },
    { id: 'status', header: 'Status', sortField: 'status', cell: (t) => <Status value={t.status} /> },
    { id: 'priority', header: 'Priority', sortField: 'priority', cell: (t) => humanize(t.priority) },
    ...(mine ? [] : [{ id: 'assignee', header: 'Assignee', cell: (t: TaskRow) => t.assignee ?? 'Unassigned' }]),
    { id: 'due', header: 'Due', sortField: 'dueDate', cell: (t) => <span className={t.overdue ? 'font-semibold text-mkh-red' : ''}>{formatDate(t.dueDate)}{t.overdue ? ' · late' : ''}</span> },
  ];
  return (
    <>
      <PageHeader title={mine ? 'My tasks' : 'All tasks'} subtitle="Sorted by due date. Overdue tasks are marked late."
        actions={<Button icon={<Columns3 size={16} />} onClick={() => navigate('/tasks/board')}>Board</Button>} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search tasks"
        filters={[
          ...(all ? [{ label: 'Show', value: lp.get('scope'), options: [{ value: 'all', label: 'Everyone’s tasks' }], onChange: (v: string) => lp.set({ scope: v }) }] : []),
          { label: 'Status', value: lp.get('status'), options: TASK_STATUSES.map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ status: v }) },
          { label: 'Priority', value: lp.get('priority'), options: PRIORITIES.map((s) => ({ value: s, label: humanize(s) })), onChange: (v) => lp.set({ priority: v }) },
          { label: 'Overdue', value: lp.get('overdue'), options: [{ value: 'true', label: 'Overdue only' }], onChange: (v) => lp.set({ overdue: v }) },
        ]} />
      <DataTable caption="Tasks" columns={columns} rows={q.data?.items} rowKey={(t) => t.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        sort={lp.sort} onSortChange={lp.setSort} onRowClick={(t) => navigate(`/projects/${t.projectId}/tasks/${t.id}`)} page={q.data && { ...q.data, onPageChange: lp.setPage }}
        empty={{ title: 'No tasks here.', message: mine ? 'Nothing is assigned to you right now.' : 'Change the filters.' }} />
    </>
  );
}

export function TaskDetailPage() {
  const { projectId = '', taskId = '' } = useParams();
  const navigate = useNavigate();
  const q = useQuery({ queryKey: ['tasks', taskId], queryFn: () => api<TaskDetail>(`/tasks/${taskId}`) });
  const project = useQuery({ queryKey: ['projects', projectId], queryFn: () => api<ProjectDetail>(`/projects/${projectId}`) });
  const siblings = useQuery({ queryKey: ['tasks', { projectId }], queryFn: () => api<Page<TaskRow>>('/tasks', { query: { projectId, size: 100 } }) });
  const [dialog, setDialog] = useState<null | 'edit' | 'status' | 'dep' | 'delete'>(null);
  const [status, setStatus] = useState({ status: '', blockedReason: '' });
  const [dep, setDep] = useState('');
  const inv = [['tasks'], ['projects'], ['dashboard']];
  const change = useApiMutation(() => api(`/tasks/${taskId}/status`, { method: 'POST', body: { status: status.status, blockedReason: status.status === 'BLOCKED' ? status.blockedReason : null, version: q.data?.task.version } }),
    { success: 'Status updated.', invalidate: inv, onSuccess: () => setDialog(null) });
  const comment = useApiMutation((v: { body: string; done: () => void }) => api(`/tasks/${taskId}/comments`, { method: 'POST', body: { body: v.body } }), { success: 'Comment added.', invalidate: inv, onSuccess: (_r, v) => v.done() });
  const attach = useApiMutation((f: File) => { const fd = new FormData(); fd.append('file', f); return api(`/tasks/${taskId}/attachments`, { method: 'POST', body: fd }); }, { success: 'File attached.', invalidate: inv });
  const addDep = useApiMutation(() => api(`/tasks/${taskId}/dependencies`, { method: 'POST', body: { dependsOnTaskId: dep } }), { success: 'Dependency added.', invalidate: inv, onSuccess: () => setDialog(null) });
  const removeDep = useApiMutation((other: string) => api(`/tasks/${taskId}/dependencies/${other}`, { method: 'DELETE' }), { success: 'Dependency removed.', invalidate: inv });
  const remove = useApiMutation(() => api(`/tasks/${taskId}`, { method: 'DELETE' }), { success: 'Task deleted.', invalidate: inv, onSuccess: () => navigate(`/projects/${projectId}`) });

  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const t = d.task;
  return (
    <>
      <PageHeader title={t.title} subtitle={`${t.projectName}${t.milestoneTitle ? ` · ${t.milestoneTitle}` : ''}`}
        actions={<>
          {d.canManage && <Button icon={<Pencil size={16} />} onClick={() => setDialog('edit')}>Edit</Button>}
          {d.canManage && t.status === 'TODO' && <Button icon={<Trash2 size={16} />} onClick={() => setDialog('delete')}>Delete</Button>}
          {d.canUpdate && <Button variant="primary" onClick={() => { setStatus({ status: t.status, blockedReason: t.blockedReason ?? '' }); setDialog('status'); }}>Update status</Button>}
        </>} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <div className="flex flex-col gap-6">
          <Section title="Details">
            <DetailList items={[['Status', <Status value={t.status} />], ['Priority', humanize(t.priority)], ['Assignee', t.assignee ?? 'Unassigned'],
              ['Due', <span className={t.overdue ? 'font-semibold text-mkh-red' : ''}>{formatDate(t.dueDate)}{t.overdue ? ' · late' : ''}</span>],
              ['Created by', t.createdBy], ['Created', formatDateTime(t.createdAt)], ['Client portal', t.clientVisible ? 'Shown to client' : 'Internal only'],
              ...(t.blockedReason ? [['Blocked because', t.blockedReason] as [string, string]] : []),
              ...(t.completedAt ? [['Completed', formatDateTime(t.completedAt)] as [string, string]] : [])]} />
            {d.description && <p className="mt-5 whitespace-pre-wrap text-[15px]">{d.description}</p>}
          </Section>
          <Section title={`Comments (${d.comments.length})`}>
            <Notes label="Add a comment" items={d.comments} pending={comment.isPending} onAdd={(body, done) => comment.mutate({ body, done })} />
          </Section>
        </div>
        <div className="flex flex-col gap-6">
          <Section title="Depends on" actions={d.canManage ? <Button size="sm" onClick={() => { setDep(''); setDialog('dep'); }}>Add</Button> : undefined}>
            {d.dependsOn.length === 0 ? <p className="text-[14px] text-steel">No dependencies.</p> : (
              <ul className="flex flex-col gap-2">{d.dependsOn.map((x) => (
                <li key={x.taskId} className="flex items-center justify-between gap-2"><Link className="text-[14px] hover:underline" to={`/projects/${projectId}/tasks/${x.taskId}`}>{x.title}</Link>
                  <span className="flex items-center gap-1"><Status value={x.status} />{d.canManage && <button type="button" aria-label="Remove dependency" onClick={() => removeDep.mutate(x.taskId)}><X size={14} /></button>}</span></li>))}</ul>
            )}
            {d.blocks.length > 0 && <p className="mt-3 text-[13px] text-steel">This task blocks: {d.blocks.map((b) => b.title).join(', ')}</p>}
          </Section>
          <Section title="Attachments">
            <label className="mb-3 inline-flex w-fit cursor-pointer items-center gap-2 rounded-[6px] border border-line px-3 py-1.5 text-[13px] font-semibold hover:bg-wash">
              <Upload size={14} /> Attach file<input type="file" className="sr-only" onChange={(e) => { const x = e.target.files?.[0]; if (x) attach.mutate(x); e.target.value = ''; }} />
            </label>
            {d.attachments.length === 0 ? <p className="text-[14px] text-steel">No attachments.</p> : (
              <ul className="flex flex-col gap-1">{d.attachments.map((a) => (
                <li key={a.id} className="flex items-center justify-between gap-2 text-[14px]"><span className="truncate">{a.originalFilename} <span className="text-steel">· {fileSize(a.sizeBytes)}</span></span>
                  <button type="button" aria-label={`Download ${a.originalFilename}`} onClick={() => void download(`/tasks/${taskId}/attachments/${a.id}`)}><Download size={14} /></button></li>))}</ul>
            )}
          </Section>
          <Section title="History"><Timeline entries={d.history.map((h) => ({ at: h.changedAt, who: h.changedBy, text: statusChange(h.fromStatus, h.toStatus) }))} /></Section>
        </div>
      </div>

      {dialog === 'edit' && project.data && <TaskForm open projectId={projectId} task={d} milestones={project.data.milestones} members={project.data.members} onOpenChange={() => setDialog(null)} onSaved={() => undefined} />}
      <Modal open={dialog === 'status'} onOpenChange={() => setDialog(null)} title="Update status"
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" loading={change.isPending} disabled={status.status === 'BLOCKED' && !status.blockedReason.trim()} onClick={() => change.mutate(undefined)}>Save</Button></>}>
        <div className="flex flex-col gap-4">
          <SelectField label="Status" value={status.status} onChange={(e) => setStatus((s) => ({ ...s, status: e.target.value }))} options={TASK_STATUSES.map((s) => ({ value: s, label: humanize(s) }))}
            hint={t.openDependencies > 0 ? `${t.openDependencies} task(s) this depends on are not done yet; it cannot be marked done.` : undefined} />
          {status.status === 'BLOCKED' && <TextField label="What is blocking it?" required value={status.blockedReason} maxLength={300} onChange={(e) => setStatus((s) => ({ ...s, blockedReason: e.target.value }))} />}
        </div>
      </Modal>
      <Modal open={dialog === 'dep'} onOpenChange={() => setDialog(null)} title="Add dependency" description="This task cannot be marked done until the chosen task is done."
        footer={<><Button onClick={() => setDialog(null)}>Cancel</Button><Button variant="primary" disabled={!dep} loading={addDep.isPending} onClick={() => addDep.mutate(undefined)}>Add</Button></>}>
        <SelectField label="Depends on" value={dep} onChange={(e) => setDep(e.target.value)} placeholder="Choose a task"
          options={(siblings.data?.items ?? []).filter((s) => s.id !== taskId && !d.dependsOn.some((x) => x.taskId === s.id)).map((s) => ({ value: s.id, label: s.title }))} />
      </Modal>
      <ConfirmDialog open={dialog === 'delete'} onOpenChange={() => setDialog(null)} title="Delete this task?" message="Only tasks that have not started can be deleted. This cannot be undone."
        confirmLabel="Delete task" destructive onConfirm={() => remove.mutate(undefined)} />
    </>
  );
}

interface TaskBoardColumn { status: string; total: number; tasks: TaskRow[] }

/**
 * Task board (C-35): one column per status. Moving a card calls the status endpoint, so the server applies every rule
 * (only the assignee, a project manager or TASK_MANAGE_ALL may move it; BLOCKED needs a reason; DONE needs dependencies done).
 */
export function TaskBoardPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const lp = useListParams({ field: 'dueDate', direction: 'asc' });
  const all = can(P.TASK_MANAGE_ALL);
  const mine = lp.get('scope') !== 'all' || !all;
  const query = { q: lp.get('q') || undefined, projectId: lp.get('projectId') || undefined, mine: String(mine) };
  const q = useQuery({ queryKey: ['tasks', 'board', query], queryFn: () => api<TaskBoardColumn[]>('/tasks/board', { query }), placeholderData: (p) => p });
  const [blocking, setBlocking] = useState<TaskRow | null>(null);
  const move = useApiMutation((v: { task: TaskRow; status: string; blockedReason?: string }) => api(`/tasks/${v.task.id}/status`, { method: 'POST',
    body: { status: v.status, blockedReason: v.blockedReason ?? null, version: v.task.version } }),
  { success: 'Task moved.', invalidate: [['tasks'], ['projects'], ['dashboard']], onSuccess: () => setBlocking(null) });
  return (
    <>
      <PageHeader title={mine ? 'My task board' : 'Task board'} subtitle="Drag a card, or use “Move to”, to change its status. Done shows the last 30 days."
        actions={<Button icon={<List size={16} />} onClick={() => navigate('/tasks')}>List</Button>} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search tasks"
        filters={all ? [{ label: 'Show', value: lp.get('scope'), options: [{ value: 'all', label: 'Everyone’s tasks' }], onChange: (v: string) => lp.set({ scope: v }) }] : []} />
      {q.error ? <ErrorState error={q.error} onRetry={() => void q.refetch()} /> : !q.data ? <Skeleton className="h-96" /> : (
        <KanbanBoard label="Tasks by status" columns={q.data.map((c) => ({ status: c.status, total: c.total, items: c.tasks }))} cardKey={(t) => t.id}
          onMove={(task, status) => (status === 'BLOCKED' ? setBlocking(task) : move.mutate({ task, status }))}
          renderCard={(t) => (
            <div>
              <Link to={`/projects/${t.projectId}/tasks/${t.id}`} className="font-semibold hover:underline">{t.title}</Link>
              <p className="text-[13px] text-steel">{t.projectName}</p>
              <p className="mt-1 text-[12px] text-steel">{humanize(t.priority)} · {t.assignee ?? 'Unassigned'}{t.dueDate ? ' · due ' : ''}
                {t.dueDate && <span className={t.overdue ? 'font-semibold text-mkh-red' : ''}>{formatDate(t.dueDate)}</span>}</p>
              {t.openDependencies > 0 && <p className="text-[12px] text-steel">Waiting on {t.openDependencies} task(s)</p>}
            </div>
          )} />
      )}
      <ReasonDialog open={!!blocking} onOpenChange={() => setBlocking(null)} title="Mark task blocked" label="What is blocking it?" confirmLabel="Mark blocked"
        pending={move.isPending} onConfirm={(reason) => blocking && move.mutate({ task: blocking, status: 'BLOCKED', blockedReason: reason })} />
    </>
  );
}

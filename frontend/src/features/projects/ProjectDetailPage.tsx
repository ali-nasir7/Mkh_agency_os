import { useQuery } from '@tanstack/react-query';
import { Download, Pencil, Plus, Upload, X } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { Notes } from '@/components/common/Notes';
import { ReasonDialog } from '@/components/common/ReasonDialog';
import { Timeline, statusChange } from '@/components/common/Timeline';
import { Button } from '@/components/ui/Button';
import { DataTable } from '@/components/ui/DataTable';
import { Modal } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, StatusBadge, humanize } from '@/components/ui/StatusBadge';
import { Tabs } from '@/components/ui/Tabs';
import { api, download, type Page } from '@/lib/api/client';
import { asOption, useOptions } from '@/lib/api/options';
import { formatDate, formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { money } from '@/lib/money';
import { ProjectForm } from './ProjectForm';
import { TaskForm } from './TaskForm';
import { PROJECT_STATUSES, fileSize, type ProjectDetail, type TaskRow } from './types';

export function ProjectDetailPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const key = ['projects', id];
  const q = useQuery({ queryKey: key, queryFn: () => api<ProjectDetail>(`/projects/${id}`) });
  const tasks = useQuery({ queryKey: ['tasks', { projectId: id }], queryFn: () => api<Page<TaskRow>>('/tasks', { query: { projectId: id, size: 100 } }) });
  const [dialog, setDialog] = useState<null | 'edit' | 'status' | 'progress' | 'member' | 'milestone' | 'deliver' | 'task'>(null);
  const [form, setForm] = useState<Record<string, string>>({});
  const [file, setFile] = useState<File | null>(null);
  const [changes, setChanges] = useState<string | null>(null);
  const employees = useOptions('/employees/options', asOption('name'), dialog === 'member');
  const inv = [['projects'], ['tasks'], ['dashboard']];
  const close = () => { setDialog(null); setForm({}); setFile(null); };

  const status = useApiMutation(() => api(`/projects/${id}/status`, { method: 'POST', body: { status: form.status, actualCompletionDate: form.actualCompletionDate || null, note: form.note || null, version: q.data?.project.version } }), { success: 'Status changed. The team was notified.', invalidate: inv, onSuccess: close });
  const progress = useApiMutation(() => api(`/projects/${id}/progress`, { method: 'POST', body: { progressPercent: Number(form.progress) } }), { success: 'Progress updated.', invalidate: inv, onSuccess: close });
  const member = useApiMutation(() => api(`/projects/${id}/members`, { method: 'POST', body: { userId: form.userId, projectRole: form.role || 'MEMBER' } }), { success: 'Team member added.', invalidate: inv, onSuccess: close });
  const removeMember = useApiMutation((userId: string) => api(`/projects/${id}/members/${userId}`, { method: 'DELETE' }), { success: 'Removed from the team.', invalidate: inv });
  const milestone = useApiMutation(() => api(`/projects/${id}/milestones`, { method: 'POST', body: { id: form.id || null, title: form.title, description: form.description || null, dueDate: form.dueDate || null, status: form.status || 'OPEN', sortOrder: Number(form.sortOrder || 0) } }), { success: 'Milestone saved.', invalidate: inv, onSuccess: close });
  const comment = useApiMutation((v: { body: string; visibility: 'INTERNAL' | 'CLIENT'; done: () => void }) => api(`/projects/${id}/comments`, { method: 'POST', body: { body: v.body, visibility: v.visibility } }),
    { success: 'Saved.', invalidate: inv, onSuccess: (_r, v) => v.done() });
  const shareFile = useApiMutation((v: { fileId: string; shared: boolean }) => api(`/projects/${id}/files/${v.fileId}/sharing`, { method: 'POST', body: { shared: v.shared } }), { success: 'Sharing updated.', invalidate: inv });
  const upload = useApiMutation((f: File) => { const fd = new FormData(); fd.append('file', f); return api(`/projects/${id}/files`, { method: 'POST', body: fd }); }, { success: 'File uploaded.', invalidate: inv });
  const deliver = useApiMutation(() => { const fd = new FormData(); fd.append('file', file!); return api(`/projects/${id}/deliverables`, { method: 'POST', body: fd, query: { title: form.title, milestoneId: form.milestoneId || undefined } }); }, { success: 'Deliverable submitted for review.', invalidate: inv, onSuccess: close });
  const review = useApiMutation((v: { deliverableId: string; decision: string; note?: string }) => api(`/projects/${id}/deliverables/${v.deliverableId}/review`, { method: 'POST', body: { decision: v.decision, note: v.note ?? null } }), { success: 'Review saved.', invalidate: inv });

  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const p = d.project;
  const f = (k: string) => form[k] ?? '';
  const setF = (k: string) => (e: { target: { value: string } }) => setForm((x) => ({ ...x, [k]: e.target.value }));

  return (
    <>
      <PageHeader title={p.name} subtitle={`${p.projectCode} · ${p.clientName}`}
        actions={d.canManage ? <>
          <Button icon={<Pencil size={16} />} onClick={() => setDialog('edit')}>Edit</Button>
          <Button onClick={() => { setForm({ progress: String(p.progressPercent) }); setDialog('progress'); }}>Progress</Button>
          <Button onClick={() => { setForm({ status: p.status }); setDialog('status'); }}>Change status</Button>
          <Button variant="primary" icon={<Plus size={16} />} onClick={() => setDialog('task')}>New task</Button>
        </> : <Button variant="primary" icon={<Upload size={16} />} onClick={() => setDialog('deliver')}>Submit deliverable</Button>} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <Section title="Overview">
          <DetailList items={[
            ['Status', <span className="flex flex-wrap gap-1"><Status value={p.status} />{p.delayed && <StatusBadge label="Delayed" tone="critical" />}</span>],
            ['Progress', `${p.progressPercent}%`], ['Client', <Link className="underline" to={`/clients/${p.clientId}`}>{p.clientName}</Link>],
            ['Service', p.serviceName], ['Project manager', p.projectManager], ['Priority', humanize(p.priority)],
            ['Start', formatDate(p.startDate)], ['Expected delivery', formatDate(p.expectedDeliveryDate)],
            ...(p.actualCompletionDate ? [['Completed', formatDate(p.actualCompletionDate)] as [string, string]] : []),
            ...(p.budget != null ? [['Budget', money(p.budget, p.budgetCurrency)] as [string, string]] : []),
          ]} />
          {d.description && <p className="mt-5 whitespace-pre-wrap text-[15px]">{d.description}</p>}
          {d.internalNotes && <div className="mt-5 rounded-[6px] bg-wash p-3"><p className="text-[13px] font-semibold text-steel">Internal notes</p><p className="whitespace-pre-wrap text-[14px]">{d.internalNotes}</p></div>}
        </Section>
        <Section title="Team" actions={d.canManage ? <Button size="sm" onClick={() => { setForm({ role: 'MEMBER' }); setDialog('member'); }}>Add</Button> : undefined}>
          {d.members.length === 0 ? <p className="text-[14px] text-steel">No one on this project yet.</p> : (
            <ul className="divide-y divide-line">{d.members.map((m) => (
              <li key={m.userId} className="flex items-center justify-between gap-2 py-2">
                <div><p className="text-[14px] font-semibold">{m.name}</p><p className="text-[13px] text-steel">{humanize(m.projectRole)}{m.designation ? ` · ${m.designation}` : ''}</p></div>
                {d.canManage && <button type="button" aria-label={`Remove ${m.name}`} className="text-steel hover:text-mkh-red" onClick={() => removeMember.mutate(m.userId)}><X size={16} /></button>}
              </li>))}</ul>
          )}
        </Section>
      </div>
      <div className="mt-6">
        <Tabs tabs={[
          { value: 'tasks', label: `Tasks (${tasks.data?.totalItems ?? 0})`, content: (
            <DataTable caption="Tasks" rows={tasks.data?.items} rowKey={(t) => t.id} loading={tasks.isFetching} error={tasks.error}
              onRowClick={(t) => navigate(`/projects/${id}/tasks/${t.id}`)}
              empty={{ title: 'No tasks yet.', message: d.canManage ? 'Break the work into tasks and assign them.' : 'Tasks will appear here.' }}
              columns={[
                { id: 't', header: 'Task', cell: (t) => <div><span className="font-semibold">{t.title}</span>{t.milestoneTitle && <p className="text-[13px] text-steel">{t.milestoneTitle}</p>}</div> },
                { id: 's', header: 'Status', cell: (t) => <Status value={t.status} /> },
                { id: 'a', header: 'Assignee', cell: (t) => t.assignee ?? 'Unassigned' },
                { id: 'p', header: 'Priority', cell: (t) => humanize(t.priority) },
                { id: 'd', header: 'Due', cell: (t) => <span className={t.overdue ? 'font-semibold text-mkh-red' : ''}>{formatDate(t.dueDate)}</span> },
              ]} />) },
          { value: 'milestones', label: `Milestones (${d.milestones.length})`, content: (
            <div className="flex flex-col gap-3">
              {d.canManage && <div><Button size="sm" icon={<Plus size={14} />} onClick={() => { setForm({ status: 'OPEN' }); setDialog('milestone'); }}>Add milestone</Button></div>}
              {d.milestones.length === 0 ? <p className="text-[14px] text-steel">No milestones.</p> : (
                <ul className="divide-y divide-line">{d.milestones.map((m) => (
                  <li key={m.id} className="flex items-center justify-between gap-3 py-2.5">
                    <div><p className="text-[14px] font-semibold">{m.title}</p><p className="text-[13px] text-steel">Due {formatDate(m.dueDate)}{m.description ? ` · ${m.description}` : ''}</p></div>
                    <div className="flex items-center gap-2"><Status value={m.status} />{d.canManage && <Button size="sm" variant="ghost" onClick={() => { setForm({ id: m.id, title: m.title, description: m.description ?? '', dueDate: m.dueDate ?? '', status: m.status, sortOrder: String(m.sortOrder) }); setDialog('milestone'); }}>Edit</Button>}</div>
                  </li>))}</ul>
              )}
            </div>) },
          { value: 'deliverables', label: `Deliverables (${d.deliverables.length})`, content: (
            <div className="flex flex-col gap-3">
              <div><Button size="sm" icon={<Upload size={14} />} onClick={() => setDialog('deliver')}>Submit deliverable</Button></div>
              <p className="text-[13px] text-steel">Approved deliverables appear in the client’s portal. Submitted and sent-back versions stay internal.</p>
              {d.deliverables.length === 0 ? <p className="text-[14px] text-steel">Nothing submitted yet.</p> : (
                <ul className="divide-y divide-line">{d.deliverables.map((x) => (
                  <li key={x.id} className="flex flex-wrap items-center justify-between gap-3 py-2.5">
                    <div><p className="text-[14px] font-semibold">{x.title} · v{x.versionNo}</p>
                      <p className="text-[13px] text-steel">{x.fileName} · {fileSize(x.sizeBytes)} · {x.submittedBy} · {formatDateTime(x.submittedAt)}</p>
                      {x.reviewNote && <p className="text-[13px]">Review: {x.reviewNote}</p>}</div>
                    <div className="flex items-center gap-2">
                      <Status value={x.status} />
                      <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(`/projects/${id}/files/${x.fileId}`)}>Download</Button>
                      {d.canManage && x.status === 'SUBMITTED' && <>
                        <Button size="sm" onClick={() => review.mutate({ deliverableId: x.id, decision: 'APPROVED' })}>Approve</Button>
                        <Button size="sm" onClick={() => setChanges(x.id)}>Request changes</Button>
                      </>}
                    </div>
                  </li>))}</ul>
              )}
            </div>) },
          { value: 'files', label: `Files (${d.files.length})`, content: (
            <div className="flex flex-col gap-3">
              <label className="inline-flex w-fit cursor-pointer items-center gap-2 rounded-[6px] border border-line px-3 py-2 text-[14px] font-semibold hover:bg-wash">
                <Upload size={14} /> Upload file<input type="file" className="sr-only" onChange={(e) => { const x = e.target.files?.[0]; if (x) upload.mutate(x); e.target.value = ''; }} />
              </label>
              <p className="text-[13px] text-steel">Files are internal until shared. Shared files appear in the client’s portal.</p>
              {d.files.length === 0 ? <p className="text-[14px] text-steel">No files yet.</p> : (
                <ul className="divide-y divide-line">{d.files.filter((x) => !d.deliverables.some((dl) => dl.fileId === x.id)).map((x) => (
                  <li key={x.id} className="flex flex-wrap items-center justify-between gap-2 py-2"><span className="text-[14px]">{x.originalFilename} <span className="text-steel">· {fileSize(x.sizeBytes)} · {formatDate(x.createdAt)}</span>
                    {x.clientVisible && <span className="ml-2"><StatusBadge label="Shared with client" tone="progress" /></span>}</span>
                    <span className="flex gap-1">
                      {d.canManage && <Button size="sm" variant="ghost" onClick={() => shareFile.mutate({ fileId: x.id, shared: !x.clientVisible })}>{x.clientVisible ? 'Stop sharing' : 'Share with client'}</Button>}
                      <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(`/projects/${id}/files/${x.id}`)}>Download</Button></span></li>))}</ul>
              )}
            </div>) },
          { value: 'comments', label: `Internal comments (${d.comments.filter((c) => c.visibility === 'INTERNAL').length})`, content: <Notes label="Add an internal comment (never shown to the client)" items={d.comments.filter((c) => c.visibility === 'INTERNAL')} pending={comment.isPending} onAdd={(body, done) => comment.mutate({ body, visibility: 'INTERNAL', done })} /> },
          { value: 'client', label: `Client messages (${d.comments.filter((c) => c.visibility === 'CLIENT').length})`, content: <Notes label="Message the client (visible in their portal)" submitLabel="Send to client" canAdd={d.canManage}
            items={d.comments.filter((c) => c.visibility === 'CLIENT').map((c) => ({ ...c, author: `${c.author ?? 'Someone'}${c.fromClient ? ' (client)' : ' (MKH)'}` }))} pending={comment.isPending} onAdd={(body, done) => comment.mutate({ body, visibility: 'CLIENT', done })} /> },
          { value: 'history', label: 'History', content: <Timeline entries={d.history.map((h) => ({ at: h.changedAt, who: h.changedBy, text: statusChange(h.fromStatus, h.toStatus), note: h.note }))} /> },
        ]} />
      </div>

      <ReasonDialog open={changes !== null} onOpenChange={() => setChanges(null)} title="Request changes" label="What needs to change?" confirmLabel="Send back"
        pending={review.isPending} onConfirm={(note) => review.mutate({ deliverableId: changes!, decision: 'CHANGES_REQUESTED', note }, { onSuccess: () => setChanges(null) })} />
      {dialog === 'edit' && <ProjectForm open project={d} onOpenChange={close} onSaved={() => undefined} />}
      {dialog === 'task' && <TaskForm open projectId={id} milestones={d.milestones} members={d.members} onOpenChange={close} onSaved={(t) => navigate(`/projects/${id}/tasks/${t}`)} />}
      <Modal open={dialog === 'status'} onOpenChange={close} title="Change project status"
        footer={<><Button onClick={close}>Cancel</Button><Button variant="primary" loading={status.isPending} onClick={() => status.mutate(undefined)}>Save</Button></>}>
        <div className="flex flex-col gap-4">
          <SelectField label="Status" value={f('status')} onChange={setF('status')} options={PROJECT_STATUSES.map((s) => ({ value: s, label: humanize(s) }))} />
          {f('status') === 'COMPLETED' && <TextField label="Completion date" type="date" value={f('actualCompletionDate')} onChange={setF('actualCompletionDate')} hint="Defaults to today." />}
          <TextAreaField label="Note" rows={2} value={f('note')} onChange={setF('note')} maxLength={1000} />
        </div>
      </Modal>
      <Modal open={dialog === 'progress'} onOpenChange={close} title="Update progress"
        footer={<><Button onClick={close}>Cancel</Button><Button variant="primary" loading={progress.isPending} onClick={() => progress.mutate(undefined)}>Save</Button></>}>
        <TextField label="Progress (%)" type="number" min={0} max={100} value={f('progress')} onChange={setF('progress')} />
      </Modal>
      <Modal open={dialog === 'member'} onOpenChange={close} title="Add team member"
        footer={<><Button onClick={close}>Cancel</Button><Button variant="primary" disabled={!f('userId')} loading={member.isPending} onClick={() => member.mutate(undefined)}>Add</Button></>}>
        <div className="flex flex-col gap-4">
          <SelectField label="Employee" value={f('userId')} onChange={setF('userId')} options={(employees.data ?? []).filter((o) => !d.members.some((m) => m.userId === o.value))} placeholder="Choose" />
          <SelectField label="Role" value={f('role')} onChange={setF('role')} options={[{ value: 'MEMBER', label: 'Member' }, { value: 'MANAGER', label: 'Manager' }]} />
        </div>
      </Modal>
      <Modal open={dialog === 'milestone'} onOpenChange={close} title={form.id ? 'Edit milestone' : 'New milestone'}
        footer={<><Button onClick={close}>Cancel</Button><Button variant="primary" disabled={!f('title').trim()} loading={milestone.isPending} onClick={() => milestone.mutate(undefined)}>Save</Button></>}>
        <div className="flex flex-col gap-4">
          <TextField label="Title" required value={f('title')} onChange={setF('title')} maxLength={160} />
          <TextField label="Due date" type="date" value={f('dueDate')} onChange={setF('dueDate')} />
          <SelectField label="Status" value={f('status')} onChange={setF('status')} options={['OPEN', 'DONE', 'CANCELLED'].map((s) => ({ value: s, label: humanize(s) }))} />
          <TextAreaField label="Description" rows={2} value={f('description')} onChange={setF('description')} maxLength={4000} />
        </div>
      </Modal>
      <Modal open={dialog === 'deliver'} onOpenChange={close} title="Submit deliverable" description="Uploading with the same title as an earlier deliverable creates its next version."
        footer={<><Button onClick={close}>Cancel</Button><Button variant="primary" disabled={!file || !f('title').trim()} loading={deliver.isPending} onClick={() => deliver.mutate(undefined)}>Submit for review</Button></>}>
        <div className="flex flex-col gap-4">
          <TextField label="Title" required value={f('title')} onChange={setF('title')} maxLength={160} />
          <SelectField label="Milestone" value={f('milestoneId')} onChange={setF('milestoneId')} options={d.milestones.map((m) => ({ value: m.id, label: m.title }))} placeholder="None" />
          <input type="file" aria-label="Deliverable file" onChange={(e) => setFile(e.target.files?.[0] ?? null)} className="text-[14px]" />
        </div>
      </Modal>
    </>
  );
}

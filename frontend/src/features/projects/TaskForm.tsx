import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Drawer } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { humanize } from '@/components/ui/StatusBadge';
import { api } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { PRIORITIES, type ProjectDetail, type TaskDetail } from './types';

/** Assignees are limited to the project team (the API adds a non-member as a member when a manager assigns them). */
export function TaskForm({ open, onOpenChange, projectId, task, milestones, members, onSaved }: {
  open: boolean; onOpenChange: (o: boolean) => void; projectId: string; task?: TaskDetail;
  milestones: ProjectDetail['milestones']; members: ProjectDetail['members']; onSaved: (id: string) => void;
}) {
  const t = task?.task;
  const [f, setF] = useState({ title: t?.title ?? '', description: task?.description ?? '', assigneeId: t?.assigneeId ?? '', priority: t?.priority ?? 'MEDIUM',
    dueDate: t?.dueDate ?? '', milestoneId: t?.milestoneId ?? '' });
  const [clientVisible, setClientVisible] = useState(t?.clientVisible ?? false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const save = useApiMutation(() => {
    const body = { projectId, milestoneId: f.milestoneId || null, title: f.title.trim(), description: f.description.trim() || null, assigneeId: f.assigneeId || null,
      priority: f.priority, dueDate: f.dueDate || null, version: t?.version, clientVisible };
    return t ? api<TaskDetail>(`/tasks/${t.id}`, { method: 'PUT', body }) : api<TaskDetail>('/tasks', { method: 'POST', body });
  }, { success: t ? 'Task updated.' : 'Task created. The assignee was notified.', invalidate: [['tasks'], ['projects']], silentError: true,
    onSuccess: (r) => { onOpenChange(false); onSaved(r.task.id); } });
  return (
    <Drawer open={open} onOpenChange={onOpenChange} title={t ? 'Edit task' : 'New task'}
      footer={<><Button onClick={() => onOpenChange(false)}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={() => {
        if (!f.title.trim()) { setErrors({ title: 'Enter a task title.' }); return; }
        setErrors({});
        save.mutate(undefined, { onError: (e) => setErrors(e instanceof ApiError && e.fieldErrors.length ? Object.fromEntries(e.fieldErrors.map((x) => [x.field, x.message])) : { form: e.message }) });
      }}>{t ? 'Save changes' : 'Create task'}</Button></>}>
      <div className="flex flex-col gap-4">
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        <TextField label="Title" required value={f.title} onChange={set('title')} error={errors.title} maxLength={200} />
        <TextAreaField label="Description" rows={4} value={f.description} onChange={set('description')} maxLength={10000} />
        <SelectField label="Assignee" value={f.assigneeId} onChange={set('assigneeId')} options={members.map((m) => ({ value: m.userId, label: m.name }))} placeholder="Unassigned" error={errors.assigneeId} />
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <SelectField label="Priority" value={f.priority} onChange={set('priority')} options={PRIORITIES.map((p) => ({ value: p, label: humanize(p) }))} />
          <TextField label="Due date" type="date" value={f.dueDate} onChange={set('dueDate')} error={errors.dueDate} />
        </div>
        <SelectField label="Milestone" value={f.milestoneId} onChange={set('milestoneId')} options={milestones.map((m) => ({ value: m.id, label: m.title }))} placeholder="None" />
        <label className="flex items-start gap-2 text-[14px]">
          <input type="checkbox" className="mt-1" checked={clientVisible} onChange={(e) => setClientVisible(e.target.checked)} />
          <span>Show to client<span className="block text-[13px] text-steel">The title, status and due date appear in the client’s portal. Description, comments and assignee stay internal.</span></span>
        </label>
      </div>
    </Drawer>
  );
}

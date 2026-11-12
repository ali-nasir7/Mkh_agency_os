import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Drawer } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { humanize } from '@/components/ui/StatusBadge';
import { api } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { asOption, useOptions } from '@/lib/api/options';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { CURRENCY_OPTIONS } from '@/lib/money';
import { PRIORITIES, type ProjectDetail } from './types';

export function ProjectForm({ open, onOpenChange, project, clientId, onSaved }: { open: boolean; onOpenChange: (o: boolean) => void; project?: ProjectDetail; clientId?: string; onSaved: (id: string) => void }) {
  const p = project?.project;
  const clients = useOptions('/clients/options', (r) => ({ value: String(r.id), label: `${String(r.name)} (${String(r.code)})` }), open);
  const services = useOptions('/catalog/services?activeOnly=true', asOption('name'), open);
  const employees = useOptions('/employees/options', asOption('name'), open);
  const [f, setF] = useState({
    clientId: p?.clientId ?? clientId ?? '', serviceId: p?.serviceId ?? '', name: p?.name ?? '', description: project?.description ?? '',
    projectManagerId: p?.projectManagerId ?? '', startDate: p?.startDate ?? '', expectedDeliveryDate: p?.expectedDeliveryDate ?? '',
    budget: p?.budget != null ? String(p.budget) : '', budgetCurrency: p?.budgetCurrency ?? 'PKR', priority: p?.priority ?? 'MEDIUM', internalNotes: project?.internalNotes ?? '',
  });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const n = (s: string) => (s.trim() === '' ? null : s.trim());
  const save = useApiMutation(() => {
    const body = { clientId: f.clientId, serviceId: n(f.serviceId), name: f.name.trim(), description: n(f.description), projectManagerId: n(f.projectManagerId),
      startDate: n(f.startDate), expectedDeliveryDate: n(f.expectedDeliveryDate), budget: n(f.budget), budgetCurrency: n(f.budget) ? f.budgetCurrency : null,
      priority: f.priority, internalNotes: n(f.internalNotes), version: p?.version };
    return p ? api<ProjectDetail>(`/projects/${p.id}`, { method: 'PUT', body }).then(() => p.id) : api<{ project: { id: string } }>('/projects', { method: 'POST', body }).then((r) => r.project.id);
  }, { success: p ? 'Project updated.' : 'Project created.', invalidate: [['projects']], silentError: true, onSuccess: (id) => { onOpenChange(false); onSaved(id); } });

  return (
    <Drawer open={open} onOpenChange={onOpenChange} title={p ? 'Edit project' : 'New project'}
      footer={<><Button onClick={() => onOpenChange(false)}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={() => {
        const e: Record<string, string> = {};
        if (!f.clientId) e.clientId = 'Choose the client.';
        if (!f.name.trim()) e.name = 'Enter a project name.';
        if (f.startDate && f.expectedDeliveryDate && f.expectedDeliveryDate < f.startDate) e.expectedDeliveryDate = 'Delivery is before the start date.';
        setErrors(e); if (Object.keys(e).length) return;
        save.mutate(undefined, { onError: (er) => setErrors(er instanceof ApiError && er.fieldErrors.length ? Object.fromEntries(er.fieldErrors.map((x) => [x.field, x.message])) : { form: er.message }) });
      }}>{p ? 'Save changes' : 'Create project'}</Button></>}>
      <div className="flex flex-col gap-4">
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        <SelectField label="Client" required value={f.clientId} onChange={set('clientId')} options={clients.data ?? []} placeholder="Choose a client" error={errors.clientId} disabled={!!p} />
        <TextField label="Project name" required value={f.name} onChange={set('name')} error={errors.name} maxLength={160} />
        <SelectField label="Service" value={f.serviceId} onChange={set('serviceId')} options={services.data ?? []} placeholder="Not linked" />
        <SelectField label="Project manager" value={f.projectManagerId} onChange={set('projectManagerId')} options={employees.data ?? []} placeholder="Not assigned" hint="Added to the team automatically." />
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <TextField label="Start date" type="date" value={f.startDate} onChange={set('startDate')} />
          <TextField label="Expected delivery" type="date" value={f.expectedDeliveryDate} onChange={set('expectedDeliveryDate')} error={errors.expectedDeliveryDate} />
          <SelectField label="Priority" value={f.priority} onChange={set('priority')} options={PRIORITIES.map((x) => ({ value: x, label: humanize(x) }))} />
        </div>
        <div className="grid grid-cols-[1fr_120px] gap-3">
          <TextField label="Budget" inputMode="decimal" value={f.budget} onChange={set('budget')} error={errors.budget} />
          <SelectField label="Currency" value={f.budgetCurrency} onChange={set('budgetCurrency')} options={CURRENCY_OPTIONS} />
        </div>
        <TextAreaField label="Description" rows={4} value={f.description} onChange={set('description')} maxLength={10000} />
        <TextAreaField label="Internal notes" rows={3} value={f.internalNotes} onChange={set('internalNotes')} maxLength={10000} hint="Visible to the project team only." />
      </div>
    </Drawer>
  );
}

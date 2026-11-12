import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Drawer } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { humanize } from '@/components/ui/StatusBadge';
import { api } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { asOption, useOptions } from '@/lib/api/options';
import { useAuth } from '@/lib/auth/AuthContext';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { CURRENCY_OPTIONS } from '@/lib/money';
import { P } from '@/lib/permissions';
import { PRIORITIES, type LeadRow, type LeadWrite } from './types';

const blank = (s: string) => (s.trim() === '' ? null : s.trim());

/** Create or edit a lead. Duplicate warnings from the API are shown and can be overridden deliberately. */
export function LeadForm({ open, onOpenChange, lead, onSaved }: { open: boolean; onOpenChange: (o: boolean) => void; lead?: LeadRow; onSaved: (id: string) => void }) {
  const { can } = useAuth();
  const all = can(P.LEAD_MANAGE_ALL);
  const services = useOptions('/catalog/services?activeOnly=true', asOption('name'), open);
  const sources = useOptions('/settings/lead-sources', asOption('name'), open);
  const employees = useOptions('/employees/options', asOption('name'), open && all);
  const [f, setF] = useState(() => init(lead));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [duplicate, setDuplicate] = useState<string | null>(null);
  const set = (k: keyof ReturnType<typeof init>) => (e: { target: { value: string } }) => setF((p) => ({ ...p, [k]: e.target.value }));

  const save = useApiMutation((allowDuplicate: boolean) => {
    const body: LeadWrite = {
      name: f.name.trim(), company: blank(f.company), email: blank(f.email), phone: blank(f.phone), country: blank(f.country), industry: blank(f.industry),
      requiredServiceId: blank(f.requiredServiceId), estimatedBudget: blank(f.estimatedBudget), budgetCurrency: blank(f.estimatedBudget) ? f.budgetCurrency : null,
      leadSourceId: blank(f.leadSourceId), assignedEmployeeId: blank(f.assignedEmployeeId),
      priority: f.priority, followUpAt: f.followUpAt ? fromLocalInput(f.followUpAt) : null, note: lead ? null : blank(f.note),
      allowDuplicate, version: lead?.version,
    };
    return lead ? api<LeadRow>(`/leads/${lead.id}`, { method: 'PUT', body }) : api<LeadRow>('/leads', { method: 'POST', body });
  }, {
    success: lead ? 'Lead updated.' : 'Lead created.', invalidate: [['leads']], silentError: true,
    onSuccess: (r) => { onOpenChange(false); onSaved(r.id); },
  });

  const submit = (allowDuplicate: boolean) => {
    setErrors({});
    if (!f.name.trim()) { setErrors({ name: 'Enter the lead name.' }); return; }
    save.mutate(allowDuplicate, {
      onError: (e) => {
        if (e instanceof ApiError && e.code === 'POSSIBLE_DUPLICATE') { setDuplicate(e.message); return; }
        if (e instanceof ApiError && e.fieldErrors.length) { setErrors(Object.fromEntries(e.fieldErrors.map((x) => [x.field, x.message]))); return; }
        setErrors({ form: e instanceof Error ? e.message : 'Could not save.' });
      },
    });
  };

  return (
    <Drawer open={open} onOpenChange={onOpenChange} title={lead ? 'Edit lead' : 'New lead'}
      footer={<>
        <Button onClick={() => onOpenChange(false)}>Cancel</Button>
        {duplicate && <Button variant="secondary" loading={save.isPending} onClick={() => submit(true)}>Save anyway</Button>}
        <Button variant="primary" loading={save.isPending} onClick={() => submit(false)}>{lead ? 'Save changes' : 'Create lead'}</Button>
      </>}>
      <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); submit(false); }}>
        {duplicate && <p role="alert" className="rounded-[6px] border border-mkh-red p-3 text-[14px]">{duplicate} Check the existing lead, or choose “Save anyway”.</p>}
        {errors.form && <p role="alert" className="text-[14px] text-mkh-red">{errors.form}</p>}
        <TextField label="Name" required value={f.name} onChange={set('name')} error={errors.name} maxLength={160} />
        <TextField label="Company" value={f.company} onChange={set('company')} maxLength={160} />
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <TextField label="Email" type="email" value={f.email} onChange={set('email')} error={errors.email} maxLength={254} />
          <TextField label="Phone" value={f.phone} onChange={set('phone')} error={errors.phone} maxLength={40} />
          <TextField label="Country" value={f.country} onChange={set('country')} maxLength={80} />
          <TextField label="Industry" value={f.industry} onChange={set('industry')} maxLength={80} />
        </div>
        <SelectField label="Service needed" value={f.requiredServiceId} onChange={set('requiredServiceId')} options={services.data ?? []} placeholder="Not decided" />
        <div className="grid grid-cols-[1fr_120px] gap-3">
          <TextField label="Estimated budget" inputMode="decimal" value={f.estimatedBudget} onChange={set('estimatedBudget')} error={errors.estimatedBudget} />
          <SelectField label="Currency" value={f.budgetCurrency} onChange={set('budgetCurrency')} options={CURRENCY_OPTIONS} />
        </div>
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <SelectField label="Source" value={f.leadSourceId} onChange={set('leadSourceId')} options={sources.data ?? []} placeholder="Not recorded" />
          <SelectField label="Priority" value={f.priority} onChange={set('priority')} options={PRIORITIES.map((p) => ({ value: p, label: humanize(p) }))} />
          {all && <SelectField label="Assigned to" value={f.assignedEmployeeId} onChange={set('assignedEmployeeId')} options={employees.data ?? []} placeholder="Unassigned" />}
        </div>
        <TextField label="Next follow-up" type="datetime-local" value={f.followUpAt} onChange={set('followUpAt')} hint="Karachi time. The assigned employee is reminded." />
        {!lead && <TextAreaField label="First note" rows={3} value={f.note} onChange={set('note')} maxLength={10000} />}
      </form>
    </Drawer>
  );
}

function init(l?: LeadRow) {
  const local = l?.followUpAt ? toLocalInput(l.followUpAt) : '';
  return {
    name: l?.name ?? '', company: l?.company ?? '', email: l?.email ?? '', phone: l?.phone ?? '', country: l?.country ?? '', industry: l?.industry ?? '',
    requiredServiceId: l?.requiredServiceId ?? '', estimatedBudget: l?.estimatedBudget != null ? String(l.estimatedBudget) : '', budgetCurrency: l?.budgetCurrency ?? 'PKR',
    leadSourceId: l?.leadSourceId ?? '', assignedEmployeeId: l?.assignedEmployeeId ?? '',
    priority: l?.priority ?? 'MEDIUM', followUpAt: local, note: '',
  };
}

/** ISO instant → value for <input type="datetime-local"> in Karachi time. */
export function toLocalInput(iso: string): string {
  const d = new Date(new Date(iso).getTime() + 5 * 3600_000);
  return d.toISOString().slice(0, 16);
}

/** <input type="datetime-local"> value, read as Karachi time → ISO instant. */
export function fromLocalInput(value: string): string {
  return new Date(`${value}:00+05:00`).toISOString();
}

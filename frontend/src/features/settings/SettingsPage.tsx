import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Modal } from '@/components/ui/Dialog';
import { SelectField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { StatusBadge, humanize } from '@/components/ui/StatusBadge';
import { Tabs } from '@/components/ui/Tabs';
import { api } from '@/lib/api/client';
import { useAuth } from '@/lib/auth/AuthContext';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { CURRENCY_OPTIONS } from '@/lib/money';
import { P } from '@/lib/permissions';
import { EmailDeliveriesPanel } from './EmailDeliveriesPanel';

interface Company { legalName: string; displayName: string; addressLine1: string | null; addressLine2: string | null; city: string | null; country: string | null; email: string | null;
  phone: string | null; website: string | null; founderDisplayName: string; founderTitle: string; defaultTaxRate: number | string; quotationValidityDays: number; invoiceDueDays: number;
  retainerDraftLeadDays: number; version: number }
interface Bank { id: string | null; label: string; accountTitle: string; bankName: string; accountNumber: string; iban: string | null; swiftCode: string | null; currency: string | null; isDefault: boolean; active: boolean }
interface Sequence { name: string; prefix: string; nextValue: number; padding: number }
interface RefItem { id: string; name: string; active: boolean; sortOrder: number }

export function SettingsPage() {
  const { can } = useAuth();
  const tabs = [
    ...(can(P.COMPANY_SETTINGS_MANAGE) ? [
      { value: 'company', label: 'Company', content: <CompanyPanel /> },
      { value: 'banks', label: 'Bank accounts', content: <BanksPanel /> },
      { value: 'numbering', label: 'Numbering', content: <SequencesPanel /> },
    ] : []),
    ...(can(P.REFERENCE_DATA_MANAGE) ? [{ value: 'lists', label: 'Lists', content: <ListsPanel /> }] : []),
    ...(can(P.EMAIL_DELIVERY_MANAGE) ? [{ value: 'email', label: 'Email delivery', content: <EmailDeliveriesPanel /> }] : []),
  ];
  return (<><PageHeader title="Settings" subtitle="Company details printed on documents, defaults, numbering and lists." /><Tabs tabs={tabs} /></>);
}

function CompanyPanel() {
  const q = useQuery({ queryKey: ['settings', 'company'], queryFn: () => api<Company>('/settings/company') });
  if (q.error) return <ErrorState error={q.error} />;
  if (!q.data) return <Skeleton className="h-64" />;
  return <CompanyForm key={q.data.version} initial={q.data} />;
}

function CompanyForm({ initial }: { initial: Company }) {
  const [f, setF] = useState<Company>(initial);
  const save = useApiMutation(() => api('/settings/company', { method: 'PUT', body: f }), { success: 'Company settings saved.', invalidate: [['settings']] });
  const set = (k: keyof Company) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const s = (v: string | number | null) => (v === null ? '' : String(v));
  return (
    <form className="flex flex-col gap-6" onSubmit={(e) => { e.preventDefault(); save.mutate(undefined); }}>
      <Section title="Identity">
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
          <TextField label="Legal name" required value={f.legalName} onChange={set('legalName')} maxLength={160} />
          <TextField label="Display name" required value={f.displayName} onChange={set('displayName')} maxLength={160} />
          <TextField label="Address line 1" value={s(f.addressLine1)} onChange={set('addressLine1')} />
          <TextField label="Address line 2" value={s(f.addressLine2)} onChange={set('addressLine2')} />
          <TextField label="City" value={s(f.city)} onChange={set('city')} />
          <TextField label="Country" value={s(f.country)} onChange={set('country')} />
          <TextField label="Email" type="email" value={s(f.email)} onChange={set('email')} />
          <TextField label="Phone" value={s(f.phone)} onChange={set('phone')} />
          <TextField label="Website" value={s(f.website)} onChange={set('website')} />
        </div>
      </Section>
      <Section title="Signature on invoices">
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
          <TextField label="Name" required value={f.founderDisplayName} onChange={set('founderDisplayName')} />
          <TextField label="Title" required value={f.founderTitle} onChange={set('founderTitle')} />
        </div>
      </Section>
      <Section title="Defaults">
        <div className="grid grid-cols-1 gap-4 md:grid-cols-4">
          <TextField label="Default tax %" inputMode="decimal" value={s(f.defaultTaxRate)} onChange={set('defaultTaxRate')} hint="Used when a service has no rate. Currently confirmed as 0 %." />
          <TextField label="Quotation validity (days)" type="number" min={1} value={s(f.quotationValidityDays)} onChange={set('quotationValidityDays')} />
          <TextField label="Invoice due (days)" type="number" min={0} value={s(f.invoiceDueDays)} onChange={set('invoiceDueDays')} />
          <TextField label="Retainer draft lead (days)" type="number" min={0} value={s(f.retainerDraftLeadDays)} onChange={set('retainerDraftLeadDays')} hint="Drafts appear this many days before billing." />
        </div>
      </Section>
      <div><Button type="submit" variant="primary" loading={save.isPending}>Save company settings</Button></div>
    </form>
  );
}

function BanksPanel() {
  const q = useQuery({ queryKey: ['settings', 'banks'], queryFn: () => api<Bank[]>('/settings/bank-accounts') });
  const [edit, setEdit] = useState<Bank | null>(null);
  const save = useApiMutation(() => api('/settings/bank-accounts', { method: 'POST', body: edit }), { success: 'Bank account saved.', invalidate: [['settings', 'banks']], onSuccess: () => setEdit(null) });
  const set = (k: keyof Bank) => (e: { target: { value: string } }) => setEdit((x) => ({ ...x!, [k]: e.target.value || null }));
  return (
    <Section title="Bank accounts" actions={<Button size="sm" onClick={() => setEdit({ id: null, label: '', accountTitle: '', bankName: '', accountNumber: '', iban: null, swiftCode: null, currency: 'PKR', isDefault: false, active: true })}>Add account</Button>}>
      {!q.data ? <Skeleton className="h-24" /> : q.data.length === 0 ? <p className="text-[14px] text-steel">No bank accounts.</p> : (
        <ul className="divide-y divide-line">{q.data.map((b) => (
          <li key={b.id} className="flex items-center justify-between gap-3 py-2.5 text-[14px]">
            <span><span className="font-semibold">{b.label}</span> · {b.bankName} · {b.accountTitle} · {b.currency ?? 'any currency'} {b.isDefault && <StatusBadge label="Default" tone="positive" />} {!b.active && <StatusBadge label="Inactive" tone="muted" />}</span>
            <Button size="sm" variant="ghost" onClick={() => setEdit(b)}>Edit</Button>
          </li>))}</ul>)}
      <Modal open={edit !== null} onOpenChange={() => setEdit(null)} title={edit?.id ? 'Edit bank account' : 'New bank account'} description="Printed on invoices in the bank details block."
        footer={<><Button onClick={() => setEdit(null)}>Cancel</Button><Button variant="primary" disabled={!edit?.label || !edit?.accountTitle || !edit?.bankName || !edit?.accountNumber} loading={save.isPending} onClick={() => save.mutate(undefined)}>Save</Button></>}>
        {edit && <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          <TextField label="Label" required value={edit.label} onChange={set('label')} maxLength={80} />
          <SelectField label="Currency" value={edit.currency ?? ''} onChange={set('currency')} options={CURRENCY_OPTIONS} placeholder="Any" />
          <TextField label="Account title" required value={edit.accountTitle} onChange={set('accountTitle')} />
          <TextField label="Bank name" required value={edit.bankName} onChange={set('bankName')} />
          <TextField label="Account number" required value={edit.accountNumber} onChange={set('accountNumber')} />
          <TextField label="IBAN" value={edit.iban ?? ''} onChange={set('iban')} />
          <TextField label="SWIFT" value={edit.swiftCode ?? ''} onChange={set('swiftCode')} />
          <div className="flex flex-col justify-end gap-2 text-[14px]">
            <label className="flex items-center gap-2"><input type="checkbox" checked={edit.isDefault} onChange={(e) => setEdit((x) => ({ ...x!, isDefault: e.target.checked }))} /> Default for this currency</label>
            <label className="flex items-center gap-2"><input type="checkbox" checked={edit.active} onChange={(e) => setEdit((x) => ({ ...x!, active: e.target.checked }))} /> Active</label>
          </div>
        </div>}
      </Modal>
    </Section>
  );
}

function SequencesPanel() {
  const q = useQuery({ queryKey: ['settings', 'sequences'], queryFn: () => api<Sequence[]>('/settings/sequences') });
  const [edit, setEdit] = useState<{ name: string; nextValue: string } | null>(null);
  const save = useApiMutation(() => api(`/settings/sequences/${edit!.name}`, { method: 'PUT', body: { nextValue: Number(edit!.nextValue) } }), { success: 'Next number updated.', invalidate: [['settings', 'sequences']], onSuccess: () => setEdit(null) });
  return (
    <Section title="Document numbering">
      <p className="mb-3 text-[14px] text-steel">Numbers are assigned when a document is issued or sent, never reused. You can move a counter forward, not back.</p>
      {!q.data ? <Skeleton className="h-24" /> : (
        <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Document</th><th className="pb-2">Next number</th><th /></tr></thead>
          <tbody>{q.data.map((s) => <tr key={s.name} className="border-t border-line"><td className="py-2">{humanize(s.name)}</td><td className="py-2 font-semibold">{s.prefix}{String(s.nextValue).padStart(s.padding, '0')}</td>
            <td className="py-2 text-right"><Button size="sm" variant="ghost" onClick={() => setEdit({ name: s.name, nextValue: String(s.nextValue) })}>Change</Button></td></tr>)}</tbody></table>)}
      <Modal open={edit !== null} onOpenChange={() => setEdit(null)} title="Next number" footer={<><Button onClick={() => setEdit(null)}>Cancel</Button><Button variant="primary" loading={save.isPending} onClick={() => save.mutate(undefined)}>Save</Button></>}>
        <TextField label="Next value" type="number" min={1} value={edit?.nextValue ?? ''} onChange={(e) => setEdit((x) => ({ ...x!, nextValue: e.target.value }))} />
      </Modal>
    </Section>
  );
}

function ListsPanel() {
  return (
    <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
      <RefList kind="lead-sources" title="Lead sources" />
      <RefList kind="departments" title="Departments" />
      <RefList kind="expense-categories" title="Expense categories" />
    </div>
  );
}

function RefList({ kind, title }: { kind: string; title: string }) {
  const q = useQuery({ queryKey: ['settings', kind], queryFn: () => api<RefItem[]>(`/settings/${kind}`) });
  const [name, setName] = useState('');
  const inv = [['settings', kind], ['options', `/settings/${kind}`]];
  const add = useApiMutation(() => api(`/settings/${kind}`, { method: 'POST', body: { name: name.trim(), active: true, sortOrder: (q.data?.length ?? 0) + 1 } }), { success: `${title.slice(0, -1)} added.`, invalidate: inv, onSuccess: () => setName('') });
  const toggle = useApiMutation((r: RefItem) => api(`/settings/${kind}/${r.id}`, { method: 'PUT', body: { name: r.name, active: !r.active, sortOrder: r.sortOrder } }), { success: 'Saved.', invalidate: inv });
  return (
    <Section title={title}>
      <form className="mb-3 flex gap-2" onSubmit={(e) => { e.preventDefault(); if (name.trim()) add.mutate(undefined); }}>
        <input aria-label={`New ${title.toLowerCase()}`} value={name} maxLength={80} onChange={(e) => setName(e.target.value)} className="h-9 flex-1 rounded-[6px] border border-line px-3 text-[14px] focus:border-ink focus:outline-none" />
        <Button type="submit" size="sm" loading={add.isPending}>Add</Button>
      </form>
      <ul className="flex flex-col gap-1">{(q.data ?? []).map((r) => (
        <li key={r.id} className="flex items-center justify-between text-[14px]"><span className={r.active ? '' : 'text-steel line-through'}>{r.name}</span>
          <Button size="sm" variant="ghost" onClick={() => toggle.mutate(r)}>{r.active ? 'Hide' : 'Restore'}</Button></li>))}</ul>
    </Section>
  );
}

import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Drawer, Modal } from '@/components/ui/Dialog';
import { SelectField, TextAreaField, TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { StatusBadge, humanize } from '@/components/ui/StatusBadge';
import { api } from '@/lib/api/client';
import { useAuth } from '@/lib/auth/AuthContext';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { CURRENCY_OPTIONS, money, type Amount } from '@/lib/money';
import { P } from '@/lib/permissions';

interface Category { id: string; name: string; iconKey: string | null; sortOrder: number; active: boolean }
interface Pkg { id: string | null; serviceId: string; name: string; description: string | null; features: string[]; price: Amount; currency: string; billingType: string;
  durationValue: number | null; durationUnit: string | null; sortOrder: number; active: boolean; version: number }
interface Service { id: string; categoryId: string; categoryName: string; name: string; description: string | null; pricingModel: string; basePrice: Amount; currency: string | null;
  defaultTaxRate: Amount; active: boolean; sortOrder: number; version: number; packages: Pkg[] }

/** Services and packages that quotations and invoices pick from (brand book p.17–19 categories). */
export function CatalogPage() {
  const { can } = useAuth();
  const manage = can(P.CATALOG_MANAGE);
  const cats = useQuery({ queryKey: ['catalog', 'categories'], queryFn: () => api<Category[]>('/catalog/categories') });
  const services = useQuery({ queryKey: ['catalog', 'services', 'all'], queryFn: () => api<Service[]>('/catalog/services') });
  const [svc, setSvc] = useState<Service | 'new' | null>(null);
  const [pkg, setPkg] = useState<{ service: Service; pkg?: Pkg } | null>(null);
  const [cat, setCat] = useState<Category | 'new' | null>(null);
  if (services.error) return <ErrorState error={services.error} onRetry={() => void services.refetch()} />;
  const grouped = (cats.data ?? []).map((c) => ({ c, items: (services.data ?? []).filter((s) => s.categoryId === c.id) }));
  return (
    <>
      <PageHeader title="Services" subtitle="What we sell. Prices and tax rates here fill quotation and invoice lines; they stay editable per document."
        actions={manage ? <><Button onClick={() => setCat('new')}>New category</Button><Button variant="primary" icon={<Plus size={16} />} onClick={() => setSvc('new')}>New service</Button></> : undefined} />
      {!services.data ? <Skeleton className="h-64" /> : (
        <div className="flex flex-col gap-6">
          {grouped.map(({ c, items }) => (
            <Section key={c.id} title={c.name} actions={manage ? <Button size="sm" variant="ghost" onClick={() => setCat(c)}>Edit category</Button> : undefined}>
              {items.length === 0 ? <p className="text-[14px] text-steel">No services in this category.</p> : (
                <ul className="divide-y divide-line">{items.map((s) => (
                  <li key={s.id} className="py-3">
                    <div className="flex flex-wrap items-start justify-between gap-3">
                      <div>
                        <p className="text-[15px] font-semibold">{s.name} {!s.active && <StatusBadge label="Inactive" tone="muted" />}</p>
                        <p className="text-[13px] text-steel">{humanize(s.pricingModel)}{s.basePrice != null ? ` · ${money(s.basePrice, s.currency)}` : ''} · tax {s.defaultTaxRate != null ? `${String(s.defaultTaxRate)}%` : 'company default'}</p>
                        {s.description && <p className="mt-1 max-w-2xl text-[14px]">{s.description}</p>}
                      </div>
                      {manage && <div className="flex gap-1"><Button size="sm" onClick={() => setSvc(s)}>Edit</Button><Button size="sm" onClick={() => setPkg({ service: s })}>Add package</Button></div>}
                    </div>
                    {s.packages.length > 0 && <ul className="mt-2 flex flex-wrap gap-2">{s.packages.map((p) => (
                      <li key={p.id}><button type="button" disabled={!manage} onClick={() => setPkg({ service: s, pkg: p })} className="rounded-[6px] border border-line px-3 py-1.5 text-left text-[13px] hover:border-ink disabled:hover:border-line">
                        <span className="font-semibold">{p.name}</span> · {money(p.price, p.currency)}{p.billingType === 'MONTHLY' ? '/month' : ''}{!p.active && ' · inactive'}</button></li>))}</ul>}
                  </li>))}</ul>)}
            </Section>
          ))}
        </div>
      )}
      {svc && <ServiceForm existing={svc === 'new' ? undefined : svc} categories={cats.data ?? []} onClose={() => setSvc(null)} />}
      {pkg && <PackageForm service={pkg.service} existing={pkg.pkg} onClose={() => setPkg(null)} />}
      {cat && <CategoryForm existing={cat === 'new' ? undefined : cat} onClose={() => setCat(null)} />}
    </>
  );
}

function ServiceForm({ existing, categories, onClose }: { existing?: Service; categories: Category[]; onClose: () => void }) {
  const [f, setF] = useState({ categoryId: existing?.categoryId ?? categories[0]?.id ?? '', name: existing?.name ?? '', description: existing?.description ?? '', pricingModel: existing?.pricingModel ?? 'ONE_TIME',
    basePrice: existing?.basePrice != null ? String(existing.basePrice) : '', currency: existing?.currency ?? 'PKR', defaultTaxRate: existing?.defaultTaxRate != null ? String(existing.defaultTaxRate) : '',
    active: existing?.active ?? true, sortOrder: String(existing?.sortOrder ?? 0) });
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const custom = f.pricingModel === 'CUSTOM_QUOTE';
  const save = useApiMutation(() => {
    const body = { id: existing?.id ?? null, categoryId: f.categoryId, name: f.name.trim(), description: f.description.trim() || null, pricingModel: f.pricingModel,
      basePrice: custom ? (f.basePrice || null) : f.basePrice, currency: f.basePrice ? f.currency : null, defaultTaxRate: f.defaultTaxRate || null, active: f.active, sortOrder: Number(f.sortOrder || 0), version: existing?.version ?? 0, packages: [] };
    return existing ? api(`/catalog/services/${existing.id}`, { method: 'PUT', body }) : api('/catalog/services', { method: 'POST', body });
  }, { success: 'Service saved.', invalidate: [['catalog']], onSuccess: onClose });
  return (
    <Drawer open onOpenChange={onClose} title={existing ? 'Edit service' : 'New service'}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" disabled={!f.name.trim() || !f.categoryId || (!custom && !f.basePrice)} loading={save.isPending} onClick={() => save.mutate(undefined)}>Save service</Button></>}>
      <div className="flex flex-col gap-4">
        <SelectField label="Category" value={f.categoryId} onChange={set('categoryId')} options={categories.map((c) => ({ value: c.id, label: c.name }))} />
        <TextField label="Name" required value={f.name} onChange={set('name')} maxLength={120} />
        <TextAreaField label="Description" rows={3} value={f.description} onChange={set('description')} maxLength={4000} />
        <SelectField label="Pricing" value={f.pricingModel} onChange={set('pricingModel')} options={['ONE_TIME', 'MONTHLY_RETAINER', 'CUSTOM_QUOTE'].map((p) => ({ value: p, label: humanize(p) }))} />
        <div className="grid grid-cols-[1fr_120px] gap-3">
          <TextField label={custom ? 'Starting price (optional)' : 'Base price'} required={!custom} inputMode="decimal" value={f.basePrice} onChange={set('basePrice')} />
          <SelectField label="Currency" value={f.currency} onChange={set('currency')} options={CURRENCY_OPTIONS} />
        </div>
        <TextField label="Default tax %" inputMode="decimal" value={f.defaultTaxRate} onChange={set('defaultTaxRate')} placeholder="Company default" hint="Leave empty to use the company default (currently set in Settings)." />
        <TextField label="Sort order" type="number" value={f.sortOrder} onChange={set('sortOrder')} />
        <label className="flex items-center gap-2 text-[14px]"><input type="checkbox" checked={f.active} onChange={(e) => setF((x) => ({ ...x, active: e.target.checked }))} /> Active (offered on new documents)</label>
      </div>
    </Drawer>
  );
}

function PackageForm({ service, existing, onClose }: { service: Service; existing?: Pkg; onClose: () => void }) {
  const [f, setF] = useState({ name: existing?.name ?? '', description: existing?.description ?? '', features: (existing?.features ?? []).join('\n'), price: existing ? String(existing.price) : '',
    currency: existing?.currency ?? service.currency ?? 'PKR', billingType: existing?.billingType ?? (service.pricingModel === 'MONTHLY_RETAINER' ? 'MONTHLY' : 'ONE_TIME'),
    durationValue: existing?.durationValue != null ? String(existing.durationValue) : '', durationUnit: existing?.durationUnit ?? '', active: existing?.active ?? true });
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((x) => ({ ...x, [k]: e.target.value }));
  const save = useApiMutation(() => api(`/catalog/services/${service.id}/packages`, { method: 'POST', body: { id: existing?.id ?? null, serviceId: service.id, name: f.name.trim(), description: f.description.trim() || null,
    features: f.features.split('\n').map((x) => x.trim()).filter(Boolean), price: f.price, currency: f.currency, billingType: f.billingType, durationValue: f.durationValue ? Number(f.durationValue) : null,
    durationUnit: f.durationUnit || null, sortOrder: existing?.sortOrder ?? 0, active: f.active, version: existing?.version ?? 0 } }), { success: 'Package saved.', invalidate: [['catalog']], onSuccess: onClose });
  return (
    <Drawer open onOpenChange={onClose} title={`${existing ? 'Edit' : 'New'} package — ${service.name}`}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" disabled={!f.name.trim() || !f.price} loading={save.isPending} onClick={() => save.mutate(undefined)}>Save package</Button></>}>
      <div className="flex flex-col gap-4">
        <TextField label="Name" required value={f.name} onChange={set('name')} maxLength={120} />
        <div className="grid grid-cols-[1fr_120px] gap-3"><TextField label="Price" required inputMode="decimal" value={f.price} onChange={set('price')} /><SelectField label="Currency" value={f.currency} onChange={set('currency')} options={CURRENCY_OPTIONS} /></div>
        <SelectField label="Billing" value={f.billingType} onChange={set('billingType')} options={[{ value: 'ONE_TIME', label: 'One-time' }, { value: 'MONTHLY', label: 'Monthly' }]} />
        <div className="grid grid-cols-2 gap-3"><TextField label="Duration" type="number" min={1} value={f.durationValue} onChange={set('durationValue')} />
          <SelectField label="Unit" value={f.durationUnit} onChange={set('durationUnit')} options={['DAYS', 'WEEKS', 'MONTHS'].map((u) => ({ value: u, label: humanize(u) }))} placeholder="—" /></div>
        <TextAreaField label="Description" rows={2} value={f.description} onChange={set('description')} maxLength={4000} />
        <TextAreaField label="Features (one per line)" rows={5} value={f.features} onChange={set('features')} />
        <label className="flex items-center gap-2 text-[14px]"><input type="checkbox" checked={f.active} onChange={(e) => setF((x) => ({ ...x, active: e.target.checked }))} /> Active</label>
      </div>
    </Drawer>
  );
}

function CategoryForm({ existing, onClose }: { existing?: Category; onClose: () => void }) {
  const [f, setF] = useState({ name: existing?.name ?? '', iconKey: existing?.iconKey ?? 'target', sortOrder: String(existing?.sortOrder ?? 0), active: existing?.active ?? true });
  const save = useApiMutation(() => api('/catalog/categories', { method: 'POST', body: { id: existing?.id ?? null, name: f.name.trim(), iconKey: f.iconKey, sortOrder: Number(f.sortOrder || 0), active: f.active } }),
    { success: 'Category saved.', invalidate: [['catalog']], onSuccess: onClose });
  return (
    <Modal open onOpenChange={onClose} title={existing ? 'Edit category' : 'New category'}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" disabled={!f.name.trim()} loading={save.isPending} onClick={() => save.mutate(undefined)}>Save</Button></>}>
      <div className="flex flex-col gap-4">
        <TextField label="Name" required value={f.name} onChange={(e) => setF((x) => ({ ...x, name: e.target.value }))} maxLength={80} />
        <SelectField label="Icon" value={f.iconKey} onChange={(e) => setF((x) => ({ ...x, iconKey: e.target.value }))} options={['monitor', 'code', 'target', 'pen', 'play', 'layers', 'zap', 'cpu'].map((i) => ({ value: i, label: humanize(i) }))} />
        <TextField label="Sort order" type="number" value={f.sortOrder} onChange={(e) => setF((x) => ({ ...x, sortOrder: e.target.value }))} />
        <label className="flex items-center gap-2 text-[14px]"><input type="checkbox" checked={f.active} onChange={(e) => setF((x) => ({ ...x, active: e.target.checked }))} /> Active</label>
      </div>
    </Modal>
  );
}

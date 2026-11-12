import { Plus, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import type { Option } from '@/components/ui/Field';
import { money } from '@/lib/money';
import { calculate } from './calc';

export interface EditableLine {
  key: string; serviceId: string; description: string; billingType?: 'ONE_TIME' | 'MONTHLY';
  quantity: string; unitPrice: string; discountAmount: string; taxRate: string; retainerStartDate?: string;
}
export interface ServiceOption extends Option { basePrice: number | string | null; currency: string | null; taxRate: number | string | null; description: string | null }

export const newLine = (defaults: Partial<EditableLine> = {}): EditableLine => ({
  key: crypto.randomUUID(), serviceId: '', description: '', quantity: '1', unitPrice: '', discountAmount: '', taxRate: '', ...defaults,
});

const cell = 'h-9 w-full rounded-[6px] border border-line bg-paper px-2 text-[14px] focus:border-ink focus:outline-none';

/**
 * Line editor shared by quotations (with one-time / monthly billing) and invoices. Choosing a service
 * fills description, price and its tax rate; everything stays editable. An empty tax rate means
 * "use the service or company default" on the server (C-07, default 0 %).
 */
export function LineItemsEditor({ lines, onChange, currency, services, monthly, errors }: {
  lines: EditableLine[]; onChange: (l: EditableLine[]) => void; currency: string; services: ServiceOption[]; monthly?: boolean; errors?: string;
}) {
  const update = (key: string, patch: Partial<EditableLine>) => onChange(lines.map((l) => (l.key === key ? { ...l, ...patch } : l)));
  const pickService = (key: string, id: string) => {
    const s = services.find((x) => x.value === id);
    update(key, s ? { serviceId: id, description: s.label, unitPrice: s.basePrice != null && s.currency === currency ? String(s.basePrice) : '',
      taxRate: s.taxRate != null ? String(s.taxRate) : '' } : { serviceId: '' });
  };
  const preview = calculate(lines.map((l) => ({ ...l, taxRate: l.taxRate || '0' })), '', '');

  return (
    <div className="flex flex-col gap-3">
      <div className="overflow-x-auto">
        <table className="w-full min-w-[820px] text-[13px]">
          <thead><tr className="text-left text-steel">
            <th className="w-44 pb-2 font-semibold">Service</th><th className="pb-2 font-semibold">Description</th>
            {monthly && <th className="w-32 pb-2 font-semibold">Billing</th>}
            <th className="w-20 pb-2 font-semibold">Qty</th><th className="w-28 pb-2 font-semibold">Unit price</th><th className="w-24 pb-2 font-semibold">Discount</th>
            <th className="w-20 pb-2 font-semibold">Tax %</th><th className="w-28 pb-2 text-right font-semibold">Line total</th><th className="w-10" />
          </tr></thead>
          <tbody>
            {lines.map((l, i) => (
              <tr key={l.key} className="align-top">
                <td className="py-1 pr-2"><select aria-label={`Line ${i + 1} service`} className={cell} value={l.serviceId} onChange={(e) => pickService(l.key, e.target.value)}>
                  <option value="">Custom</option>{services.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}</select></td>
                <td className="py-1 pr-2"><input aria-label={`Line ${i + 1} description`} className={cell} value={l.description} maxLength={300} onChange={(e) => update(l.key, { description: e.target.value })} /></td>
                {monthly && <td className="py-1 pr-2">
                  <select aria-label={`Line ${i + 1} billing`} className={cell} value={l.billingType} onChange={(e) => update(l.key, { billingType: e.target.value as EditableLine['billingType'] })}>
                    <option value="ONE_TIME">One-time</option><option value="MONTHLY">Monthly</option></select>
                  {l.billingType === 'MONTHLY' && <input aria-label={`Line ${i + 1} retainer start`} type="date" className={`${cell} mt-1`} value={l.retainerStartDate ?? ''} onChange={(e) => update(l.key, { retainerStartDate: e.target.value })} title="Retainer start date" />}
                </td>}
                <td className="py-1 pr-2"><input aria-label={`Line ${i + 1} quantity`} inputMode="decimal" className={cell} value={l.quantity} onChange={(e) => update(l.key, { quantity: e.target.value })} /></td>
                <td className="py-1 pr-2"><input aria-label={`Line ${i + 1} unit price`} inputMode="decimal" className={cell} value={l.unitPrice} onChange={(e) => update(l.key, { unitPrice: e.target.value })} /></td>
                <td className="py-1 pr-2"><input aria-label={`Line ${i + 1} discount`} inputMode="decimal" className={cell} value={l.discountAmount} placeholder="0" onChange={(e) => update(l.key, { discountAmount: e.target.value })} /></td>
                <td className="py-1 pr-2"><input aria-label={`Line ${i + 1} tax rate`} inputMode="decimal" className={cell} value={l.taxRate} placeholder="Default" onChange={(e) => update(l.key, { taxRate: e.target.value })} /></td>
                <td className="py-2 pr-2 text-right tabular-nums">{preview.error ? '—' : money(preview.lines[i]?.total ?? 0, currency)}</td>
                <td className="py-1"><button type="button" aria-label={`Remove line ${i + 1}`} disabled={lines.length === 1} className="p-2 text-steel hover:text-mkh-red disabled:opacity-30"
                  onClick={() => onChange(lines.filter((x) => x.key !== l.key))}><Trash2 size={15} /></button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {errors && <p role="alert" className="text-[13px] text-mkh-red">{errors}</p>}
      <div><Button size="sm" icon={<Plus size={14} />} onClick={() => onChange([...lines, newLine(monthly ? { billingType: 'ONE_TIME' } : {})])}>Add line</Button></div>
    </div>
  );
}

/** Totals box shown under an editor; labelled as a preview because the server's figures are final. */
export function TotalsPreview({ rows, currency }: { rows: [string, number][]; currency: string }) {
  return (
    <dl className="ml-auto flex w-full max-w-xs flex-col gap-1.5 text-[14px]">
      {rows.map(([label, value], i) => (
        <div key={label} className={`flex justify-between ${i === rows.length - 1 ? 'border-t border-line pt-1.5 font-extrabold' : ''}`}>
          <dt>{label}</dt><dd className="tabular-nums">{money(value, currency)}</dd>
        </div>
      ))}
      <p className="text-[12px] text-steel">Preview. The server calculates the final amounts when you save.</p>
    </dl>
  );
}

export function toLineBody(l: EditableLine) {
  const n = (s: string) => (s.trim() === '' ? null : s.trim());
  return { serviceId: l.serviceId || null, description: l.description.trim(), quantity: l.quantity.trim(), unitPrice: l.unitPrice.trim() || '0',
    discountAmount: n(l.discountAmount) ?? '0', taxRate: n(l.taxRate) };
}

export function validateLines(lines: EditableLine[]): string | undefined {
  for (const [i, l] of lines.entries()) {
    if (!l.description.trim()) return `Line ${i + 1}: enter a description.`;
    if (!(Number(l.quantity) > 0)) return `Line ${i + 1}: quantity must be above zero.`;
    if (l.unitPrice.trim() === '' || Number.isNaN(Number(l.unitPrice)) || Number(l.unitPrice) < 0) return `Line ${i + 1}: enter a unit price.`;
  }
  return undefined;
}

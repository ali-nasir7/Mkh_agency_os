/**
 * Preview of the server's DocumentCalculator (billing/domain) so editors can show totals while typing.
 * The server recalculates on save and its figures are the ones stored and printed. Works in integer
 * cents to avoid floating-point drift: gross = qty × price (HALF_UP), line discount, document discount
 * shared by largest remainder, tax per line rounded HALF_UP.
 */
export interface CalcLine { quantity: string; unitPrice: string; discountAmount: string; taxRate: string }
export interface CalcResult { gross: number; discount: number; tax: number; total: number; lines: { net: number; tax: number; total: number }[]; error?: string }

const cents = (v: string): number => {
  const n = Number(v);
  return Number.isFinite(n) ? Math.round(n * 100) : NaN;
};
const halfUp = (x: number) => Math.sign(x) * Math.round(Math.abs(x) + 1e-9);

export function calculate(lines: CalcLine[], discountType: '' | 'AMOUNT' | 'PERCENT', discountValue: string): CalcResult {
  const empty = { gross: 0, discount: 0, tax: 0, total: 0, lines: [] };
  const gross: number[] = []; const after: number[] = [];
  let lineDisc = 0;
  for (const l of lines) {
    const q = Number(l.quantity || '0'); const p = cents(l.unitPrice || '0'); const d = cents(l.discountAmount || '0');
    if (!Number.isFinite(q) || Number.isNaN(p) || Number.isNaN(d)) return { ...empty, error: 'Check the numbers on each line.' };
    const g = halfUp(q * p);
    if (d > g) return { ...empty, error: 'A line discount is larger than its amount.' };
    gross.push(g); after.push(g - d); lineDisc += d;
  }
  const sumAfter = after.reduce((a, b) => a + b, 0);
  let doc = 0;
  if (discountType === 'AMOUNT') doc = cents(discountValue || '0');
  if (discountType === 'PERCENT') doc = halfUp((sumAfter * Number(discountValue || '0')) / 100);
  if (Number.isNaN(doc) || doc > sumAfter) return { ...empty, error: 'The discount is larger than the amount of the lines.' };
  // largest-remainder allocation of the document discount
  const share = after.map(() => 0);
  if (doc > 0 && sumAfter > 0) {
    const exact = after.map((a) => (doc * a) / sumAfter);
    const floor = exact.map(Math.floor);
    let rest = doc - floor.reduce((a, b) => a + b, 0);
    const order = exact.map((e, i) => [e - floor[i]!, i] as const).sort((a, b) => b[0] - a[0] || a[1] - b[1]);
    for (const [, i] of order) { if (rest <= 0) break; floor[i]! += 1; rest -= 1; }
    floor.forEach((v, i) => { share[i] = v; });
  }
  const out = lines.map((l, i) => {
    const net = after[i]! - share[i]!;
    const tax = halfUp((net * Number(l.taxRate || '0')) / 100);
    return { net, tax, total: net + tax };
  });
  const tax = out.reduce((a, b) => a + b.tax, 0);
  const g = gross.reduce((a, b) => a + b, 0);
  return { gross: g / 100, discount: (lineDisc + doc) / 100, tax: tax / 100, total: (g - lineDisc - doc + tax) / 100,
    lines: out.map((o) => ({ net: o.net / 100, tax: o.tax / 100, total: o.total / 100 })) };
}

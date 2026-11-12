export type CurrencyCode = 'PKR' | 'USD' | 'CAD' | 'AED';
export interface Money { amount: string; currency: CurrencyCode }

const TZ = 'Asia/Karachi';

/** "PKR 65,000" for whole amounts, "USD 1,450.50" with cents. Amount is a decimal string from the API. */
export function formatMoney(money: Money | null | undefined): string {
  if (!money) return '—';
  const [intPart = '0', frac = ''] = money.amount.replace(/^-/, '').split('.');
  const negative = money.amount.startsWith('-');
  const grouped = intPart.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  const cents = frac.padEnd(2, '0').slice(0, 2);
  const body = cents === '00' ? grouped : `${grouped}.${cents}`;
  return `${negative ? '-' : ''}${money.currency} ${body}`;
}

/** 19-10-2026 (the reference invoice's format), in Karachi time. */
export function formatDate(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = iso.length === 10 ? new Date(`${iso}T00:00:00+05:00`) : new Date(iso);
  const parts = new Intl.DateTimeFormat('en-GB', { timeZone: TZ, day: '2-digit', month: '2-digit', year: 'numeric' }).formatToParts(d);
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? '';
  return `${get('day')}-${get('month')}-${get('year')}`;
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  return new Intl.DateTimeFormat('en-GB', { timeZone: TZ, day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
}

export function formatNumber(n: number): string {
  return new Intl.NumberFormat('en-US').format(n);
}

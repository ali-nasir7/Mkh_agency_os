import { formatMoney, type CurrencyCode } from './format';

/** API amounts arrive as JSON numbers or strings (BigDecimal); both format the same way. */
export type Amount = number | string | null | undefined;

export function money(amount: Amount, currency: string | null | undefined): string {
  if (amount === null || amount === undefined || !currency) return '—';
  return formatMoney({ amount: toFixed2(amount), currency: currency as CurrencyCode });
}

export function pkr(amount: Amount): string {
  return money(amount, 'PKR');
}

/** Exact 2-decimal string without floating-point surprises for string input. */
export function toFixed2(amount: number | string): string {
  if (typeof amount === 'number') return amount.toFixed(2);
  const [i = '0', f = ''] = amount.split('.');
  return `${i}.${f.padEnd(2, '0').slice(0, 2)}`;
}

export const CURRENCIES = ['PKR', 'USD', 'CAD', 'AED'] as const;
export const CURRENCY_OPTIONS = CURRENCIES.map((c) => ({ value: c, label: c }));

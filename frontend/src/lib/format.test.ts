import { describe, expect, it } from 'vitest';
import { formatDate, formatMoney } from './format';

describe('formatMoney', () => {
  it('matches the reference invoice style for whole amounts', () => {
    expect(formatMoney({ amount: '65000.00', currency: 'PKR' })).toBe('PKR 65,000');
  });
  it('keeps cents when present', () => {
    expect(formatMoney({ amount: '1450.5', currency: 'USD' })).toBe('USD 1,450.50');
  });
  it('handles negatives and missing values', () => {
    expect(formatMoney({ amount: '-1200.00', currency: 'AED' })).toBe('-AED 1,200');
    expect(formatMoney(null)).toBe('—');
  });
  it('does not use floating point', () => {
    expect(formatMoney({ amount: '12345678901234567.89', currency: 'PKR' })).toBe('PKR 12,345,678,901,234,567.89');
  });
});

describe('formatDate', () => {
  it('prints dd-mm-yyyy like the reference invoice', () => {
    expect(formatDate('2026-10-19')).toBe('19-10-2026');
  });
  it('uses Karachi time for timestamps', () => {
    expect(formatDate('2026-10-19T20:30:00Z')).toBe('20-10-2026');
  });
});

import { describe, expect, it } from 'vitest';
import { calculate } from './calc';

describe('document calculator preview (mirrors the server)', () => {
  it('matches the quote-to-cash figures verified against the server', () => {
    const r = calculate([
      { quantity: '1', unitPrice: '2000', discountAmount: '', taxRate: '0' },
      { quantity: '2', unitPrice: '150', discountAmount: '50', taxRate: '0' },
    ], 'PERCENT', '10');
    expect(r.gross).toBe(2300);
    expect(r.discount).toBe(275);
    expect(r.total).toBe(2025);
  });
  it('spreads an amount discount so line totals add up exactly', () => {
    const r = calculate([
      { quantity: '1', unitPrice: '10', discountAmount: '0', taxRate: '0' },
      { quantity: '1', unitPrice: '10', discountAmount: '0', taxRate: '0' },
      { quantity: '1', unitPrice: '10', discountAmount: '0', taxRate: '0' },
    ], 'AMOUNT', '10');
    expect(r.lines.map((l) => l.net)).toEqual([6.66, 6.67, 6.67].sort());
    expect(r.total).toBe(20);
  });
  it('taxes each line on its discounted amount', () => {
    const r = calculate([{ quantity: '1', unitPrice: '400', discountAmount: '0', taxRate: '5' }], '', '');
    expect(r.tax).toBe(20);
    expect(r.total).toBe(420);
  });
  it('rejects a discount larger than the lines', () => {
    expect(calculate([{ quantity: '1', unitPrice: '10', discountAmount: '0', taxRate: '0' }], 'AMOUNT', '11').error).toBeDefined();
  });
});

import { describe, expect, it } from 'vitest';
import { P, satisfies } from './permissions';

describe('satisfies', () => {
  const granted = new Set<string>([P.PROJECT_MANAGE_ALL, P.FINANCE_VIEW]);
  it('accepts a granted permission', () => expect(satisfies(granted, P.FINANCE_VIEW)).toBe(true));
  it('refuses a missing permission', () => expect(satisfies(granted, P.PAYMENT_MANAGE)).toBe(false));
  it('accepts any one of a list', () => expect(satisfies(granted, [P.PAYMENT_MANAGE, P.PROJECT_MANAGE_ALL])).toBe(true));
});

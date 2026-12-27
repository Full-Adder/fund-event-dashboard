import { describe, expect, it } from 'vitest';
import type { Holding } from '@/types';
import { isHoldingMissingNav } from '@/utils/holdings';
import { getStatusTone } from '@/utils/status';

describe('getStatusTone 状态色映射', () => {
  const expected: Record<string, string> = {
    PURCHASE: 'info',
    PAYING: 'info',
    SELLING: 'info',
    SELL_CONFIRMED: 'info',
    PAY_SUCCESS: 'success',
    BUY_CONFIRMED: 'success',
    ARRIVED: 'success',
    CANCELLED: 'muted',
    CLOSED: 'muted',
    PAY_FAILED: 'danger',
    REFUNDED: 'warn',
  };

  it('覆盖全部已知状态码', () => {
    for (const [code, tone] of Object.entries(expected)) {
      expect(getStatusTone(code), code).toBe(tone);
    }
  });

  it('未知/空状态回退为 info', () => {
    expect(getStatusTone('WAITING_SHARE_CONFIRM')).toBe('info');
    expect(getStatusTone('')).toBe('info');
    expect(getStatusTone(null)).toBe('info');
    expect(getStatusTone(undefined)).toBe('info');
  });
});

describe('isHoldingMissingNav', () => {
  const base: Holding = {
    productCode: 'F000001',
    shares: '100.00',
    nav: '1.2345',
    navTime: '2026-12-27T15:00:00+08:00',
    navAvailable: true,
    holdingAmount: '123.45',
  };

  it('navAvailable=true 且有持仓金额时视为有净值', () => {
    expect(isHoldingMissingNav(base)).toBe(false);
  });

  it('navAvailable=false 或持仓金额为空时视为无最新净值', () => {
    expect(isHoldingMissingNav({ ...base, navAvailable: false, nav: null, navTime: null, holdingAmount: null })).toBe(true);
    expect(isHoldingMissingNav({ ...base, holdingAmount: null })).toBe(true);
    expect(isHoldingMissingNav({ ...base, holdingAmount: '' })).toBe(true);
    expect(isHoldingMissingNav({ ...base, navAvailable: false })).toBe(true);
  });
});

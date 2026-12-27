import { describe, expect, it } from 'vitest';
import {
  EMPTY_PLACEHOLDER,
  formatAmount,
  formatClockTime,
  formatCurrency,
  formatDateTime,
  groupThousands,
} from '@/utils/format';

describe('formatDateTime', () => {
  it('带 +08:00 的时间展示为 YYYY-MM-DD HH:mm:ss', () => {
    expect(formatDateTime('2026-12-27T14:32:10+08:00')).toBe('2026-12-27 14:32:10');
    expect(formatDateTime('2026-12-27T15:00:00.000+08:00')).toBe('2026-12-27 15:00:00');
  });

  it('其他时区按 Asia/Shanghai 换算，不依赖浏览器本地时区', () => {
    expect(formatDateTime('2026-12-27T06:32:10Z')).toBe('2026-12-27 14:32:10');
    // UTC 23:30 对应上海次日 07:30，验证跨日换算
    expect(formatDateTime('2026-12-27T23:30:00Z')).toBe('2026-12-28 07:30:00');
    expect(formatDateTime('2026-12-27T23:30:00-05:00')).toBe('2026-12-28 12:30:00');
    expect(formatDateTime('2026-12-27T00:10:00+00:00')).toBe('2026-12-27 08:10:00');
  });

  it('无时区字符串按 Asia/Shanghai 墙上时间理解', () => {
    expect(formatDateTime('2026-12-27 15:00:00')).toBe('2026-12-27 15:00:00');
    expect(formatDateTime('2026-12-27 15:00:00.250')).toBe('2026-12-27 15:00:00');
    expect(formatDateTime('2026-12-27')).toBe('2026-12-27 00:00:00');
  });

  it('null / 空串 / 非法值统一显示为 —', () => {
    expect(formatDateTime(null)).toBe(EMPTY_PLACEHOLDER);
    expect(formatDateTime(undefined)).toBe(EMPTY_PLACEHOLDER);
    expect(formatDateTime('')).toBe(EMPTY_PLACEHOLDER);
    expect(formatDateTime('not-a-date')).toBe(EMPTY_PLACEHOLDER);
  });

  it('登录记录时间按 Asia/Shanghai 输出 HH:mm:ss', () => {
    expect(formatClockTime(new Date('2026-12-27T06:32:10Z'))).toBe('14:32:10');
  });
});

describe('金额格式化', () => {
  it('千分位分组保留小数位原样', () => {
    expect(groupThousands('110490.50')).toBe('110,490.50');
    expect(groupThousands('987662344.90')).toBe('987,662,344.90');
    expect(groupThousands('0.00')).toBe('0.00');
    expect(groupThousands('1234')).toBe('1,234');
    expect(groupThousands('1234.5')).toBe('1,234.5');
    expect(groupThousands('100')).toBe('100');
  });

  it('已带逗号/正负号的输入规范化后再分组', () => {
    expect(groupThousands('1,234,567.89')).toBe('1,234,567.89');
    expect(groupThousands('-1234567.89')).toBe('-1,234,567.89');
    expect(groupThousands('+1000')).toBe('1,000');
  });

  it('空值与非法内容', () => {
    expect(groupThousands(null)).toBe(EMPTY_PLACEHOLDER);
    expect(groupThousands(undefined)).toBe(EMPTY_PLACEHOLDER);
    expect(groupThousands('')).toBe(EMPTY_PLACEHOLDER);
    expect(groupThousands('abc')).toBe('abc');
  });

  it('formatAmount 不带货币符号，formatCurrency 加 ¥ 前缀', () => {
    expect(formatAmount('25000.00')).toBe('25,000.00');
    expect(formatCurrency('86417.50')).toBe('¥86,417.50');
    expect(formatCurrency('0.00')).toBe('¥0.00');
    expect(formatCurrency('110490.50')).toBe('¥110,490.50');
    expect(formatCurrency('-1234.50')).toBe('-¥1,234.50');
    expect(formatCurrency(null)).toBe(EMPTY_PLACEHOLDER);
  });
});

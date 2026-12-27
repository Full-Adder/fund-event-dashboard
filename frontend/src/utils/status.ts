import type { StatusTone } from '@/types';

/** 订单状态码 → 展示色调（与原型一致；未登记的新状态按 info 展示，状态名原样保留） */
const STATUS_TONE_MAP: Record<string, StatusTone> = {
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

export function getStatusTone(statusCode: string | null | undefined): StatusTone {
  if (!statusCode) return 'info';
  return STATUS_TONE_MAP[statusCode] ?? 'info';
}

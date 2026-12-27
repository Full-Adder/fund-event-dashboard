import type { Holding } from '@/types';

/** 无最新净值：navAvailable=false，或后端未给出持仓金额（此时净值/净值时间也应为 null） */
export function isHoldingMissingNav(holding: Holding): boolean {
  return holding.navAvailable === false || holding.holdingAmount == null || holding.holdingAmount === '';
}

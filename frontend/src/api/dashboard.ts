import { ApiError, http, isRecord, normalizeApiError } from './http';
import type { ApiEnvelope, DashboardData, Holding, RecentOrder } from '@/types';

function toText(value: unknown, fallback = ''): string {
  if (typeof value === 'string') return value;
  if (typeof value === 'number' && Number.isFinite(value)) return String(value);
  return fallback;
}

function normalizeOrder(raw: Record<string, unknown>): RecentOrder {
  return {
    orderId: toText(raw.orderId),
    orderType: toText(raw.orderType),
    productCode: toText(raw.productCode),
    orderAmount: toText(raw.orderAmount),
    statusCode: toText(raw.statusCode),
    statusName: toText(raw.statusName),
    updatedAt: toText(raw.updatedAt),
  };
}

function normalizeHolding(raw: Record<string, unknown>): Holding {
  const holdingAmount = typeof raw.holdingAmount === 'string' ? raw.holdingAmount : null;
  const nav = typeof raw.nav === 'string' ? raw.nav : null;
  const navTime = typeof raw.navTime === 'string' ? raw.navTime : null;
  // 兼容未显式返回 navAvailable 的旧报文：有持仓金额即视为有净值
  const navAvailable = typeof raw.navAvailable === 'boolean' ? raw.navAvailable : holdingAmount !== null;
  return {
    productCode: toText(raw.productCode),
    shares: toText(raw.shares),
    nav,
    navTime,
    navAvailable,
    holdingAmount,
  };
}

/** 只做字段兜底与类型归一，不改写金额/份额/净值字符串，也不在前端重算或重排 */
export function normalizeDashboardData(raw: unknown, fallbackUserId: string): DashboardData {
  if (!isRecord(raw)) {
    throw new ApiError('看板数据格式异常', { code: 'INVALID_RESPONSE' });
  }
  return {
    userId: toText(raw.userId, fallbackUserId) || fallbackUserId,
    recentOrders: Array.isArray(raw.recentOrders) ? raw.recentOrders.filter(isRecord).map(normalizeOrder) : [],
    holdings: Array.isArray(raw.holdings) ? raw.holdings.filter(isRecord).map(normalizeHolding) : [],
    totalHoldingAmount: typeof raw.totalHoldingAmount === 'string' ? raw.totalHoldingAmount : '0.00',
    dataUpdatedAt: typeof raw.dataUpdatedAt === 'string' ? raw.dataUpdatedAt : null,
  };
}

export async function fetchDashboard(userId: string): Promise<DashboardData> {
  const path = `/api/v1/dashboard/${encodeURIComponent(userId)}/getKanBan`;
  let response;
  try {
    response = await http.get<ApiEnvelope<DashboardData>>(path);
  } catch (cause) {
    throw normalizeApiError(cause);
  }

  const body: unknown = response.data;
  if (!isRecord(body) || body.code !== 'OK') {
    const code = isRecord(body) && typeof body.code === 'string' ? body.code : 'INVALID_RESPONSE';
    const message = isRecord(body) && typeof body.message === 'string' ? body.message : '看板数据格式异常';
    throw new ApiError(message, { status: response.status, code, body });
  }
  if (!isRecord(body.data)) {
    throw new ApiError('看板数据格式异常', { status: response.status, code: 'INVALID_RESPONSE', body });
  }
  return normalizeDashboardData(body.data, userId);
}

/** 后端统一响应包装：code=OK 视为成功，data 可能为 null */
export interface ApiEnvelope<T> {
  code: string;
  message: string;
  data: T | null;
}

export type ThemeName = 'light' | 'dark';

export type StatusTone = 'info' | 'success' | 'muted' | 'danger' | 'warn';

export interface RecentOrder {
  orderId: string;
  /** BUY / SELL */
  orderType: string;
  productCode: string;
  orderAmount: string;
  statusCode: string;
  statusName: string;
  updatedAt: string;
}

export interface Holding {
  productCode: string;
  shares: string;
  nav: string | null;
  navTime: string | null;
  navAvailable: boolean;
  holdingAmount: string | null;
}

export interface DashboardData {
  userId: string;
  recentOrders: RecentOrder[];
  holdings: Holding[];
  totalHoldingAmount: string;
  /** ISO-8601 带时区；空看板为 null */
  dataUpdatedAt: string | null;
}

export type EventType = 'order-status' | 'share-change' | 'nav';

export interface OrderStatusEvent {
  eventId: string;
  eventTime: string;
  userId: string;
  orderId: string;
  orderType: 'BUY' | 'SELL';
  productCode: string;
  orderAmount: string;
  toStatus: string;
}

export interface ShareChangeEvent {
  eventId: string;
  eventTime: string;
  userId: string;
  orderId: string;
  productCode: string;
  direction: 'BUY' | 'SELL';
  shares: string;
}

export interface NavEvent {
  eventId: string;
  eventTime: string;
  productCode: string;
  nav: string;
}

export type EventPayload = OrderStatusEvent | ShareChangeEvent | NavEvent;

export interface EventPayloadMap {
  'order-status': OrderStatusEvent;
  'share-change': ShareChangeEvent;
  nav: NavEvent;
}

export interface EventReceipt {
  eventId: string;
  duplicate: boolean;
  receivedAt: string;
}

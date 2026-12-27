import type { DashboardData } from '@/types';

/** 正常数据：3 笔持仓、5 笔订单（字段口径与接口契约一致，时间带 +08:00） */
export const normalDashboard: DashboardData = {
  userId: 'u_10001',
  recentOrders: [
    {
      orderId: 'ord-buy-20261227-0001',
      orderType: 'BUY',
      productCode: 'F000003',
      orderAmount: '86417.50',
      statusCode: 'BUY_CONFIRMED',
      statusName: '买入确认',
      updatedAt: '2026-12-27T14:32:10+08:00',
    },
    {
      orderId: 'ord-sell-20261227-0002',
      orderType: 'SELL',
      productCode: 'F000001',
      orderAmount: '12345.00',
      statusCode: 'SELL_CONFIRMED',
      statusName: '卖出确认',
      updatedAt: '2026-12-27T13:58:44+08:00',
    },
    {
      orderId: 'ord-buy-20261227-0003',
      orderType: 'BUY',
      productCode: 'F000002',
      orderAmount: '5000.00',
      statusCode: 'CANCELLED',
      statusName: '已取消',
      updatedAt: '2026-12-27T11:20:05+08:00',
    },
    {
      orderId: 'ord-buy-20261227-0004',
      orderType: 'BUY',
      productCode: 'F000001',
      orderAmount: '1234.50',
      statusCode: 'PAY_FAILED',
      statusName: '支付失败',
      updatedAt: '2026-12-27T10:15:27+08:00',
    },
    {
      orderId: 'ord-sell-20261226-0005',
      orderType: 'SELL',
      productCode: 'F000003',
      orderAmount: '25000.00',
      statusCode: 'ARRIVED',
      statusName: '到账',
      updatedAt: '2026-12-26T16:40:12+08:00',
    },
  ],
  holdings: [
    {
      productCode: 'F000003',
      shares: '25000.00',
      nav: '3.4567',
      navTime: '2026-12-27T15:00:00+08:00',
      navAvailable: true,
      holdingAmount: '86417.50',
    },
    {
      productCode: 'F000001',
      shares: '10000.00',
      nav: '1.2345',
      navTime: '2026-12-27T15:00:00+08:00',
      navAvailable: true,
      holdingAmount: '12345.00',
    },
    {
      productCode: 'F000002',
      shares: '5000.00',
      nav: '2.3456',
      navTime: '2026-12-27T15:00:00+08:00',
      navAvailable: true,
      holdingAmount: '11728.00',
    },
  ],
  totalHoldingAmount: '110490.50',
  dataUpdatedAt: '2026-12-27T15:00:02+08:00',
};

export const emptyDashboard: DashboardData = {
  userId: 'u_99999',
  recentOrders: [],
  holdings: [],
  totalHoldingAmount: '0.00',
  dataUpdatedAt: null,
};

/** 部分无净值：持仓顺序刻意不排序，用于验证前端不做二次排序、直接按后端顺序展示 */
export const noNavDashboard: DashboardData = {
  userId: 'u_10001',
  recentOrders: normalDashboard.recentOrders,
  holdings: [
    {
      productCode: 'F000002',
      shares: '5000.00',
      nav: '2.3456',
      navTime: '2026-12-27T15:00:00+08:00',
      navAvailable: true,
      holdingAmount: '11728.00',
    },
    {
      productCode: 'F000004',
      shares: '1000.00',
      nav: null,
      navTime: null,
      navAvailable: false,
      holdingAmount: null,
    },
    {
      productCode: 'F000001',
      shares: '10000.00',
      nav: '1.2345',
      navTime: '2026-12-27T15:00:00+08:00',
      navAvailable: true,
      holdingAmount: '12345.00',
    },
  ],
  totalHoldingAmount: '24073.00',
  dataUpdatedAt: '2026-12-27T15:00:02+08:00',
};

export const longUserId =
  'u_10001_EXTREMELY_LONG_USER_IDENTIFIER_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_END';
export const longOrderId =
  'ord-buy-20261227-0001-EXTERNAL-ORDER-NUMBER-ABCDEFGHIJKLMNOPQRSTUVWXYZ-0123456789-9876543210-END';
export const longProductCode =
  'F000001-EXTREMELY-LONG-PRODUCT-CODE-ABCDEFGHIJKLMNOPQRSTUVWXYZ-0123456789-9876543210-END';
export const longStatusName =
  '等待份额确认中（外部新增状态，名称较长用于验证截断与换行，不应撑破布局）';

export const longTextDashboard: DashboardData = {
  userId: longUserId,
  recentOrders: [
    {
      orderId: longOrderId,
      orderType: 'BUY',
      productCode: longProductCode,
      orderAmount: '987649999.90',
      statusCode: 'WAITING_SHARE_CONFIRM',
      statusName: longStatusName,
      updatedAt: '2026-12-27T14:32:10+08:00',
    },
  ],
  holdings: [
    {
      productCode: longProductCode,
      shares: '99999999.99',
      nav: '9.8765',
      navTime: '2026-12-27T15:00:00+08:00',
      navAvailable: true,
      holdingAmount: '987649999.90',
    },
  ],
  totalHoldingAmount: '987662344.90',
  dataUpdatedAt: '2026-12-27T15:00:02+08:00',
};

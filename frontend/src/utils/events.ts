import type { EventPayload, EventType, NavEvent, OrderStatusEvent, ShareChangeEvent } from '@/types';
import { getShanghaiParts } from './format';

export const EVENT_TYPE_LABELS: Record<EventType, string> = {
  'order-status': '订单状态',
  'share-change': '份额变动',
  nav: '基金净值',
};

/** eventId / userId / orderId / productCode 允许的字符与长度 */
export const IDENTIFIER_PATTERN = /^[A-Za-z0-9_.:-]{1,64}$/;
/** 带时区（Z 或 ±HH:mm）的 ISO-8601 时间 */
export const EVENT_TIME_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})$/;

export const KNOWN_STATUS_CODES: { code: string; name: string }[] = [
  { code: 'PURCHASE', name: '购买' },
  { code: 'PAYING', name: '支付' },
  { code: 'PAY_SUCCESS', name: '支付成功' },
  { code: 'BUY_CONFIRMED', name: '买入确认' },
  { code: 'SELLING', name: '卖出' },
  { code: 'SELL_CONFIRMED', name: '卖出确认' },
  { code: 'ARRIVED', name: '到账' },
  { code: 'CANCELLED', name: '已取消' },
  { code: 'CLOSED', name: '已关闭' },
  { code: 'PAY_FAILED', name: '支付失败' },
  { code: 'REFUNDED', name: '已退款' },
];

const MONEY_PATTERN = /^\d+\.\d{2}$/;
const SHARES_PATTERN = /^\d+(?:\.\d{1,2})?$/;
const NAV_PATTERN = /^\d+\.\d{4}$/;
const ZERO_PATTERN = /^0+(?:\.0+)?$/;

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isNonEmptyString(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0;
}

function isIdentifier(value: unknown): value is string {
  return typeof value === 'string' && IDENTIFIER_PATTERN.test(value);
}

function isValidEventTime(value: unknown): value is string {
  return typeof value === 'string' && EVENT_TIME_PATTERN.test(value) && !Number.isNaN(Date.parse(value));
}

function isPositiveDecimal(value: unknown, pattern: RegExp): value is string {
  return typeof value === 'string' && pattern.test(value) && !ZERO_PATTERN.test(value);
}

export interface ValidationResult {
  valid: boolean;
  errors: string[];
}

const IDENTIFIER_HINT = '只能是 1–64 位字母、数字或 _ . : - 字符';

/** 按附录 A 契约做前端最小校验：必填、格式、枚举与数值精度；未知 toStatus 允许发送 */
export function validateEventPayload(eventType: EventType, payload: unknown): ValidationResult {
  const errors: string[] = [];
  if (!isObject(payload)) {
    return { valid: false, errors: ['请求体必须是一个 JSON 对象'] };
  }

  if (!isIdentifier(payload.eventId)) errors.push(`eventId 必填，${IDENTIFIER_HINT}`);
  if (!isValidEventTime(payload.eventTime)) {
    errors.push('eventTime 需为带时区的 ISO-8601 时间（如 2026-12-27T14:32:10.000+08:00）');
  }

  if (eventType === 'order-status') {
    if (!isIdentifier(payload.userId)) errors.push(`userId 必填，${IDENTIFIER_HINT}`);
    if (!isIdentifier(payload.orderId)) errors.push(`orderId 必填，${IDENTIFIER_HINT}`);
    if (!isIdentifier(payload.productCode)) errors.push(`productCode 必填，${IDENTIFIER_HINT}`);
    if (payload.orderType !== 'BUY' && payload.orderType !== 'SELL') errors.push('orderType 必须为 BUY 或 SELL');
    if (!isPositiveDecimal(payload.orderAmount, MONEY_PATTERN)) {
      errors.push('orderAmount 需为保留 2 位小数的正数金额字符串（如 25000.00）');
    }
    if (!isNonEmptyString(payload.toStatus)) errors.push('toStatus 必填（未登记的新状态码也可原样发送）');
  } else if (eventType === 'share-change') {
    if (!isIdentifier(payload.userId)) errors.push(`userId 必填，${IDENTIFIER_HINT}`);
    if (!isIdentifier(payload.orderId)) errors.push(`orderId 必填，${IDENTIFIER_HINT}`);
    if (!isIdentifier(payload.productCode)) errors.push(`productCode 必填，${IDENTIFIER_HINT}`);
    if (payload.direction !== 'BUY' && payload.direction !== 'SELL') errors.push('direction 必须为 BUY 或 SELL');
    if (!isPositiveDecimal(payload.shares, SHARES_PATTERN)) {
      errors.push('shares 需为大于 0 且最多 2 位小数的十进制字符串（如 100.00）');
    }
  } else if (eventType === 'nav') {
    if (!isIdentifier(payload.productCode)) errors.push(`productCode 必填，${IDENTIFIER_HINT}`);
    if (!isPositiveDecimal(payload.nav, NAV_PATTERN)) {
      errors.push('nav 需为保留 4 位小数的正数净值字符串（如 1.2345）');
    }
  } else {
    errors.push('未知的事件类型');
  }

  return { valid: errors.length === 0, errors };
}

/** 当前时刻的带时区 ISO-8601 字符串（Asia/Shanghai，毫秒精度，如 2026-12-27T14:32:10.250+08:00） */
export function formatEventTime(date: Date = new Date()): string {
  const parts = getShanghaiParts(date);
  const millis = String(date.getMilliseconds()).padStart(3, '0');
  return `${parts.year}-${parts.month}-${parts.day}T${parts.hour}:${parts.minute}:${parts.second}.${millis}+08:00`;
}

let idSequence = 0;

/** 生成唯一 eventId：字母数字与连字符组成，长度远小于 64 */
export function generateEventId(prefix = 'evt'): string {
  idSequence = (idSequence + 1) % 46_656;
  const random = Math.random().toString(36).slice(2, 6).padEnd(4, '0');
  return `${prefix}-${Date.now().toString(36)}-${idSequence.toString(36)}-${random}`.slice(0, 64);
}

export type ParseJsonResult =
  | { ok: true; value: Record<string, unknown> }
  | { ok: false; error: string };

/** 解析 JSON 对象文本；数组、null 与标量都视为不合法 */
export function parseJsonObject(text: string): ParseJsonResult {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch (error) {
    const detail = error instanceof Error ? error.message : String(error);
    return { ok: false, error: `JSON 解析失败：${detail}` };
  }
  if (!isObject(parsed)) {
    return { ok: false, error: '请求体必须是一个 JSON 对象' };
  }
  return { ok: true, value: parsed };
}

export type ScenarioKey = 'normal-buy' | 'out-of-order' | 'missing-middle-status' | 'stale-nav';

export interface ScenarioParams {
  userId: string;
  productCode: string;
  now?: Date;
}

export interface ScenarioStep {
  eventType: EventType;
  label: string;
  payload: EventPayload;
  /** 发送该步骤前的等待毫秒数，用于验证短等待窗口与挂起补处理 */
  delayBeforeMs?: number;
}

export interface ScenarioPlan {
  key: ScenarioKey;
  title: string;
  steps: ScenarioStep[];
}

export const SCENARIO_TITLES: Record<ScenarioKey, string> = {
  'normal-buy': '正常买入流程',
  'out-of-order': '乱序（先卖后买）',
  'missing-middle-status': '状态缺中间态',
  'stale-nav': '旧净值晚到',
};

export const SCENARIO_DESCRIPTIONS: Record<ScenarioKey, string> = {
  'normal-buy':
    '按 PURCHASE → PAYING → PAY_SUCCESS → BUY_CONFIRMED 发送订单状态，并配套发送净值 1.2345 与买入份额 100.00；订单号自动生成，订单金额 25000.00。',
  'out-of-order':
    '先发送 SELL 40.00（份额不足时挂起），等待约 0.9 秒后再发送事件时间更早的 BUY 100.00；配合净值事件，处理后份额应增加 60.00。',
  'missing-middle-status':
    '先发送 PURCHASE，再发送 PAY_SUCCESS（缺少 PAYING，状态会等待），等待约 0.9 秒后补发事件时间更早的 PAYING；补齐后应回放为「支付成功」。',
  'stale-nav':
    '先发送较新的净值 2.0000，再发送事件时间更早的旧净值 1.0000；最新净值应保持 2.0000，不被旧事件覆盖。',
};

const SCENARIO_WAIT_MS = 900;

function statusPayload(eventTime: string, rest: Omit<OrderStatusEvent, 'eventId' | 'eventTime'>): OrderStatusEvent {
  return { eventId: generateEventId('evt-st'), eventTime, ...rest };
}

function sharePayload(eventTime: string, rest: Omit<ShareChangeEvent, 'eventId' | 'eventTime'>): ShareChangeEvent {
  return { eventId: generateEventId('evt-sh'), eventTime, ...rest };
}

function navPayload(eventTime: string, rest: Omit<NavEvent, 'eventId' | 'eventTime'>): NavEvent {
  return { eventId: generateEventId('evt-nav'), eventTime, ...rest };
}

/**
 * 构造预设场景步骤（纯函数）：每次调用生成新的 eventId / orderId，并把 eventTime 放在当前时间之前，
 * 保证事件在发送完成后已越过等待窗口，便于立刻打开看板验证最终一致结果。
 */
export function buildScenario(key: ScenarioKey, params: ScenarioParams): ScenarioPlan {
  const now = params.now ?? new Date();
  const base = now.getTime() - 10_000;
  const seed = `${now.getTime().toString(36)}${Math.random().toString(36).slice(2, 6).padEnd(4, '0')}`;
  const { userId, productCode } = params;
  const at = (offsetMs: number): string => formatEventTime(new Date(base + offsetMs));
  const title = SCENARIO_TITLES[key];
  const steps: ScenarioStep[] = [];

  if (key === 'normal-buy') {
    const orderId = `ord-buy-${seed}`;
    const orderAmount = '25000.00';
    const common = { userId, orderId, orderType: 'BUY' as const, productCode, orderAmount };
    steps.push(
      { eventType: 'nav', label: '净值事件（1.2345）', payload: navPayload(at(0), { productCode, nav: '1.2345' }) },
      { eventType: 'order-status', label: '状态 PURCHASE（购买）', payload: statusPayload(at(1000), { ...common, toStatus: 'PURCHASE' }) },
      { eventType: 'order-status', label: '状态 PAYING（支付）', payload: statusPayload(at(2000), { ...common, toStatus: 'PAYING' }) },
      { eventType: 'order-status', label: '状态 PAY_SUCCESS（支付成功）', payload: statusPayload(at(3000), { ...common, toStatus: 'PAY_SUCCESS' }) },
      { eventType: 'order-status', label: '状态 BUY_CONFIRMED（买入确认）', payload: statusPayload(at(4000), { ...common, toStatus: 'BUY_CONFIRMED' }) },
      {
        eventType: 'share-change',
        label: '份额 BUY 100.00',
        payload: sharePayload(at(5000), { userId, orderId, productCode, direction: 'BUY', shares: '100.00' }),
      },
    );
    return { key, title, steps };
  }

  if (key === 'out-of-order') {
    const buyOrderId = `ord-buy-${seed}`;
    const sellOrderId = `ord-sell-${seed}`;
    steps.push(
      { eventType: 'nav', label: '净值事件（1.2345）', payload: navPayload(at(0), { productCode, nav: '1.2345' }) },
      {
        eventType: 'share-change',
        label: '先发 SELL 40.00（事件时间更晚）',
        payload: sharePayload(at(3000), { userId, orderId: sellOrderId, productCode, direction: 'SELL', shares: '40.00' }),
      },
      {
        eventType: 'share-change',
        label: '后发 BUY 100.00（事件时间更早）',
        payload: sharePayload(at(2000), { userId, orderId: buyOrderId, productCode, direction: 'BUY', shares: '100.00' }),
        delayBeforeMs: SCENARIO_WAIT_MS,
      },
    );
    return { key, title, steps };
  }

  if (key === 'missing-middle-status') {
    const orderId = `ord-buy-${seed}`;
    const common = { userId, orderId, orderType: 'BUY' as const, productCode, orderAmount: '25000.00' };
    steps.push(
      { eventType: 'order-status', label: '状态 PURCHASE（购买）', payload: statusPayload(at(1000), { ...common, toStatus: 'PURCHASE' }) },
      {
        eventType: 'order-status',
        label: '状态 PAY_SUCCESS（缺 PAYING，会等待）',
        payload: statusPayload(at(3000), { ...common, toStatus: 'PAY_SUCCESS' }),
      },
      {
        eventType: 'order-status',
        label: '补发 PAYING（事件时间更早）',
        payload: statusPayload(at(2000), { ...common, toStatus: 'PAYING' }),
        delayBeforeMs: SCENARIO_WAIT_MS,
      },
    );
    return { key, title, steps };
  }

  // stale-nav：先发较新净值，再发事件时间更早的旧净值
  steps.push(
    { eventType: 'nav', label: '先发较新净值 2.0000（事件时间更晚）', payload: navPayload(at(2000), { productCode, nav: '2.0000' }) },
    { eventType: 'nav', label: '后发较旧净值 1.0000（事件时间更早）', payload: navPayload(at(0), { productCode, nav: '1.0000' }) },
  );
  return { key, title, steps };
}

export function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => {
    setTimeout(resolve, ms);
  });
}

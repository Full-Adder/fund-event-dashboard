import { describe, expect, it } from 'vitest';
import type { EventType, NavEvent, OrderStatusEvent, ShareChangeEvent } from '@/types';
import {
  EVENT_TIME_PATTERN,
  IDENTIFIER_PATTERN,
  SCENARIO_DESCRIPTIONS,
  SCENARIO_TITLES,
  buildScenario,
  formatEventTime,
  generateEventId,
  parseJsonObject,
  validateEventPayload,
  type ScenarioKey,
} from '@/utils/events';

const validOrderStatus: OrderStatusEvent = {
  eventId: 'evt-st-000001',
  eventTime: '2026-12-27T14:32:10.250+08:00',
  userId: 'u_10001',
  orderId: 'ord-buy-0001',
  orderType: 'BUY',
  productCode: 'F000001',
  orderAmount: '25000.00',
  toStatus: 'PAY_SUCCESS',
};

const validShareChange: ShareChangeEvent = {
  eventId: 'evt-sh-000001',
  eventTime: '2026-12-27T10:20:00.000+08:00',
  userId: 'u_10001',
  orderId: 'ord-buy-0001',
  productCode: 'F000001',
  direction: 'BUY',
  shares: '100.00',
};

const validNav: NavEvent = {
  eventId: 'evt-nav-000001',
  eventTime: '2026-12-27T15:00:00.000+08:00',
  productCode: 'F000001',
  nav: '1.2345',
};

function expectInvalid(eventType: EventType, payload: unknown, keyword: string): void {
  const result = validateEventPayload(eventType, payload);
  expect(result.valid).toBe(false);
  expect(result.errors.join('；')).toContain(keyword);
}

describe('validateEventPayload', () => {
  it('三类合法事件均通过校验', () => {
    expect(validateEventPayload('order-status', validOrderStatus)).toEqual({ valid: true, errors: [] });
    expect(validateEventPayload('share-change', validShareChange)).toEqual({ valid: true, errors: [] });
    expect(validateEventPayload('nav', validNav)).toEqual({ valid: true, errors: [] });
  });

  it('未登记的新 toStatus 也允许发送（原样保留）', () => {
    expect(validateEventPayload('order-status', { ...validOrderStatus, toStatus: 'WAITING_SHARE_CONFIRM' }).valid).toBe(true);
  });

  it('非对象请求体直接拒绝', () => {
    for (const payload of [null, undefined, 'x', 42, []]) {
      const result = validateEventPayload('nav', payload);
      expect(result.valid).toBe(false);
      expect(result.errors[0]).toBe('请求体必须是一个 JSON 对象');
    }
  });

  it('标识符字符集与长度：1–64 位 [A-Za-z0-9_.:-]', () => {
    expectInvalid('order-status', { ...validOrderStatus, eventId: 'bad id!' }, 'eventId');
    expectInvalid('order-status', { ...validOrderStatus, eventId: 'e'.repeat(65) }, 'eventId');
    expectInvalid('order-status', { ...validOrderStatus, eventId: '' }, 'eventId');
    expectInvalid('order-status', { ...validOrderStatus, userId: 'u/1' }, 'userId');
    expectInvalid('order-status', { ...validOrderStatus, orderId: '' }, 'orderId');
    expectInvalid('order-status', { ...validOrderStatus, productCode: 'F 1' }, 'productCode');
    expect(validateEventPayload('order-status', { ...validOrderStatus, eventId: 'A'.repeat(64) }).valid).toBe(true);
    expect(validateEventPayload('nav', { ...validNav, productCode: 'F.000_1:2-3' }).valid).toBe(true);
  });

  it('eventTime 必须是带时区的合法 ISO-8601', () => {
    expectInvalid('order-status', { ...validOrderStatus, eventTime: '2026-12-27T14:32:10' }, 'eventTime');
    expectInvalid('order-status', { ...validOrderStatus, eventTime: '2026-12-27 14:32:10+08:00' }, 'eventTime');
    expectInvalid('order-status', { ...validOrderStatus, eventTime: '2026-13-45T99:99:99+08:00' }, 'eventTime');
    expectInvalid('order-status', { ...validOrderStatus, eventTime: '' }, 'eventTime');
    expect(validateEventPayload('order-status', { ...validOrderStatus, eventTime: '2026-12-27T14:32:10+08:00' }).valid).toBe(true);
    expect(validateEventPayload('order-status', { ...validOrderStatus, eventTime: '2026-12-27T06:32:10.123456Z' }).valid).toBe(true);
  });

  it('订单状态事件：枚举与金额校验', () => {
    expectInvalid('order-status', { ...validOrderStatus, orderType: 'HOLD' }, 'orderType');
    expectInvalid('order-status', { ...validOrderStatus, orderAmount: '25000' }, 'orderAmount');
    expectInvalid('order-status', { ...validOrderStatus, orderAmount: '25000.0' }, 'orderAmount');
    expectInvalid('order-status', { ...validOrderStatus, orderAmount: '0.00' }, 'orderAmount');
    expectInvalid('order-status', { ...validOrderStatus, orderAmount: 'abc' }, 'orderAmount');
    expectInvalid('order-status', { ...validOrderStatus, toStatus: '' }, 'toStatus');
    expectInvalid('order-status', { ...validOrderStatus, toStatus: '   ' }, 'toStatus');
  });

  it('份额变动事件：direction 与 shares 校验', () => {
    expectInvalid('share-change', { ...validShareChange, direction: 'HOLD' }, 'direction');
    expectInvalid('share-change', { ...validShareChange, shares: '0' }, 'shares');
    expectInvalid('share-change', { ...validShareChange, shares: '0.00' }, 'shares');
    expectInvalid('share-change', { ...validShareChange, shares: '-5.00' }, 'shares');
    expectInvalid('share-change', { ...validShareChange, shares: '1.234' }, 'shares');
    expect(validateEventPayload('share-change', { ...validShareChange, shares: '100' }).valid).toBe(true);
    expect(validateEventPayload('share-change', { ...validShareChange, shares: '0.01' }).valid).toBe(true);
  });

  it('净值事件：nav 需为 4 位小数的正数', () => {
    expectInvalid('nav', { ...validNav, nav: '1.234' }, 'nav');
    expectInvalid('nav', { ...validNav, nav: '0.0000' }, 'nav');
    expectInvalid('nav', { ...validNav, nav: '1.23456' }, 'nav');
    expectInvalid('nav', { ...validNav, nav: '' }, 'nav');
    expectInvalid('nav', { ...validNav, productCode: '' }, 'productCode');
  });
});

describe('formatEventTime', () => {
  it('按 Asia/Shanghai 输出带 +08:00 的毫秒级 ISO-8601', () => {
    expect(formatEventTime(new Date('2026-12-27T06:32:10.250Z'))).toBe('2026-12-27T14:32:10.250+08:00');
    expect(formatEventTime(new Date('2026-12-27T23:30:00.000Z'))).toBe('2026-12-28T07:30:00.000+08:00');
    expect(formatEventTime(new Date('2026-12-27T16:00:00.000Z'))).toBe('2026-12-28T00:00:00.000+08:00');
  });

  it('结果符合前端 eventTime 校验规则', () => {
    const value = formatEventTime(new Date());
    expect(EVENT_TIME_PATTERN.test(value)).toBe(true);
    expect(value.endsWith('+08:00')).toBe(true);
  });
});

describe('generateEventId', () => {
  it('生成符合标识符规则且不重复的 eventId', () => {
    const ids = new Set<string>();
    for (let index = 0; index < 200; index += 1) {
      const id = generateEventId('evt-st');
      expect(IDENTIFIER_PATTERN.test(id)).toBe(true);
      expect(id.startsWith('evt-st-')).toBe(true);
      expect(id.length).toBeLessThanOrEqual(64);
      ids.add(id);
    }
    expect(ids.size).toBe(200);
    expect(generateEventId()).toMatch(/^evt-/);
  });
});

describe('parseJsonObject', () => {
  it('解析 JSON 对象', () => {
    const parsed = parseJsonObject('{"eventId":"evt-1","nav":"1.2345"}');
    expect(parsed).toEqual({ ok: true, value: { eventId: 'evt-1', nav: '1.2345' } });
  });

  it('拒绝非法 JSON 与非对象值', () => {
    const broken = parseJsonObject('{ broken');
    expect(broken.ok).toBe(false);
    if (!broken.ok) expect(broken.error).toContain('JSON 解析失败');

    for (const text of ['[]', 'null', '"str"', '42']) {
      const result = parseJsonObject(text);
      expect(result).toEqual({ ok: false, error: '请求体必须是一个 JSON 对象' });
    }
  });
});

describe('buildScenario', () => {
  const now = new Date('2026-12-27T07:00:00.000Z'); // 上海时间 15:00:00
  const params = { userId: 'u_10001', productCode: 'F000001', now };
  const keys: ScenarioKey[] = ['normal-buy', 'out-of-order', 'missing-middle-status', 'stale-nav'];

  it('每个场景都提供标题、说明，且步骤报文全部通过校验、eventId 唯一', () => {
    for (const key of keys) {
      expect(SCENARIO_TITLES[key].length).toBeGreaterThan(0);
      expect(SCENARIO_DESCRIPTIONS[key].length).toBeGreaterThan(0);
      const plan = buildScenario(key, params);
      expect(plan.key).toBe(key);
      expect(plan.steps.length).toBeGreaterThan(0);
      const ids = plan.steps.map((step) => step.payload.eventId);
      expect(new Set(ids).size).toBe(ids.length);
      for (const step of plan.steps) {
        const result = validateEventPayload(step.eventType, step.payload);
        expect(result, `${key}: ${step.label}`).toEqual({ valid: true, errors: [] });
        expect(step.payload.eventTime.endsWith('+08:00')).toBe(true);
      }
    }
  });

  it('正常买入流程：净值 + PURCHASE → PAYING → PAY_SUCCESS → BUY_CONFIRMED + 份额 BUY', () => {
    const plan = buildScenario('normal-buy', params);
    expect(plan.steps.map((step) => step.eventType)).toEqual([
      'nav',
      'order-status',
      'order-status',
      'order-status',
      'order-status',
      'share-change',
    ]);

    const statusSteps = plan.steps.filter((step) => step.eventType === 'order-status');
    expect(statusSteps.map((step) => (step.payload as OrderStatusEvent).toStatus)).toEqual([
      'PURCHASE',
      'PAYING',
      'PAY_SUCCESS',
      'BUY_CONFIRMED',
    ]);
    const orderIds = new Set(statusSteps.map((step) => (step.payload as OrderStatusEvent).orderId));
    expect(orderIds.size).toBe(1);
    const orderId = [...orderIds][0]!;
    expect(IDENTIFIER_PATTERN.test(orderId)).toBe(true);
    expect(orderId.startsWith('ord-buy-')).toBe(true);
    for (const step of statusSteps) {
      const payload = step.payload as OrderStatusEvent;
      expect(payload.userId).toBe('u_10001');
      expect(payload.productCode).toBe('F000001');
      expect(payload.orderType).toBe('BUY');
      expect(payload.orderAmount).toBe('25000.00');
    }

    const navStep = plan.steps[0]!;
    expect(navStep.eventType).toBe('nav');
    expect(navStep.payload as NavEvent).toMatchObject({ productCode: 'F000001', nav: '1.2345' });

    const shareStep = plan.steps[5]!;
    expect(shareStep.eventType).toBe('share-change');
    expect(shareStep.payload as ShareChangeEvent).toMatchObject({
      userId: 'u_10001',
      orderId,
      productCode: 'F000001',
      direction: 'BUY',
      shares: '100.00',
    });

    // eventTime 递增且均早于当前时间
    const times = plan.steps.map((step) => Date.parse(step.payload.eventTime));
    for (let index = 1; index < times.length; index += 1) {
      expect(times[index]!).toBeGreaterThan(times[index - 1]!);
    }
    expect(Math.max(...times)).toBeLessThanOrEqual(now.getTime());
    expect(plan.steps.every((step) => step.delayBeforeMs === undefined)).toBe(true);
  });

  it('乱序：先发 SELL（事件时间更晚），等待后发 BUY（事件时间更早）', () => {
    const plan = buildScenario('out-of-order', params);
    expect(plan.steps.map((step) => step.eventType)).toEqual(['nav', 'share-change', 'share-change']);
    const sellStep = plan.steps[1]!;
    const buyStep = plan.steps[2]!;
    const sell = sellStep.payload as ShareChangeEvent;
    const buy = buyStep.payload as ShareChangeEvent;
    expect(sell.direction).toBe('SELL');
    expect(sell.shares).toBe('40.00');
    expect(buy.direction).toBe('BUY');
    expect(buy.shares).toBe('100.00');
    expect(Date.parse(sell.eventTime)).toBeGreaterThan(Date.parse(buy.eventTime));
    expect(sellStep.delayBeforeMs).toBeUndefined();
    expect(buyStep.delayBeforeMs).toBeGreaterThanOrEqual(500);
    expect(sell.orderId).not.toBe(buy.orderId);
    expect(IDENTIFIER_PATTERN.test(sell.orderId)).toBe(true);
    expect(IDENTIFIER_PATTERN.test(buy.orderId)).toBe(true);
  });

  it('状态缺中间态：先 PURCHASE、再 PAY_SUCCESS，最后补发时间更早的 PAYING', () => {
    const plan = buildScenario('missing-middle-status', params);
    const payloads = plan.steps.map((step) => step.payload as OrderStatusEvent);
    expect(payloads.map((payload) => payload.toStatus)).toEqual(['PURCHASE', 'PAY_SUCCESS', 'PAYING']);
    expect(Date.parse(payloads[2]!.eventTime)).toBeLessThan(Date.parse(payloads[1]!.eventTime));
    expect(Date.parse(payloads[0]!.eventTime)).toBeLessThan(Date.parse(payloads[2]!.eventTime));
    expect(plan.steps[2]!.delayBeforeMs).toBeGreaterThanOrEqual(500);
    expect(new Set(payloads.map((payload) => payload.orderId)).size).toBe(1);
    expect(new Set(payloads.map((payload) => payload.orderAmount))).toEqual(new Set(['25000.00']));
  });

  it('旧净值晚到：先发较新 2.0000，再发事件时间更早的 1.0000', () => {
    const plan = buildScenario('stale-nav', params);
    const payloads = plan.steps.map((step) => step.payload as NavEvent);
    expect(payloads.map((payload) => payload.nav)).toEqual(['2.0000', '1.0000']);
    expect(Date.parse(payloads[0]!.eventTime)).toBeGreaterThan(Date.parse(payloads[1]!.eventTime));
    expect(payloads[0]!.eventId).not.toBe(payloads[1]!.eventId);
  });

  it('每次构造都生成新的 eventId 与 orderId', () => {
    const first = buildScenario('normal-buy', params);
    const second = buildScenario('normal-buy', params);
    const firstIds = new Set(first.steps.map((step) => step.payload.eventId));
    for (const step of second.steps) {
      expect(firstIds.has(step.payload.eventId)).toBe(false);
    }
    const firstOrderId = (first.steps[1]!.payload as OrderStatusEvent).orderId;
    const secondOrderId = (second.steps[1]!.payload as OrderStatusEvent).orderId;
    expect(firstOrderId).not.toBe(secondOrderId);
  });

  it('非法 userId / productCode 会被校验拦截（页面据此在发送前报错）', () => {
    const plan = buildScenario('normal-buy', { userId: 'bad user', productCode: 'F000001', now });
    expect(validateEventPayload('nav', plan.steps[0]!.payload).valid).toBe(true);
    expect(validateEventPayload('order-status', plan.steps[1]!.payload).valid).toBe(false);
  });
});

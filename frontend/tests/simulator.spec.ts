import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { sendNavEvent, sendOrderStatusEvent, sendShareChangeEvent } from '@/api/events';
import SimulatorPage from '@/pages/SimulatorPage.vue';
import type { ApiEnvelope, EventReceipt } from '@/types';

vi.mock('@/api/events', () => ({
  EVENT_PATHS: {
    'order-status': '/api/v1/events/order-status',
    'share-change': '/api/v1/events/share-change',
    'nav': '/api/v1/events/nav',
  },
  sendOrderStatusEvent: vi.fn(),
  sendShareChangeEvent: vi.fn(),
  sendNavEvent: vi.fn(),
}));

const mockedSendOrderStatus = vi.mocked(sendOrderStatusEvent);
const mockedSendShareChange = vi.mocked(sendShareChangeEvent);
const mockedSendNavEvent = vi.mocked(sendNavEvent);

function okReceipt(eventId: string, duplicate = false): ApiEnvelope<EventReceipt> {
  return {
    code: 'OK',
    message: 'accepted',
    data: { eventId, duplicate, receivedAt: '2026-12-27T23:05:00.123+08:00' },
  };
}

function inputValue(wrapper: VueWrapper, selector: string): string {
  const element = wrapper.get(selector).element as HTMLInputElement | HTMLTextAreaElement;
  return element.value;
}

function mockAllAccepted(): void {
  mockedSendOrderStatus.mockImplementation(async (payload) => okReceipt(payload.eventId));
  mockedSendShareChange.mockImplementation(async (payload) => okReceipt(payload.eventId));
  mockedSendNavEvent.mockImplementation(async (payload) => okReceipt(payload.eventId));
}

describe('SimulatorPage', () => {
  beforeEach(() => {
    mockAllAccepted();
  });

  it('初始渲染：默认订单状态表单，自动生成 eventId / eventTime，看板链接随 userid 更新', async () => {
    const wrapper = mount(SimulatorPage);
    expect(wrapper.text()).toContain('上游事件模拟器');
    expect(wrapper.get('[data-testid="scenario-hint"]').text()).toContain('BUY_CONFIRMED');
    expect(wrapper.get('[data-testid="log-count"]').text()).toBe('0 条');

    const eventId = inputValue(wrapper, '[data-testid="event-id-input"]');
    const eventTime = inputValue(wrapper, '[data-testid="event-time-input"]');
    expect(eventId).toMatch(/^evt-st-[A-Za-z0-9-]+$/);
    expect(eventId.length).toBeLessThanOrEqual(64);
    expect(eventTime).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}\+08:00$/);
    expect(inputValue(wrapper, '[data-testid="user-id-input"]')).toBe('u_10001');
    expect(inputValue(wrapper, '[data-testid="product-code-input"]')).toBe('F000001');
    expect(inputValue(wrapper, '[data-testid="order-amount-input"]')).toBe('25000.00');
    expect(inputValue(wrapper, '[data-testid="to-status-input"]')).toBe('PAY_SUCCESS');

    expect(wrapper.get('[data-testid="dashboard-path"]').text()).toBe('/dashboard/u_10001');
    expect(wrapper.get('[data-testid="open-dashboard-link"]').attributes('href')).toBe('/dashboard/u_10001');

    await wrapper.get('[data-testid="user-id-input"]').setValue('u_20002');
    expect(wrapper.get('[data-testid="open-dashboard-link"]').attributes('href')).toBe('/dashboard/u_20002');
    expect(wrapper.get('[data-testid="dashboard-path"]').text()).toBe('/dashboard/u_20002');
  });

  it('表单发送订单状态事件：提交完整契约字段并在记录中展示成功回执', async () => {
    const wrapper = mount(SimulatorPage);
    const eventId = inputValue(wrapper, '[data-testid="event-id-input"]');
    const eventTime = inputValue(wrapper, '[data-testid="event-time-input"]');

    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();

    expect(mockedSendOrderStatus).toHaveBeenCalledTimes(1);
    expect(mockedSendOrderStatus.mock.calls[0]![0]).toEqual({
      eventId,
      eventTime,
      userId: 'u_10001',
      orderId: 'ord-buy-0001',
      orderType: 'BUY',
      productCode: 'F000001',
      orderAmount: '25000.00',
      toStatus: 'PAY_SUCCESS',
    });
    expect(mockedSendShareChange).not.toHaveBeenCalled();
    expect(mockedSendNavEvent).not.toHaveBeenCalled();

    const item = wrapper.get('[data-testid="log-item"]');
    expect(item.text()).toContain('手动发送 · 订单状态');
    expect(item.get('.log-url').text()).toBe('/api/v1/events/order-status');
    expect(item.get('[data-testid="log-badge"]').text()).toBe('成功');
    expect(item.get('[data-testid="log-payload"]').text()).toContain('"toStatus": "PAY_SUCCESS"');
    expect(item.get('[data-testid="log-response"]').text()).toContain('"message": "accepted"');
    expect(item.get('[data-testid="log-response"]').text()).toContain('"duplicate": false');
    expect(wrapper.get('[data-testid="log-count"]').text()).toBe('1 条');
    expect(wrapper.find('[data-testid="form-error"]').exists()).toBe(false);
  });

  it('前端校验失败时提示错误且不调用接口', async () => {
    const wrapper = mount(SimulatorPage);
    await wrapper.get('[data-testid="event-id-input"]').setValue('bad id!');
    await wrapper.get('[data-testid="order-amount-input"]').setValue('25000');
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();

    const error = wrapper.get('[data-testid="form-error"]');
    expect(error.text()).toContain('eventId');
    expect(error.text()).toContain('orderAmount');
    expect(mockedSendOrderStatus).not.toHaveBeenCalled();
    expect(wrapper.get('[data-testid="log-count"]').text()).toBe('0 条');
  });

  it('重发上一事件：复用完全相同的 eventId 与报文，展示 duplicate=true', async () => {
    const wrapper = mount(SimulatorPage);
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();

    mockedSendOrderStatus.mockImplementationOnce(async (payload) => okReceipt(payload.eventId, true));
    await wrapper.get('[data-testid="resend-button"]').trigger('click');
    await flushPromises();

    expect(mockedSendOrderStatus).toHaveBeenCalledTimes(2);
    expect(mockedSendOrderStatus.mock.calls[1]![0]).toEqual(mockedSendOrderStatus.mock.calls[0]![0]);
    const newest = wrapper.findAll('[data-testid="log-item"]')[0]!;
    expect(newest.text()).toContain('重发上一事件');
    expect(newest.get('[data-testid="log-badge"]').text()).toBe('成功 · duplicate=true');
    const older = wrapper.findAll('[data-testid="log-item"]')[1]!;
    expect(older.get('[data-testid="log-badge"]').text()).toBe('成功');
    expect(wrapper.findAll('[data-testid="log-item"]')).toHaveLength(2);
  });

  it('没有可重发事件时给出提示且不发请求', async () => {
    const wrapper = mount(SimulatorPage);
    await wrapper.get('[data-testid="resend-button"]').trigger('click');
    await flushPromises();
    expect(wrapper.get('[data-testid="form-error"]').text()).toContain('暂无可重发的事件');
    expect(mockedSendOrderStatus).not.toHaveBeenCalled();
  });

  it('409 EVENT_ID_CONFLICT：记录失败状态与错误响应体', async () => {
    mockedSendOrderStatus.mockRejectedValueOnce({
      isAxiosError: true,
      message: 'Request failed with status code 409',
      response: {
        status: 409,
        data: { code: 'EVENT_ID_CONFLICT', message: 'eventId 已存在且报文不一致', data: null },
      },
    });
    const wrapper = mount(SimulatorPage);
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();

    const item = wrapper.get('[data-testid="log-item"]');
    const badge = item.get('[data-testid="log-badge"]').text();
    expect(badge).toContain('失败');
    expect(badge).toContain('HTTP 409');
    expect(badge).toContain('EVENT_ID_CONFLICT');
    expect(item.get('[data-testid="log-response"]').text()).toContain('"code": "EVENT_ID_CONFLICT"');
    expect(item.text()).toContain('错误响应');
  });

  it('切换到份额变动与基金净值：只发送各自契约字段', async () => {
    const wrapper = mount(SimulatorPage);

    await wrapper.get('[data-testid="event-tab-share-change"]').trigger('click');
    expect(wrapper.find('[data-testid="shares-input"]').exists()).toBe(true);
    const shareEventId = inputValue(wrapper, '[data-testid="event-id-input"]');
    expect(shareEventId.startsWith('evt-sh-')).toBe(true);
    await wrapper.get('[data-testid="order-id-input"]').setValue('ord-sell-7788');
    await wrapper.get('[data-testid="direction-select"]').setValue('SELL');
    await wrapper.get('[data-testid="shares-input"]').setValue('40.00');
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();

    expect(mockedSendShareChange).toHaveBeenCalledTimes(1);
    const sharePayload = mockedSendShareChange.mock.calls[0]![0];
    expect(sharePayload).toMatchObject({
      eventId: shareEventId,
      userId: 'u_10001',
      orderId: 'ord-sell-7788',
      productCode: 'F000001',
      direction: 'SELL',
      shares: '40.00',
    });
    expect(sharePayload).not.toHaveProperty('orderType');
    expect(sharePayload).not.toHaveProperty('orderAmount');
    expect(sharePayload).not.toHaveProperty('toStatus');
    expect(mockedSendOrderStatus).not.toHaveBeenCalled();

    await wrapper.get('[data-testid="event-tab-nav"]').trigger('click');
    expect(wrapper.find('[data-testid="nav-input"]').exists()).toBe(true);
    const navEventId = inputValue(wrapper, '[data-testid="event-id-input"]');
    expect(navEventId.startsWith('evt-nav-')).toBe(true);
    await wrapper.get('[data-testid="nav-input"]').setValue('2.3456');
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();

    expect(mockedSendNavEvent).toHaveBeenCalledTimes(1);
    const navPayload = mockedSendNavEvent.mock.calls[0]![0];
    expect(navPayload).toMatchObject({ eventId: navEventId, productCode: 'F000001', nav: '2.3456' });
    expect(navPayload).not.toHaveProperty('userId');
    expect(navPayload).not.toHaveProperty('orderId');
  });

  it('JSON 模式：从表单序列化请求体，按原始 JSON 发送（支持未登记状态码）', async () => {
    const wrapper = mount(SimulatorPage);
    const formEventId = inputValue(wrapper, '[data-testid="event-id-input"]');
    await wrapper.get('[data-testid="mode-json"]').trigger('click');
    const textarea = wrapper.get('[data-testid="json-textarea"]');
    const initial = JSON.parse((textarea.element as HTMLTextAreaElement).value) as Record<string, unknown>;
    expect(initial).toMatchObject({
      eventId: formEventId,
      userId: 'u_10001',
      orderId: 'ord-buy-0001',
      orderType: 'BUY',
      productCode: 'F000001',
      orderAmount: '25000.00',
      toStatus: 'PAY_SUCCESS',
    });

    initial.toStatus = 'WAITING_SHARE_CONFIRM';
    await textarea.setValue(JSON.stringify(initial, null, 2));
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();

    expect(mockedSendOrderStatus).toHaveBeenCalledTimes(1);
    expect(mockedSendOrderStatus.mock.calls[0]![0]).toMatchObject({
      eventId: formEventId,
      toStatus: 'WAITING_SHARE_CONFIRM',
      orderAmount: '25000.00',
    });
    expect(wrapper.get('[data-testid="log-badge"]').text()).toBe('成功');
  });

  it('JSON 模式：非法 JSON 或缺失必填字段时阻断发送并提示', async () => {
    const wrapper = mount(SimulatorPage);
    await wrapper.get('[data-testid="mode-json"]').trigger('click');
    const textarea = wrapper.get('[data-testid="json-textarea"]');

    await textarea.setValue('{ broken');
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();
    expect(wrapper.get('[data-testid="form-error"]').text()).toContain('JSON 解析失败');
    expect(mockedSendOrderStatus).not.toHaveBeenCalled();

    await textarea.setValue(JSON.stringify({ eventId: 'evt-1' }));
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();
    const error = wrapper.get('[data-testid="form-error"]').text();
    expect(error).toContain('eventTime');
    expect(error).toContain('userId');
    expect(mockedSendOrderStatus).not.toHaveBeenCalled();
  });

  it('JSON 非法时切回表单：不被困在 JSON 模式，保留上次表单内容并提示', async () => {
    const wrapper = mount(SimulatorPage);
    expect(inputValue(wrapper, '[data-testid="to-status-input"]')).toBe('PAY_SUCCESS');
    await wrapper.get('[data-testid="mode-json"]').trigger('click');
    await wrapper.get('[data-testid="json-textarea"]').setValue('{ not-json');
    await wrapper.get('[data-testid="mode-form"]').trigger('click');

    expect(wrapper.find('[data-testid="to-status-input"]').exists()).toBe(true);
    expect(inputValue(wrapper, '[data-testid="to-status-input"]')).toBe('PAY_SUCCESS');
    expect(wrapper.get('[data-testid="form-error"]').text()).toContain('已保留上次表单内容');
  });

  it('场景-正常买入流程：依次发送净值、4 个状态事件与份额事件，全部进入请求记录', async () => {
    const wrapper = mount(SimulatorPage);
    await wrapper.get('[data-testid="scenario-normal-buy"]').trigger('click');
    await flushPromises();

    expect(mockedSendNavEvent).toHaveBeenCalledTimes(1);
    expect(mockedSendOrderStatus).toHaveBeenCalledTimes(4);
    expect(mockedSendShareChange).toHaveBeenCalledTimes(1);

    const navPayload = mockedSendNavEvent.mock.calls[0]![0];
    expect(navPayload).toMatchObject({ productCode: 'F000001', nav: '1.2345' });
    expect(navPayload.eventId.startsWith('evt-nav-')).toBe(true);

    const statusPayloads = mockedSendOrderStatus.mock.calls.map(([payload]) => payload);
    expect(statusPayloads.map((payload) => payload.toStatus)).toEqual([
      'PURCHASE',
      'PAYING',
      'PAY_SUCCESS',
      'BUY_CONFIRMED',
    ]);
    for (const payload of statusPayloads) {
      expect(payload).toMatchObject({
        userId: 'u_10001',
        orderType: 'BUY',
        productCode: 'F000001',
        orderAmount: '25000.00',
      });
      expect(payload.eventTime.endsWith('+08:00')).toBe(true);
    }

    const sharePayload = mockedSendShareChange.mock.calls[0]![0];
    expect(sharePayload).toMatchObject({
      userId: 'u_10001',
      productCode: 'F000001',
      direction: 'BUY',
      shares: '100.00',
    });
    expect(sharePayload.orderId).toBe(statusPayloads[0]!.orderId);

    const ids = [navPayload.eventId, ...statusPayloads.map((payload) => payload.eventId), sharePayload.eventId];
    expect(new Set(ids).size).toBe(6);
    expect(wrapper.findAll('[data-testid="log-item"]')).toHaveLength(6);
    expect(wrapper.get('[data-testid="log-count"]').text()).toBe('6 条');
    expect(wrapper.find('[data-testid="form-error"]').exists()).toBe(false);
  });

  it('场景参数非法时不发送任何请求并提示字段', async () => {
    const wrapper = mount(SimulatorPage);
    await wrapper.get('[data-testid="user-id-input"]').setValue('bad user');
    await wrapper.get('[data-testid="scenario-normal-buy"]').trigger('click');
    await flushPromises();

    expect(wrapper.get('[data-testid="form-error"]').text()).toContain('userId');
    expect(mockedSendNavEvent).not.toHaveBeenCalled();
    expect(mockedSendOrderStatus).not.toHaveBeenCalled();
    expect(mockedSendShareChange).not.toHaveBeenCalled();
  });

  it('清空记录：日志清零，重发仍可用（保留上一事件）', async () => {
    const wrapper = mount(SimulatorPage);
    await wrapper.get('[data-testid="send-event-button"]').trigger('click');
    await flushPromises();
    expect(wrapper.findAll('[data-testid="log-item"]')).toHaveLength(1);

    await wrapper.get('[data-testid="clear-logs-button"]').trigger('click');
    expect(wrapper.findAll('[data-testid="log-item"]')).toHaveLength(0);
    expect(wrapper.find('[data-testid="logs-empty"]').exists()).toBe(true);

    await wrapper.get('[data-testid="resend-button"]').trigger('click');
    await flushPromises();
    expect(mockedSendOrderStatus).toHaveBeenCalledTimes(2);
    expect(mockedSendOrderStatus.mock.calls[1]![0]).toEqual(mockedSendOrderStatus.mock.calls[0]![0]);
  });
});

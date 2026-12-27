import { flushPromises, mount } from '@vue/test-utils';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fetchDashboard } from '@/api/dashboard';
import { ApiError } from '@/api/http';
import DashboardPage from '@/pages/DashboardPage.vue';
import type { DashboardData } from '@/types';
import {
  emptyDashboard,
  longOrderId,
  longProductCode,
  longStatusName,
  longTextDashboard,
  longUserId,
  noNavDashboard,
  normalDashboard,
} from './fixtures';
import { createDeferred } from './helpers';

vi.mock('@/api/dashboard', () => ({
  fetchDashboard: vi.fn(),
}));

const mockedFetchDashboard = vi.mocked(fetchDashboard);

function mountDashboard(userId = 'u_10001') {
  return mount(DashboardPage, { props: { userId } });
}

describe('DashboardPage', () => {
  beforeEach(() => {
    mockedFetchDashboard.mockReset();
  });

  it('加载中显示骨架屏、aria-busy 与加载中文本，完成后渲染看板', async () => {
    const deferred = createDeferred<DashboardData>();
    mockedFetchDashboard.mockReturnValueOnce(deferred.promise);
    const wrapper = mountDashboard();

    expect(mockedFetchDashboard).toHaveBeenCalledWith('u_10001');
    expect(wrapper.get('.app').attributes('aria-busy')).toBe('true');
    expect(wrapper.findAll('.skeleton').length).toBeGreaterThan(0);
    expect(wrapper.find('.sk-hero').exists()).toBe(true);
    expect(wrapper.text()).toContain('加载中');
    expect(wrapper.find('[data-testid="user-chip"]').exists()).toBe(false);
    expect(wrapper.find('.sk-chip').exists()).toBe(true);
    expect(wrapper.find('[data-testid="refresh-button"]').exists()).toBe(false);
    expect(wrapper.find('[data-testid="theme-toggle"]').exists()).toBe(true);
    expect(wrapper.find('[role="alert"]').exists()).toBe(false);

    deferred.resolve(normalDashboard);
    await flushPromises();

    expect(wrapper.get('.app').attributes('aria-busy')).toBeUndefined();
    expect(wrapper.find('.skeleton').exists()).toBe(false);
    expect(wrapper.get('[data-testid="total-holding-amount"]').text()).toBe('¥110,490.50');
  });

  it('正常数据：汇总卡、最近订单与持仓明细完整渲染', async () => {
    mockedFetchDashboard.mockResolvedValue(normalDashboard);
    const wrapper = mountDashboard();
    await flushPromises();

    expect(wrapper.text()).toContain('基金看板');
    const chip = wrapper.get('[data-testid="user-chip"]');
    expect(chip.text()).toBe('u_10001');
    expect(chip.attributes('title')).toBe('u_10001');

    // 汇总卡：¥ 前缀 + 千分位，更新时间按 Asia/Shanghai 格式化
    expect(wrapper.text()).toContain('合计持仓金额');
    expect(wrapper.text()).toContain('CNY');
    expect(wrapper.get('[data-testid="total-holding-amount"]').text()).toBe('¥110,490.50');
    expect(wrapper.get('[data-testid="data-updated-at"]').text()).toBe('2026-12-27 15:00:02');

    // 最近订单：5 笔，含类型标签、订单号、产品编码、金额、状态 pill、更新时间
    const rows = wrapper.findAll('[data-testid="order-row"]');
    expect(rows).toHaveLength(5);
    const first = rows[0]!;
    expect(first.get('[data-testid="order-type"]').text()).toBe('买入');
    expect(first.get('[data-testid="order-type"]').classes()).toContain('tag--buy');
    expect(first.get('[data-testid="order-id"]').text()).toBe('ord-buy-20261227-0001');
    expect(first.get('[data-testid="order-id"]').attributes('title')).toBe('ord-buy-20261227-0001');
    expect(first.get('[data-testid="order-product"]').text()).toBe('F000003');
    expect(first.get('[data-testid="order-product"]').attributes('title')).toBe('产品编码 F000003');
    expect(first.get('[data-testid="order-amount"]').text()).toBe('¥86,417.50');
    expect(first.get('[data-testid="order-amount"]').attributes('title')).toBe('订单金额 ¥86,417.50');
    expect(first.get('[data-testid="order-status"]').text()).toBe('买入确认');
    expect(first.get('[data-testid="order-status"]').attributes('title')).toBe('买入确认');
    expect(first.get('[data-testid="order-status"]').classes()).toContain('status--success');
    expect(first.get('[data-testid="order-time"]').text()).toBe('2026-12-27 14:32:10');

    const second = rows[1]!;
    expect(second.get('[data-testid="order-type"]').text()).toBe('卖出');
    expect(second.get('[data-testid="order-type"]').classes()).toContain('tag--sell');
    expect(second.get('[data-testid="order-status"]').classes()).toContain('status--info');
    expect(second.get('[data-testid="order-time"]').text()).toBe('2026-12-27 13:58:44');
    expect(rows[2]!.get('[data-testid="order-status"]').classes()).toContain('status--muted');
    expect(rows[3]!.get('[data-testid="order-status"]').classes()).toContain('status--danger');
    expect(rows[4]!.get('[data-testid="order-status"]').classes()).toContain('status--success');

    // 持仓明细：3 只产品
    expect(wrapper.get('[data-testid="holdings-count"]').text()).toBe('3 只产品');
    const cards = wrapper.findAll('[data-testid="holding-card"]');
    expect(cards).toHaveLength(3);
    const holding = cards[0]!;
    expect(holding.classes()).not.toContain('holding--missing');
    expect(holding.get('[data-testid="holding-product-code"]').text()).toBe('F000003');
    expect(holding.get('[data-testid="holding-product-code"]').attributes('title')).toBe('F000003');
    expect(holding.get('[data-testid="holding-amount"]').text()).toBe('¥86,417.50');
    expect(holding.get('[data-testid="holding-shares"]').text()).toBe('25000.00');
    expect(holding.get('[data-testid="holding-nav"]').text()).toBe('3.4567');
    expect(holding.get('[data-testid="holding-nav-time"]').text()).toBe('2026-12-27 15:00:00');

    expect(wrapper.find('[data-testid="nonav-footnote"]').exists()).toBe(false);
    expect(wrapper.find('.nonav-flag').exists()).toBe(false);
    expect(wrapper.find('[data-testid="error-state"]').exists()).toBe(false);
    expect(wrapper.find('[data-testid="forbidden-state"]').exists()).toBe(false);
    expect(wrapper.find('.sk-hero').exists()).toBe(false);
  });

  it('点击刷新按钮重新请求并更新数据', async () => {
    mockedFetchDashboard.mockResolvedValueOnce(normalDashboard).mockResolvedValueOnce(emptyDashboard);
    const wrapper = mountDashboard();
    await flushPromises();
    expect(wrapper.text()).toContain('最近 5 笔 · 按更新时间倒序');
    expect(wrapper.text()).toContain('ord-buy-20261227-0001');

    await wrapper.get('[data-testid="refresh-button"]').trigger('click');
    await flushPromises();

    expect(mockedFetchDashboard).toHaveBeenCalledTimes(2);
    expect(mockedFetchDashboard).toHaveBeenLastCalledWith('u_10001');
    expect(wrapper.text()).toContain('暂无订单');
    expect(wrapper.get('[data-testid="user-chip"]').text()).toBe('u_99999');
  });

  it('空数据：¥0.00、数据更新于 —、暂无订单与暂无持仓，刷新与主题按钮仍可用', async () => {
    mockedFetchDashboard.mockResolvedValue(emptyDashboard);
    const wrapper = mountDashboard('u_99999');
    await flushPromises();

    expect(mockedFetchDashboard).toHaveBeenCalledWith('u_99999');
    expect(wrapper.get('[data-testid="total-holding-amount"]').text()).toBe('¥0.00');
    expect(wrapper.get('[data-testid="data-updated-at"]').text()).toBe('—');
    expect(wrapper.text()).toContain('暂无订单');
    expect(wrapper.text()).toContain('暂无持仓');
    expect(wrapper.text()).toContain('最近 5 笔买入与卖出订单会显示在这里。');
    expect(wrapper.text()).toContain('有持仓后，各产品的份额、净值与持仓金额会显示在这里。');
    expect(wrapper.get('[data-testid="holdings-count"]').text()).toBe('0 只产品');
    expect(wrapper.find('[data-testid="order-list"]').exists()).toBe(false);
    expect(wrapper.find('[data-testid="holdings-list"]').exists()).toBe(false);
    expect(wrapper.find('[data-testid="refresh-button"]').exists()).toBe(true);
    expect(wrapper.find('[data-testid="theme-toggle"]').exists()).toBe(true);
    expect(wrapper.get('[data-testid="user-chip"]').text()).toBe('u_99999');
  });

  it('请求失败（5xx）显示失败提示，点击重新加载后恢复', async () => {
    mockedFetchDashboard
      .mockRejectedValueOnce(
        new ApiError('服务暂不可用', {
          status: 503,
          code: 'SERVICE_UNAVAILABLE',
          body: { code: 'SERVICE_UNAVAILABLE', message: '服务暂不可用', data: null },
        }),
      )
      .mockResolvedValueOnce(normalDashboard);
    const wrapper = mountDashboard();
    await flushPromises();

    const alert = wrapper.get('[role="alert"]');
    expect(alert.text()).toContain('数据加载失败');
    expect(alert.text()).toContain('看板数据暂时无法获取');
    expect(wrapper.find('[data-testid="error-state"]').exists()).toBe(true);
    expect(wrapper.find('[data-testid="refresh-button"]').exists()).toBe(false);
    expect(wrapper.get('[data-testid="user-chip"]').text()).toBe('u_10001');
    expect(wrapper.find('[data-testid="theme-toggle"]').exists()).toBe(true);
    expect(wrapper.find('[data-testid="retry-button"]').text()).toBe('重新加载');

    await wrapper.get('[data-testid="retry-button"]').trigger('click');
    await flushPromises();

    expect(mockedFetchDashboard).toHaveBeenCalledTimes(2);
    expect(wrapper.find('[data-testid="error-state"]').exists()).toBe(false);
    expect(wrapper.get('[data-testid="total-holding-amount"]').text()).toBe('¥110,490.50');
    expect(wrapper.text()).toContain('ord-buy-20261227-0001');
  });

  it('网络错误（无 HTTP 响应）同样进入请求失败态，可重试', async () => {
    mockedFetchDashboard.mockRejectedValueOnce(
      Object.assign(new Error('Network Error'), { isAxiosError: true, code: 'ERR_NETWORK' }),
    );
    const wrapper = mountDashboard();
    await flushPromises();
    expect(wrapper.find('[data-testid="error-state"]').exists()).toBe(true);
    expect(wrapper.get('[data-testid="retry-button"]').text()).toBe('重新加载');
  });

  it('HTTP 403 显示无权限（预留）页', async () => {
    mockedFetchDashboard.mockRejectedValue(
      new ApiError('无权限', { status: 403, code: 'FORBIDDEN', body: { code: 'FORBIDDEN', message: '无权限', data: null } }),
    );
    const wrapper = mountDashboard('u_10002');
    await flushPromises();

    expect(wrapper.find('[data-testid="forbidden-state"]').exists()).toBe(true);
    expect(wrapper.text()).toContain('403 · FORBIDDEN');
    expect(wrapper.text()).toContain('暂无访问权限');
    expect(wrapper.text()).toContain('当前 userid 不在可访问范围内');
    const back = wrapper.get('[data-testid="back-button"]');
    expect(back.text()).toBe('返回我的看板');
    expect(back.attributes('href')).toBe('/dashboard/u_10001');
    expect(wrapper.get('[data-testid="user-chip"]').text()).toBe('u_10002');
    expect(wrapper.find('[data-testid="error-state"]').exists()).toBe(false);
    expect(wrapper.find('[data-testid="refresh-button"]').exists()).toBe(false);
    expect(wrapper.find('.sk-hero').exists()).toBe(false);
  });

  it('部分无净值：缺净值产品显示 — 与「暂无净值」、保留份额，合计用后端值并展示脚注，顺序按后端返回', async () => {
    mockedFetchDashboard.mockResolvedValue(noNavDashboard);
    const wrapper = mountDashboard();
    await flushPromises();

    expect(wrapper.get('[data-testid="total-holding-amount"]').text()).toBe('¥24,073.00');
    const cards = wrapper.findAll('[data-testid="holding-card"]');
    expect(cards).toHaveLength(3);
    // 前端不重新排序：保持后端返回顺序
    expect(cards.map((card) => card.get('[data-testid="holding-product-code"]').text())).toEqual([
      'F000002',
      'F000004',
      'F000001',
    ]);

    const first = cards[0]!;
    expect(first.classes()).not.toContain('holding--missing');
    expect(first.get('[data-testid="holding-amount"]').text()).toBe('¥11,728.00');

    const missing = cards[1]!;
    expect(missing.classes()).toContain('holding--missing');
    expect(missing.get('[data-testid="holding-amount"]').text()).toBe('—');
    expect(missing.get('[data-testid="nonav-flag"]').text()).toBe('暂无净值');
    expect(missing.get('[data-testid="holding-shares"]').text()).toBe('1000.00');
    expect(missing.get('[data-testid="holding-nav"]').text()).toBe('—');
    expect(missing.get('[data-testid="holding-nav-time"]').text()).toBe('—');

    const third = cards[2]!;
    expect(third.classes()).not.toContain('holding--missing');
    expect(third.get('[data-testid="holding-amount"]').text()).toBe('¥12,345.00');

    const footnote = wrapper.get('[data-testid="nonav-footnote"]');
    expect(footnote.text()).toContain('合计仅统计有最新净值的产品');
    expect(footnote.text()).toContain('不参与合计');
  });

  it('超长文本：完整内容保留在 title 中，金额仍按千分位展示', async () => {
    mockedFetchDashboard.mockResolvedValue(longTextDashboard);
    const wrapper = mountDashboard();
    await flushPromises();

    const chip = wrapper.get('[data-testid="user-chip"]');
    expect(chip.text()).toBe(longUserId);
    expect(chip.attributes('title')).toBe(longUserId);
    expect(wrapper.get('[data-testid="total-holding-amount"]').text()).toBe('¥987,662,344.90');

    const row = wrapper.get('[data-testid="order-row"]');
    expect(row.get('[data-testid="order-id"]').text()).toBe(longOrderId);
    expect(row.get('[data-testid="order-id"]').attributes('title')).toBe(longOrderId);
    expect(row.get('[data-testid="order-product"]').text()).toBe(longProductCode);
    expect(row.get('[data-testid="order-product"]').attributes('title')).toBe(`产品编码 ${longProductCode}`);
    expect(row.get('[data-testid="order-amount"]').text()).toBe('¥987,649,999.90');
    expect(row.get('[data-testid="order-status"]').text()).toBe(longStatusName);
    expect(row.get('[data-testid="order-status"]').attributes('title')).toBe(longStatusName);
    // WAITING_SHARE_CONFIRM 是未登记状态：按 info 展示，名称原样保留
    expect(row.get('[data-testid="order-status"]').classes()).toContain('status--info');

    const card = wrapper.get('[data-testid="holding-card"]');
    expect(card.get('[data-testid="holding-product-code"]').text()).toBe(longProductCode);
    expect(card.get('[data-testid="holding-product-code"]').attributes('title')).toBe(longProductCode);
    expect(card.get('[data-testid="holding-amount"]').text()).toBe('¥987,649,999.90');
  });

  it('路由 userId 变化时重新请求', async () => {
    mockedFetchDashboard.mockResolvedValueOnce(normalDashboard).mockResolvedValueOnce(emptyDashboard);
    const wrapper = mountDashboard('u_10001');
    await flushPromises();

    await wrapper.setProps({ userId: 'u_99999' });
    await flushPromises();

    expect(mockedFetchDashboard).toHaveBeenCalledTimes(2);
    expect(mockedFetchDashboard).toHaveBeenLastCalledWith('u_99999');
    expect(wrapper.text()).toContain('暂无订单');
    expect(wrapper.get('[data-testid="user-chip"]').text()).toBe('u_99999');
  });

  it('快速切换 userId 时丢弃过期响应，避免旧数据覆盖新数据', async () => {
    const first = createDeferred<DashboardData>();
    const second = createDeferred<DashboardData>();
    mockedFetchDashboard.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise);
    const wrapper = mountDashboard('u_10001');

    await wrapper.setProps({ userId: 'u_99999' });
    expect(mockedFetchDashboard).toHaveBeenNthCalledWith(2, 'u_99999');

    second.resolve(emptyDashboard);
    await flushPromises();
    expect(wrapper.text()).toContain('暂无订单');
    expect(wrapper.get('[data-testid="user-chip"]').text()).toBe('u_99999');

    // 旧请求晚到，不应覆盖已展示的新用户数据
    first.resolve(normalDashboard);
    await flushPromises();
    expect(wrapper.text()).toContain('暂无订单');
    expect(wrapper.text()).not.toContain('ord-buy-20261227-0001');
    expect(wrapper.get('[data-testid="user-chip"]').text()).toBe('u_99999');
  });
});

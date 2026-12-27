import { mount } from '@vue/test-utils';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import BrandBar from '@/components/BrandBar.vue';
import { THEME_STORAGE_KEY, resetThemeForTests } from '@/composables/useTheme';
import { longUserId } from './fixtures';
import { mockMatchMedia } from './helpers';

describe('BrandBar', () => {
  beforeEach(() => {
    resetThemeForTests();
    mockMatchMedia(false);
  });

  afterEach(() => {
    resetThemeForTests();
  });

  it('展示品牌、超长 userid chip（省略 + title 全文）和日夜切换按钮', async () => {
    const wrapper = mount(BrandBar, { props: { userId: longUserId, showRefresh: true } });
    expect(wrapper.text()).toContain('基金看板');
    expect(wrapper.text()).toContain('持仓与订单状态');

    const chip = wrapper.get('[data-testid="user-chip"]');
    expect(chip.text()).toBe(longUserId);
    expect(chip.attributes('title')).toBe(longUserId);

    const toggle = wrapper.get('[data-testid="theme-toggle"]');
    expect(toggle.attributes('aria-label')).toBe('切换到夜晚模式');
    expect(toggle.attributes('title')).toBe('切换到夜晚模式');

    await toggle.trigger('click');
    expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark');
    expect(wrapper.get('[data-testid="theme-toggle"]').attributes('aria-label')).toBe('切换到日间模式');
    expect(wrapper.get('[data-testid="theme-toggle"]').attributes('title')).toBe('切换到日间模式');

    await wrapper.get('[data-testid="theme-toggle"]').trigger('click');
    expect(document.documentElement.getAttribute('data-theme')).toBe('light');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('light');
    expect(wrapper.get('[data-testid="theme-toggle"]').attributes('aria-label')).toBe('切换到夜晚模式');
  });

  it('点击刷新按钮触发 refresh 事件', async () => {
    const wrapper = mount(BrandBar, { props: { userId: 'u_10001', showRefresh: true } });
    await wrapper.get('[data-testid="refresh-button"]').trigger('click');
    expect(wrapper.emitted('refresh')).toHaveLength(1);
  });

  it('加载中显示骨架 userid chip、隐藏刷新按钮，但保留主题切换', () => {
    const wrapper = mount(BrandBar, { props: { loading: true, showRefresh: true, userId: 'u_10001' } });
    expect(wrapper.find('.sk-chip').exists()).toBe(true);
    expect(wrapper.find('[data-testid="user-chip"]').exists()).toBe(false);
    expect(wrapper.find('[data-testid="refresh-button"]').exists()).toBe(false);
    expect(wrapper.find('[data-testid="theme-toggle"]').exists()).toBe(true);
  });

  it('未开启 showRefresh 时不渲染刷新按钮', () => {
    const wrapper = mount(BrandBar, { props: { userId: 'u_10001' } });
    expect(wrapper.find('[data-testid="refresh-button"]').exists()).toBe(false);
  });
});

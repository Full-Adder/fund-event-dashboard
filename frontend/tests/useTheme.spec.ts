import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  THEME_STORAGE_KEY,
  createThemeController,
  resetThemeForTests,
  useTheme,
} from '@/composables/useTheme';
import { mockMatchMedia } from './helpers';

describe('useTheme', () => {
  beforeEach(() => {
    window.localStorage.clear();
    document.documentElement.removeAttribute('data-theme');
    mockMatchMedia(false);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    resetThemeForTests();
  });

  it('首次访问且无本地偏好时跟随系统深色偏好，且不写本地存储', () => {
    mockMatchMedia(true);
    const controller = createThemeController();
    expect(controller.theme.value).toBe('dark');
    expect(controller.isDark.value).toBe(true);
    expect(controller.toggleLabel.value).toBe('切换到日间模式');
    expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBeNull();
  });

  it('系统偏好为浅色时默认日间，按钮提示切换到夜晚模式', () => {
    const controller = createThemeController();
    expect(controller.theme.value).toBe('light');
    expect(controller.toggleLabel.value).toBe('切换到夜晚模式');
    expect(document.documentElement.getAttribute('data-theme')).toBe('light');
  });

  it('本地偏好优先于系统偏好', () => {
    mockMatchMedia(false);
    window.localStorage.setItem(THEME_STORAGE_KEY, 'dark');
    const controller = createThemeController();
    expect(controller.theme.value).toBe('dark');
    expect(document.documentElement.getAttribute('data-theme')).toBe('dark');

    resetThemeForTests();
    mockMatchMedia(true);
    window.localStorage.setItem(THEME_STORAGE_KEY, 'light');
    const lightController = createThemeController();
    expect(lightController.theme.value).toBe('light');
  });

  it('本地存储为非法值时回退到系统偏好', () => {
    window.localStorage.setItem(THEME_STORAGE_KEY, 'sepia');
    mockMatchMedia(true);
    const controller = createThemeController();
    expect(controller.theme.value).toBe('dark');
  });

  it('切换主题会更新 DOM、aria 提示并持久化到 localStorage', () => {
    const controller = createThemeController();
    controller.toggleTheme();
    expect(controller.theme.value).toBe('dark');
    expect(controller.toggleLabel.value).toBe('切换到日间模式');
    expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark');

    controller.toggleTheme();
    expect(controller.theme.value).toBe('light');
    expect(controller.toggleLabel.value).toBe('切换到夜晚模式');
    expect(document.documentElement.getAttribute('data-theme')).toBe('light');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('light');
  });

  it('localStorage 写入异常时切换仍然生效', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('storage disabled');
    });
    const controller = createThemeController();
    expect(() => controller.toggleTheme()).not.toThrow();
    expect(controller.theme.value).toBe('dark');
    expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
  });

  it('useTheme 返回同一共享控制器', () => {
    expect(useTheme()).toBe(useTheme());
  });
});

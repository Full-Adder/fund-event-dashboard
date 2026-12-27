import { computed, ref, type ComputedRef, type Ref } from 'vue';
import { THEME_STORAGE_KEY } from '@/constants';
import type { ThemeName } from '@/types';

export { THEME_STORAGE_KEY };
const THEME_ATTRIBUTE = 'data-theme';

export interface ThemeController {
  theme: Ref<ThemeName>;
  isDark: ComputedRef<boolean>;
  /** 按钮可访问名称：当前日间时提示切换到夜晚模式，反之亦然 */
  toggleLabel: ComputedRef<string>;
  toggleTheme: () => void;
  setTheme: (next: ThemeName) => void;
}

function readStoredTheme(): ThemeName | null {
  try {
    const stored = window.localStorage.getItem(THEME_STORAGE_KEY);
    return stored === 'light' || stored === 'dark' ? stored : null;
  } catch {
    // 隐私模式或禁用存储时按无本地偏好处理
    return null;
  }
}

function prefersDarkScheme(): boolean {
  try {
    return typeof window.matchMedia === 'function' && window.matchMedia('(prefers-color-scheme: dark)').matches;
  } catch {
    return false;
  }
}

/** 本地偏好优先；否则跟随系统 prefers-color-scheme；再兜底日间 */
export function resolveInitialTheme(): ThemeName {
  const stored = readStoredTheme();
  if (stored) return stored;
  return prefersDarkScheme() ? 'dark' : 'light';
}

export function applyThemeToDocument(theme: ThemeName): void {
  if (typeof document === 'undefined') return;
  document.documentElement.setAttribute(THEME_ATTRIBUTE, theme);
}

function persistTheme(theme: ThemeName): void {
  try {
    window.localStorage.setItem(THEME_STORAGE_KEY, theme);
  } catch {
    // 存储不可用时不影响本次切换
  }
}

/** 创建独立控制器（测试用）；首次访问不写 localStorage，只有手动切换才持久化 */
export function createThemeController(): ThemeController {
  const theme = ref<ThemeName>(resolveInitialTheme());
  const isDark = computed(() => theme.value === 'dark');
  const toggleLabel = computed(() => (theme.value === 'dark' ? '切换到日间模式' : '切换到夜晚模式'));
  applyThemeToDocument(theme.value);

  function apply(next: ThemeName): void {
    theme.value = next;
    applyThemeToDocument(next);
    persistTheme(next);
  }

  return {
    theme,
    isDark,
    toggleLabel,
    toggleTheme: () => apply(theme.value === 'dark' ? 'light' : 'dark'),
    setTheme: apply,
  };
}

let sharedController: ThemeController | null = null;

/** 全应用共享同一份主题状态：任何位置切换后，所有主题按钮同步更新 */
export function useTheme(): ThemeController {
  if (!sharedController) {
    sharedController = createThemeController();
  }
  return sharedController;
}

/** 仅测试隔离使用：丢弃共享实例并清除 DOM/本地偏好 */
export function resetThemeForTests(): void {
  sharedController = null;
  if (typeof document !== 'undefined') {
    document.documentElement.removeAttribute(THEME_ATTRIBUTE);
  }
  try {
    window.localStorage.removeItem(THEME_STORAGE_KEY);
  } catch {
    // ignore
  }
}

import { afterEach, vi } from 'vitest';

// jsdom 未实现 scrollTo；路由 scrollBehavior 在测试中静默
window.scrollTo = vi.fn() as unknown as typeof window.scrollTo;

afterEach(() => {
  document.body.innerHTML = '';
});

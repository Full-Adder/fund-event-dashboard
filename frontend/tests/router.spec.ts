import { describe, expect, it } from 'vitest';
import router, { simulatorEnabled } from '@/router';

describe('router', () => {
  it('测试环境未开启 VITE_ENABLE_SIMULATOR 时不注册 /simulator', () => {
    expect(simulatorEnabled).toBe(false);
    const paths = router.getRoutes().map((route) => route.path);
    expect(paths).not.toContain('/simulator');
  });

  it('根路径重定向到 /dashboard/u_10001', async () => {
    await router.push('/');
    await router.isReady();
    expect(router.currentRoute.value.path).toBe('/dashboard/u_10001');
    expect(router.currentRoute.value.name).toBe('dashboard');
    expect(router.currentRoute.value.params.userId).toBe('u_10001');
  });

  it('看板路由按 userId 匹配', async () => {
    await router.push('/dashboard/u_20002');
    expect(router.currentRoute.value.path).toBe('/dashboard/u_20002');
    expect(router.currentRoute.value.name).toBe('dashboard');
    expect(router.currentRoute.value.params.userId).toBe('u_20002');
  });

  it('未注册的 /simulator 与未知路径回到默认看板', async () => {
    await router.push('/simulator');
    expect(router.currentRoute.value.path).toBe('/dashboard/u_10001');
    await router.push('/not-exist/page');
    expect(router.currentRoute.value.path).toBe('/dashboard/u_10001');
  });
});

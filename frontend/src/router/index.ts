import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router';
import DashboardPage from '@/pages/DashboardPage.vue';
import { DEFAULT_USER_ID } from '@/constants';

const DEFAULT_DASHBOARD_PATH = `/dashboard/${DEFAULT_USER_ID}`;

/** 上游事件模拟页只在显式开启的构建中注册；生产构建 .env.production 为 false，构建产物不含该页 */
export const simulatorEnabled = import.meta.env.VITE_ENABLE_SIMULATOR === 'true';

export const routes: RouteRecordRaw[] = [
  { path: '/', redirect: DEFAULT_DASHBOARD_PATH },
  {
    path: '/dashboard/:userId',
    name: 'dashboard',
    component: DashboardPage,
    props: true,
  },
  ...(simulatorEnabled
    ? [
        {
          path: '/simulator',
          name: 'simulator',
          component: () => import('@/pages/SimulatorPage.vue'),
        } satisfies RouteRecordRaw,
      ]
    : []),
  // 未匹配路径回到默认看板，避免部署 History 路由后出现空白页
  { path: '/:pathMatch(.*)*', redirect: DEFAULT_DASHBOARD_PATH },
];

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior: () => ({ top: 0 }),
});

export default router;

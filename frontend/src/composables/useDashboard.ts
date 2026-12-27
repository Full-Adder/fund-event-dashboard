import { ref, toValue, watch, type MaybeRefOrGetter, type Ref } from 'vue';
import { fetchDashboard } from '@/api/dashboard';
import { normalizeApiError, type ApiError } from '@/api/http';
import type { DashboardData } from '@/types';

export type DashboardStatus = 'loading' | 'success' | 'error' | 'forbidden';

export interface UseDashboardResult {
  status: Ref<DashboardStatus>;
  data: Ref<DashboardData | null>;
  error: Ref<ApiError | null>;
  reload: () => Promise<void>;
}

/**
 * 看板查询状态机：进入即加载；403 归一为无权限，其余异常归一为请求失败。
 * 用递增序号丢弃过期响应，避免快速切换 userId 或连续刷新时旧响应覆盖新数据。
 */
export function useDashboard(userId: MaybeRefOrGetter<string>): UseDashboardResult {
  const status = ref<DashboardStatus>('loading');
  const data = ref<DashboardData | null>(null);
  const error = ref<ApiError | null>(null);
  let requestSequence = 0;

  async function load(): Promise<void> {
    const sequence = ++requestSequence;
    status.value = 'loading';
    error.value = null;
    data.value = null;
    try {
      const result = await fetchDashboard(toValue(userId));
      if (sequence !== requestSequence) return;
      data.value = result;
      status.value = 'success';
    } catch (cause) {
      if (sequence !== requestSequence) return;
      const normalized = normalizeApiError(cause);
      error.value = normalized;
      data.value = null;
      status.value = normalized.status === 403 ? 'forbidden' : 'error';
    }
  }

  watch(
    () => toValue(userId),
    () => {
      void load();
    },
    { immediate: true },
  );

  return { status, data, error, reload: load };
}

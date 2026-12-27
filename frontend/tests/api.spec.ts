import type { AxiosResponse } from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { fetchDashboard, normalizeDashboardData } from '@/api/dashboard';
import { EVENT_PATHS, postEvent, sendNavEvent, sendOrderStatusEvent } from '@/api/events';
import { ApiError, http, normalizeApiError, resolveApiBaseUrl } from '@/api/http';
import type { NavEvent, OrderStatusEvent } from '@/types';
import { normalDashboard } from './fixtures';

function axiosResponse(data: unknown, status = 200): AxiosResponse {
  return { data, status, statusText: 'OK', headers: {}, config: {} } as AxiosResponse;
}

function axiosHttpError(status: number, data: unknown) {
  return { isAxiosError: true, message: `Request failed with status code ${status}`, response: { status, data } };
}

describe('fetchDashboard', () => {
  it('请求相对路径并返回归一化数据', async () => {
    const getSpy = vi.spyOn(http, 'get').mockResolvedValue(axiosResponse({ code: 'OK', message: 'success', data: normalDashboard }));
    const data = await fetchDashboard('u_10001');
    expect(getSpy).toHaveBeenCalledWith('/api/v1/dashboard/u_10001/getKanBan');
    expect(data).toEqual(normalDashboard);
  });

  it('对路径参数做 encodeURIComponent', async () => {
    const getSpy = vi.spyOn(http, 'get').mockResolvedValue(axiosResponse({ code: 'OK', message: 'success', data: normalDashboard }));
    await fetchDashboard('u/10001 x');
    expect(getSpy).toHaveBeenCalledWith('/api/v1/dashboard/u%2F10001%20x/getKanBan');
  });

  it('HTTP 200 但 code 非 OK 时抛出 ApiError', async () => {
    vi.spyOn(http, 'get').mockResolvedValue(axiosResponse({ code: 'INTERNAL_ERROR', message: '系统繁忙', data: null }));
    await expect(fetchDashboard('u_10001')).rejects.toMatchObject({
      name: 'ApiError',
      status: 200,
      code: 'INTERNAL_ERROR',
      message: '系统繁忙',
    });
  });

  it('HTTP 200 但 data 为空对象以外内容时抛出 ApiError', async () => {
    vi.spyOn(http, 'get').mockResolvedValue(axiosResponse({ code: 'OK', message: 'success', data: null }));
    await expect(fetchDashboard('u_10001')).rejects.toMatchObject({ code: 'INVALID_RESPONSE' });
  });

  it('HTTP 403 归一为带 status=403 的 ApiError', async () => {
    vi.spyOn(http, 'get').mockRejectedValue(axiosHttpError(403, { code: 'FORBIDDEN', message: '无权限', data: null }));
    await expect(fetchDashboard('u_10001')).rejects.toMatchObject({
      name: 'ApiError',
      status: 403,
      code: 'FORBIDDEN',
      message: '无权限',
    });
  });

  it('HTTP 500 且响应体非 JSON 时使用通用文案', async () => {
    vi.spyOn(http, 'get').mockRejectedValue(axiosHttpError(500, '<html>error</html>'));
    await expect(fetchDashboard('u_10001')).rejects.toMatchObject({
      status: 500,
      code: 'HTTP_500',
      message: '请求失败（HTTP 500）',
    });
  });
});

describe('normalizeDashboardData', () => {
  it('保留金额/份额/净值字符串，不做数值换算', () => {
    const data = normalizeDashboardData(
      {
        userId: 'u_1',
        recentOrders: [
          {
            orderId: 'o1',
            orderType: 'BUY',
            productCode: 'F1',
            orderAmount: '25000.00',
            statusCode: 'PURCHASE',
            statusName: '购买',
            updatedAt: '2026-12-27T14:32:10+08:00',
          },
        ],
        holdings: [
          { productCode: 'F1', shares: '100.00', nav: '1.2345', navTime: '2026-12-27T15:00:00+08:00', holdingAmount: '123.45' },
          { productCode: 'F2', shares: '10.00', nav: null, navTime: null, navAvailable: false, holdingAmount: null },
        ],
        totalHoldingAmount: '123.45',
        dataUpdatedAt: '2026-12-27T15:00:02+08:00',
      },
      'fallback',
    );
    expect(data.userId).toBe('u_1');
    expect(data.totalHoldingAmount).toBe('123.45');
    expect(data.holdings[0]).toMatchObject({ shares: '100.00', nav: '1.2345', holdingAmount: '123.45', navAvailable: true });
    // 缺 navAvailable 的旧报文按是否有持仓金额推断
    expect(data.holdings[1]).toMatchObject({ navAvailable: false, holdingAmount: null });
  });

  it('字段缺失时提供安全默认值', () => {
    const data = normalizeDashboardData({}, 'fallback');
    expect(data).toEqual({
      userId: 'fallback',
      recentOrders: [],
      holdings: [],
      totalHoldingAmount: '0.00',
      dataUpdatedAt: null,
    });
  });

  it('非对象数据抛出 INVALID_RESPONSE', () => {
    expect(() => normalizeDashboardData(null, 'u_1')).toThrowError(ApiError);
    try {
      normalizeDashboardData('bad', 'u_1');
    } catch (error) {
      expect(error).toMatchObject({ code: 'INVALID_RESPONSE' });
    }
  });
});

describe('normalizeApiError', () => {
  it('已归一化的 ApiError 原样返回', () => {
    const original = new ApiError('x', { status: 500, code: 'X' });
    expect(normalizeApiError(original)).toBe(original);
  });

  it('axios 网络错误归一为 NETWORK_ERROR（无 status）', () => {
    const error = normalizeApiError({ isAxiosError: true, message: 'Network Error', code: 'ERR_NETWORK' });
    expect(error).toBeInstanceOf(ApiError);
    expect(error.code).toBe('NETWORK_ERROR');
    expect(error.status).toBeUndefined();
  });

  it('axios 超时归一为 TIMEOUT', () => {
    expect(normalizeApiError({ isAxiosError: true, code: 'ECONNABORTED' }).code).toBe('TIMEOUT');
    expect(normalizeApiError({ isAxiosError: true, code: 'ETIMEDOUT' }).code).toBe('TIMEOUT');
  });

  it('保留响应体中的 code / message / body', () => {
    const body = { code: 'EVENT_ID_CONFLICT', message: 'eventId 冲突', data: null };
    const error = normalizeApiError(axiosHttpError(409, body));
    expect(error.status).toBe(409);
    expect(error.code).toBe('EVENT_ID_CONFLICT');
    expect(error.message).toBe('eventId 冲突');
    expect(error.body).toBe(body);
  });

  it('非 axios 的普通异常与未知值也能归一', () => {
    expect(normalizeApiError(new Error('boom'))).toMatchObject({ code: 'UNKNOWN_ERROR', message: 'boom' });
    expect(normalizeApiError('what')).toMatchObject({ code: 'UNKNOWN_ERROR', message: '请求失败' });
  });
});

describe('resolveApiBaseUrl', () => {
  afterEach(() => {
    vi.unstubAllEnvs();
  });

  it('默认返回空串，走同源相对路径', () => {
    expect(resolveApiBaseUrl()).toBe('');
  });

  it('配置了接口前缀时去掉末尾斜杠', () => {
    vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.com/');
    expect(resolveApiBaseUrl()).toBe('https://api.example.com');
  });
});

describe('事件接入 API', () => {
  const nav: NavEvent = {
    eventId: 'evt-nav-1',
    eventTime: '2026-12-27T15:00:00.000+08:00',
    productCode: 'F000001',
    nav: '1.2345',
  };
  const orderStatus: OrderStatusEvent = {
    eventId: 'evt-st-1',
    eventTime: '2026-12-27T14:32:10.000+08:00',
    userId: 'u_10001',
    orderId: 'ord-buy-1',
    orderType: 'BUY',
    productCode: 'F000001',
    orderAmount: '25000.00',
    toStatus: 'PAY_SUCCESS',
  };

  it('三类事件使用约定的接入路径', () => {
    expect(EVENT_PATHS).toEqual({
      'order-status': '/api/v1/events/order-status',
      'share-change': '/api/v1/events/share-change',
      nav: '/api/v1/events/nav',
    });
  });

  it('成功回执按契约归一化（含 duplicate 标志）', async () => {
    const receipt = { eventId: 'evt-nav-1', duplicate: true, receivedAt: '2026-12-27T23:05:00.123+08:00' };
    const postSpy = vi
      .spyOn(http, 'post')
      .mockResolvedValue(axiosResponse({ code: 'OK', message: 'accepted', data: receipt }));
    const result = await sendNavEvent(nav);
    expect(postSpy).toHaveBeenCalledWith('/api/v1/events/nav', nav);
    expect(result).toEqual({ code: 'OK', message: 'accepted', data: receipt });
  });

  it('409 EVENT_ID_CONFLICT 抛出保留错误码与响应体的 ApiError', async () => {
    const body = { code: 'EVENT_ID_CONFLICT', message: 'eventId 冲突', data: null };
    vi.spyOn(http, 'post').mockRejectedValue(axiosHttpError(409, body));
    await expect(sendOrderStatusEvent(orderStatus)).rejects.toMatchObject({
      name: 'ApiError',
      status: 409,
      code: 'EVENT_ID_CONFLICT',
      message: 'eventId 冲突',
      body,
    });
  });

  it('HTTP 200 但 code 非 OK 或缺少 data 时抛出 ApiError', async () => {
    vi.spyOn(http, 'post').mockResolvedValueOnce(axiosResponse({ code: 'INVALID_PARAM', message: '参数非法', data: null }));
    await expect(postEvent('nav', nav)).rejects.toMatchObject({ status: 200, code: 'INVALID_PARAM', message: '参数非法' });

    vi.spyOn(http, 'post').mockResolvedValueOnce(axiosResponse({ code: 'OK', message: 'accepted', data: null }));
    await expect(postEvent('nav', nav)).rejects.toMatchObject({ code: 'INVALID_RESPONSE' });
  });
});

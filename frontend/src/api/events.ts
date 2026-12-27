import { ApiError, http, isRecord, normalizeApiError } from './http';
import type { ApiEnvelope, EventPayloadMap, EventReceipt, EventType } from '@/types';

export const EVENT_PATHS: Record<EventType, string> = {
  'order-status': '/api/v1/events/order-status',
  'share-change': '/api/v1/events/share-change',
  nav: '/api/v1/events/nav',
};

/** 发送单条上游事件；非 OK 或缺少 data 的响应按失败处理，错误体保留在 ApiError.body 供模拟器展示 */
export async function postEvent<K extends EventType>(
  eventType: K,
  payload: EventPayloadMap[K],
): Promise<ApiEnvelope<EventReceipt>> {
  let response;
  try {
    response = await http.post<ApiEnvelope<EventReceipt>>(EVENT_PATHS[eventType], payload);
  } catch (cause) {
    throw normalizeApiError(cause);
  }

  const body: unknown = response.data;
  if (!isRecord(body) || body.code !== 'OK') {
    const code = isRecord(body) && typeof body.code === 'string' ? body.code : 'INVALID_RESPONSE';
    const message = isRecord(body) && typeof body.message === 'string' ? body.message : '事件回执格式异常';
    throw new ApiError(message, { status: response.status, code, body });
  }
  if (!isRecord(body.data)) {
    throw new ApiError('事件回执缺少 data', { status: response.status, code: 'INVALID_RESPONSE', body });
  }

  const receipt: EventReceipt = {
    eventId: typeof body.data.eventId === 'string' ? body.data.eventId : payload.eventId,
    duplicate: body.data.duplicate === true,
    receivedAt: typeof body.data.receivedAt === 'string' ? body.data.receivedAt : '',
  };
  return {
    code: body.code,
    message: typeof body.message === 'string' ? body.message : 'accepted',
    data: receipt,
  };
}

export function sendOrderStatusEvent(payload: EventPayloadMap['order-status']): Promise<ApiEnvelope<EventReceipt>> {
  return postEvent('order-status', payload);
}

export function sendShareChangeEvent(payload: EventPayloadMap['share-change']): Promise<ApiEnvelope<EventReceipt>> {
  return postEvent('share-change', payload);
}

export function sendNavEvent(payload: EventPayloadMap['nav']): Promise<ApiEnvelope<EventReceipt>> {
  return postEvent('nav', payload);
}

import axios, { AxiosError } from 'axios';

const DEFAULT_TIMEOUT_MS = 15_000;

/** 接口前缀：未配置时返回空串，走同源相对路径（/api/...） */
export function resolveApiBaseUrl(): string {
  const raw = import.meta.env.VITE_API_BASE_URL;
  if (typeof raw !== 'string') return '';
  return raw.trim().replace(/\/+$/, '');
}

export const http = axios.create({
  baseURL: resolveApiBaseUrl(),
  timeout: DEFAULT_TIMEOUT_MS,
  headers: { Accept: 'application/json' },
});

export interface ApiErrorOptions {
  status?: number;
  code?: string;
  body?: unknown;
}

/** 归一化后的接口错误：status 仅在拿到 HTTP 响应时存在 */
export class ApiError extends Error {
  readonly status?: number;
  readonly code: string;
  readonly body?: unknown;

  constructor(message: string, options: ApiErrorOptions = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = options.status;
    this.code = options.code ?? 'UNKNOWN_ERROR';
    this.body = options.body;
  }
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function errorMessageFromBody(body: unknown, status?: number): string | null {
  if (isRecord(body) && typeof body.message === 'string' && body.message.trim()) {
    return body.message;
  }
  return status === undefined ? null : `请求失败（HTTP ${status}）`;
}

/** 把 axios 错误、ApiError 与未知异常统一成 ApiError，页面据此区分 403 / 其他失败 */
export function normalizeApiError(cause: unknown): ApiError {
  if (cause instanceof ApiError) return cause;

  if (axios.isAxiosError(cause)) {
    const error = cause as AxiosError;
    if (error.response) {
      const { status, data } = error.response;
      const code = isRecord(data) && typeof data.code === 'string' && data.code ? data.code : `HTTP_${status}`;
      const message = errorMessageFromBody(data, status) ?? '请求失败';
      return new ApiError(message, { status, code, body: data });
    }
    if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') {
      return new ApiError('请求超时，请稍后重试', { code: 'TIMEOUT' });
    }
    return new ApiError('网络异常，请检查网络后重试', { code: 'NETWORK_ERROR' });
  }

  if (cause instanceof Error) {
    return new ApiError(cause.message || '请求失败', { code: 'UNKNOWN_ERROR' });
  }
  return new ApiError('请求失败', { code: 'UNKNOWN_ERROR' });
}

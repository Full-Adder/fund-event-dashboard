export const EMPTY_PLACEHOLDER = '—';

const SHANGHAI_TIME_ZONE = 'Asia/Shanghai';

const SHANGHAI_PARTS_FORMATTER = new Intl.DateTimeFormat('en-GB', {
  timeZone: SHANGHAI_TIME_ZONE,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hourCycle: 'h23',
});

export interface ShanghaiParts {
  year: string;
  month: string;
  day: string;
  hour: string;
  minute: string;
  second: string;
}

/** 按 Asia/Shanghai 取墙上时间各部分，不依赖运行环境的本地时区 */
export function getShanghaiParts(date: Date): ShanghaiParts {
  const parts: ShanghaiParts = { year: '', month: '', day: '', hour: '', minute: '', second: '' };
  for (const part of SHANGHAI_PARTS_FORMATTER.formatToParts(date)) {
    if (part.type in parts) {
      parts[part.type as keyof ShanghaiParts] = part.value;
    }
  }
  return parts;
}

/** 解析时间字符串：带时区按原时区；无时区按 Asia/Shanghai 墙上时间理解（避免跟随浏览器时区） */
function parseTimestamp(value: string): Date | null {
  const trimmed = value.trim();
  if (!trimmed) return null;

  if (/^\d{4}-\d{2}-\d{2}$/.test(trimmed)) {
    const dateOnly = new Date(`${trimmed}T00:00:00+08:00`);
    return Number.isNaN(dateOnly.getTime()) ? null : dateOnly;
  }

  const hasTimeZone = /(?:Z|[+-]\d{2}:?\d{2})$/i.test(trimmed);
  const withT = trimmed.includes('T') ? trimmed : trimmed.replace(' ', 'T');
  const candidate = hasTimeZone ? withT : `${withT}+08:00`;
  const date = new Date(candidate);
  return Number.isNaN(date.getTime()) ? null : date;
}

/** 输出 YYYY-MM-DD HH:mm:ss（Asia/Shanghai）；空值或非法值返回 — */
export function formatDateTime(value: string | null | undefined): string {
  if (value == null) return EMPTY_PLACEHOLDER;
  const date = parseTimestamp(value);
  if (!date) return EMPTY_PLACEHOLDER;
  const parts = getShanghaiParts(date);
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}:${parts.second}`;
}

/** 仅输出时间部分 HH:mm:ss（Asia/Shanghai），用于模拟器请求记录 */
export function formatClockTime(date: Date): string {
  const parts = getShanghaiParts(date);
  return `${parts.hour}:${parts.minute}:${parts.second}`;
}

/**
 * 金额千分位分组：只做整数部分分组，小数位与响应字符串保持一致（不转 Number，避免精度丢失）。
 * 已带逗号或正负号的输入会先规范化再分组；无法识别时原样返回。
 */
export function groupThousands(value: string | null | undefined): string {
  if (value == null) return EMPTY_PLACEHOLDER;
  const raw = String(value).trim();
  if (!raw) return EMPTY_PLACEHOLDER;

  let sign = '';
  let body = raw;
  if (body.startsWith('+') || body.startsWith('-')) {
    sign = body[0] === '-' ? '-' : '';
    body = body.slice(1);
  }
  body = body.replace(/,/g, '');

  const [integerPart = '', fractionPart] = body.split('.');
  if (!/^\d+$/.test(integerPart)) return raw;
  const grouped = integerPart.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  return `${sign}${grouped}${fractionPart !== undefined ? `.${fractionPart}` : ''}`;
}

/** 金额（不带货币符号，自动补千分位）；空值返回 — */
export function formatAmount(value: string | null | undefined): string {
  return groupThousands(value);
}

/** 人民币金额：¥ 前缀 + 千分位；空值返回 — */
export function formatCurrency(value: string | null | undefined): string {
  const grouped = groupThousands(value);
  if (grouped === EMPTY_PLACEHOLDER) return grouped;
  return grouped.startsWith('-') ? `-¥${grouped.slice(1)}` : `¥${grouped}`;
}

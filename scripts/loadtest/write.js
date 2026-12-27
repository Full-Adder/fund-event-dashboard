// 基金事件看板 · 写路径压测（k6）
// 目标接口：POST /api/v1/events/{order-status|share-change|nav}
//
// 运行示例：
//   k6 run -e BASE_URL=http://127.0.0.1:8080 -e RATE=100 -e DURATION=30s scripts/loadtest/write.js
//   k6 run -e RATE=1000 -e DURATION=1m -e EVENT_TYPE=mixed -e PRE_VUS=200 -e MAX_VUS=800 scripts/loadtest/write.js
//
// 环境变量：
//   BASE_URL      后端地址，默认 http://127.0.0.1:8080
//   RATE          目标写入速率（TPS，events/s），默认 100；压测基线为三类合计 5000 TPS
//   DURATION      持续时间，默认 30s
//   PRE_VUS       constant-arrival-rate 的 preAllocatedVUs，默认 max(10, ceil(RATE/20))
//   MAX_VUS       constant-arrival-rate 的 maxVUs，默认 max(PRE_VUS*5, 50)
//   EVENT_TYPE    order-status | share-change | nav | mixed，默认 order-status；mixed 按 (VU+ITER) 轮换三类
//   PRODUCT_COUNT 产品数量（共享热点产品数），默认 10
//   RUN_ID        运行标识（用于生成唯一 eventId/userId/orderId）；默认时间戳+随机数，分布式/多机压测时请为每台设置唯一值
//   TIMEOUT       单请求超时，默认 5s
//
// 唯一性：eventId = k6_{RUN_ID}_{VU}_{ITER}_{类型}，每次迭代唯一（满足后端 eventId 1-64 位 [A-Za-z0-9_.:-] 约束）。
// eventTime 使用 Asia/Shanghai +08:00 的当前时间；金额/份额/净值为十进制字符串。
// 注意：每次写入都会在 event_logs / outbox 中新增记录并触发读模型处理，
//       请仅在测试/压测环境运行，控制时长与 RATE；不要在共享开发库长时间高 TPS 施压。
import http from 'k6/http';
import { check } from 'k6';
import { Counter, Rate } from 'k6/metrics';

function positiveInt(value, fallback) {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? Math.floor(n) : fallback;
}

function shanghaiIso(date) {
  // 将 UTC 时间平移 8 小时后输出 ISO 字符串并替换时区后缀，得到 +08:00 的 ISO-8601
  return new Date(date.getTime() + 8 * 3600 * 1000).toISOString().replace('Z', '+08:00');
}

const BASE_URL = (__ENV.BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');
const RATE = positiveInt(__ENV.RATE, 100);
const DURATION = __ENV.DURATION || '30s';
const PRE_VUS = positiveInt(__ENV.PRE_VUS, Math.max(10, Math.ceil(RATE / 20)));
const MAX_VUS = positiveInt(__ENV.MAX_VUS, Math.max(PRE_VUS * 5, 50));
const EVENT_TYPE = (__ENV.EVENT_TYPE || 'order-status').toLowerCase();
const PRODUCT_COUNT = positiveInt(__ENV.PRODUCT_COUNT, 10);
const TIMEOUT = __ENV.TIMEOUT || '5s';
// 限制 RUN_ID 长度（<=20），确保生成的 eventId/userId/orderId 不超过后端 64 位上限
const RUN_ID = (__ENV.RUN_ID || `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`)
  .replace(/[^A-Za-z0-9_.:-]/g, '')
  .slice(0, 20);

const ALLOWED_TYPES = ['order-status', 'share-change', 'nav', 'mixed'];
if (!ALLOWED_TYPES.includes(EVENT_TYPE)) {
  throw new Error(`EVENT_TYPE 仅支持 ${ALLOWED_TYPES.join(' | ')}，当前为 ${EVENT_TYPE}`);
}

const accepted = new Counter('events_accepted');
const duplicate = new Counter('events_duplicate');
const conflict = new Counter('events_conflict');
const failed = new Counter('events_failed');
const acceptOk = new Rate('event_accept_ok');

export const options = {
  scenarios: {
    event_write: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: PRE_VUS,
      maxVUs: MAX_VUS,
      gracefulStop: '10s',
    },
  },
  thresholds: {
    checks: ['rate>0.99'],
    http_req_failed: ['rate<0.01'],
    event_accept_ok: ['rate>0.99'],
  },
};

function pickType() {
  if (EVENT_TYPE !== 'mixed') {
    return EVENT_TYPE;
  }
  const kinds = ['order-status', 'share-change', 'nav'];
  return kinds[(__VU + __ITER) % kinds.length];
}

function buildEvent(type, now) {
  const eventTime = shanghaiIso(now);
  const user = `k6u_${RUN_ID}_${__VU}`;
  const productIndex = (__VU + __ITER) % PRODUCT_COUNT;
  const product = `F_${RUN_ID}_${productIndex}`;

  if (type === 'nav') {
    return {
      path: '/api/v1/events/nav',
      payload: {
        eventId: `k6_${RUN_ID}_${__VU}_${__ITER}_n`,
        eventTime,
        productCode: product,
        nav: '1.0000',
      },
    };
  }

  const order = `k6o_${RUN_ID}_${__VU}_${__ITER}`;
  if (type === 'share-change') {
    return {
      path: '/api/v1/events/share-change',
      payload: {
        eventId: `k6_${RUN_ID}_${__VU}_${__ITER}_s`,
        eventTime,
        userId: user,
        orderId: order,
        productCode: product,
        direction: 'BUY',
        shares: '1.00',
      },
    };
  }

  return {
    path: '/api/v1/events/order-status',
    payload: {
      eventId: `k6_${RUN_ID}_${__VU}_${__ITER}_o`,
      eventTime,
      userId: user,
      orderId: order,
      orderType: 'BUY',
      productCode: product,
      orderAmount: '100.00',
      toStatus: 'PURCHASE',
    },
  };
}

export default function () {
  const type = pickType();
  const event = buildEvent(type, new Date());
  const url = `${BASE_URL}${event.path}`;
  const res = http.post(url, JSON.stringify(event.payload), {
    headers: { 'Content-Type': 'application/json' },
    timeout: TIMEOUT,
    tags: { name: `post_${type}`, endpoint: 'events', event_type: type },
  });

  let body = null;
  try {
    body = res.json();
  } catch (e) {
    body = null;
  }
  const code = body && typeof body.code === 'string' ? body.code : '';
  const isDuplicate = !!(body && body.data && body.data.duplicate === true);
  const ok = res.status === 200 && code === 'OK';

  acceptOk.add(ok);
  if (ok) {
    if (isDuplicate) {
      duplicate.add(1, { event_type: type });
    } else {
      accepted.add(1, { event_type: type });
    }
  } else if (res.status === 409) {
    conflict.add(1, { event_type: type });
  } else {
    failed.add(1, { status: String(res.status), event_type: type });
  }

  check(res, {
    'HTTP 200': (r) => r.status === 200,
    'body code=OK': () => code === 'OK',
  });
}

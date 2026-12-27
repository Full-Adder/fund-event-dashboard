// 基金事件看板 · 读路径压测（k6）
// 目标接口：GET /api/v1/dashboard/{userId}/getKanBan
//
// 运行示例：
//   k6 run -e BASE_URL=http://127.0.0.1:8080 -e USER_ID=demo_u1 -e VUS=50 -e DURATION=30s scripts/loadtest/read.js
//   k6 run -e RATE=2000 -e VUS=200 -e MAX_VUS=1000 -e DURATION=1m scripts/loadtest/read.js
//
// 环境变量：
//   BASE_URL       后端地址，默认 http://127.0.0.1:8080
//   USER_ID        查询用户，默认 demo_u1（建议用有数据且稳定的用户；不同 VU 共享同一用户以贴近热点读）
//   VUS            constant-vus 的并发数；或 constant-arrival-rate 的 preAllocatedVUs，默认 50
//   DURATION       持续时间，默认 30s
//   RATE           可选：设置后改用 constant-arrival-rate（每秒目标请求数，即目标读 QPS）
//   MAX_VUS        constant-arrival-rate 的 maxVUs，默认 max(VUS*4, 100)
//   P99_MS         http_req_duration 的 P99 阈值（毫秒），默认 50（需求基线：读服务端 P99 ≤ 50ms）
//   TIMEOUT        单请求超时，默认 5s
//
// 说明：本脚本仅做只读 GET，不改动数据；不设置 sleep，以尽快施压（constant-vus）或由到达率控制（RATE）。
// 5 万 QPS 基线需要多台压测机/分布式执行与已扩容的后端 query 实例、Redis、MySQL，详见 scripts/loadtest/README.md。
import http from 'k6/http';
import { check } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

function positiveInt(value, fallback) {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? Math.floor(n) : fallback;
}

const BASE_URL = (__ENV.BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');
const USER_ID = __ENV.USER_ID || 'demo_u1';
const VUS = positiveInt(__ENV.VUS, 50);
const DURATION = __ENV.DURATION || '30s';
const RATE = positiveInt(__ENV.RATE, 0);
const MAX_VUS = positiveInt(__ENV.MAX_VUS, Math.max(VUS * 4, 100));
const P99_MS = positiveInt(__ENV.P99_MS, 50);
const TIMEOUT = __ENV.TIMEOUT || '5s';

const dashboardOk = new Rate('dashboard_ok');
const dashboardLatency = new Trend('dashboard_latency_ms', true);
const dashboardBad = new Counter('dashboard_bad_responses');

export const options = {
  scenarios:
    RATE > 0
      ? {
          dashboard_read: {
            executor: 'constant-arrival-rate',
            rate: RATE,
            timeUnit: '1s',
            duration: DURATION,
            preAllocatedVUs: VUS,
            maxVUs: MAX_VUS,
          },
        }
      : {
          dashboard_read: {
            executor: 'constant-vus',
            vus: VUS,
            duration: DURATION,
          },
        },
  thresholds: {
    checks: ['rate>0.99'],
    http_req_failed: ['rate<0.01'],
    dashboard_ok: ['rate>0.99'],
    // 需求基线：看板接口服务端 P99 ≤ 50ms（本地/单实例先调大 P99_MS 观察，压测环境再用默认严格阈值）
    http_req_duration: [`p(99)<${P99_MS}`],
    dashboard_latency_ms: [`p(99)<${P99_MS}`],
  },
};

export default function () {
  const url = `${BASE_URL}/api/v1/dashboard/${encodeURIComponent(USER_ID)}/getKanBan`;
  const res = http.get(url, {
    timeout: TIMEOUT,
    tags: { name: 'getKanBan', endpoint: 'dashboard' },
  });

  let code = '';
  try {
    const body = res.json();
    code = body && typeof body.code === 'string' ? body.code : '';
  } catch (e) {
    code = '';
  }

  const ok = res.status === 200 && code === 'OK';
  dashboardOk.add(ok);
  dashboardLatency.add(res.timings.duration);
  if (!ok) {
    dashboardBad.add(1, { status: String(res.status) });
  }

  check(res, {
    'HTTP 200': (r) => r.status === 200,
    'body code=OK': () => code === 'OK',
  });
}

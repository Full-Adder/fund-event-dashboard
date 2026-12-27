# 压测脚本（scripts/loadtest）

k6 脚本，用于验证需求 10.1 / 架构 3.14 的容量基线：

| 指标 | 基线目标 |
|---|---|
| 看板读 | 峰值 5 万 QPS，服务端 P99 ≤ 50ms |
| 上游事件写入（三类合计） | 峰值 5000 TPS |
| 事件发生到看板可见 | P99 ≤ 2s（按序、无缺失事件时） |

> 当前交付环境未安装 k6，本目录脚本**未实际运行压测**，仅做了 Node 语法解析检查（`node --input-type=module --check`）。
> 本文给出运行方式与分布式基线的压测方法，压测结果以实际环境报告为准。

## 文件

| 文件 | 说明 |
|---|---|
| `read.js` | 只读压测：`GET /api/v1/dashboard/{userId}/getKanBan`，校验 HTTP 200 + `code=OK`，统计 DASHBOARD 延迟 |
| `write.js` | 写入压测：`POST /api/v1/events/*`，每次迭代生成唯一 `eventId`（+08:00 的 `eventTime`），按固定到达率 `RATE` 施压 |

## 本地示例（仅验证脚本与链路，不代表 5 万 QPS / 5000 TPS）

```bash
# 安装 k6：https://grafana.com/docs/k6/latest/set-up/install-k6/ （macOS: brew install k6）

# 读：固定并发（默认 50 VU × 30s）；本地 P99 阈值可放宽以免误报
k6 run -e BASE_URL=http://127.0.0.1:8080 -e USER_ID=demo_u1 -e VUS=50 -e DURATION=30s -e P99_MS=500 scripts/loadtest/read.js

# 读：固定到达率（目标读 QPS）
k6 run -e BASE_URL=http://127.0.0.1:8080 -e USER_ID=demo_u1 -e RATE=1000 -e VUS=100 -e MAX_VUS=500 -e DURATION=1m -e P99_MS=500 scripts/loadtest/read.js

# 写：100 TPS × 30s，三类事件轮换
k6 run -e BASE_URL=http://127.0.0.1:8080 -e RATE=100 -e DURATION=30s -e EVENT_TYPE=mixed scripts/loadtest/write.js
```

`read.js` 的 `P99_MS` 默认 50（需求基线），本地/单实例运行常会因环境资源不足无法达标；本地验证时请显式放宽（如 `-e P99_MS=500`），正式压测环境使用默认阈值作为门槛。

## 环境变量

### read.js

| 变量 | 默认 | 说明 |
|---|---|---|
| `BASE_URL` | `http://127.0.0.1:8080` | 后端地址 |
| `USER_ID` | `demo_u1` | 查询用户（热点用户读） |
| `VUS` | `50` | `constant-vus` 并发；或 `constant-arrival-rate` 的 `preAllocatedVUs` |
| `DURATION` | `30s` | 持续时间 |
| `RATE` | 未设置 | 设置后启用 `constant-arrival-rate`，每秒目标请求数（QPS） |
| `MAX_VUS` | `max(VUS*4,100)` | `constant-arrival-rate` 最大 VU 数 |
| `P99_MS` | `50` | `http_req_duration` / `dashboard_latency_ms` 的 P99 阈值（毫秒） |
| `TIMEOUT` | `5s` | 单请求超时 |

### write.js

| 变量 | 默认 | 说明 |
|---|---|---|
| `BASE_URL` | `http://127.0.0.1:8080` | 后端地址 |
| `RATE` | `100` | 目标写入 TPS（`constant-arrival-rate` 每秒迭代数） |
| `DURATION` | `30s` | 持续时间 |
| `PRE_VUS` | `max(10, ceil(RATE/20))` | 预分配 VU |
| `MAX_VUS` | `max(PRE_VUS*5, 50)` | 最大 VU |
| `EVENT_TYPE` | `order-status` | `order-status` / `share-change` / `nav` / `mixed` |
| `PRODUCT_COUNT` | `10` | 共享产品数（构造产品热点） |
| `RUN_ID` | 时间戳+随机 | 运行标识；多机并行时务必为每台设置唯一值，避免 eventId 冲突 |
| `TIMEOUT` | `5s` | 单请求超时 |

## 自定义指标

- `read.js`：`dashboard_ok`（成功率）、`dashboard_latency_ms`（端到端耗时，含网络）、`dashboard_bad_responses`；k6 内建 `http_req_duration`、`http_req_failed`、`checks`。
- `write.js`：`events_accepted` / `events_duplicate` / `events_conflict` / `events_failed`（Counter，含 `event_type` 标签）、`event_accept_ok`（成功率）；k6 内建指标同上。

## 按基线做分布式压测（5 万 QPS 读 / 5000 TPS 写）

本地单机 k6 进程无法产生 5 万 QPS，且单实例后端也无法承载；需要按架构 3.13 扩容后，在压测环境执行：

1. **准备环境**：按 `docs/design/02.整体架构设计.md` 第 3.13 节部署 MySQL/Redis/Kafka 与多实例 ingest/worker/query（query 建议先 8–16 实例，Nginx 多实例/云 LB），监控 Prometheus/Grafana 已就绪；被测用户/产品数据已预热（或先运行写压测生成数据）。
2. **准备压测数据**：读多用户场景可先运行 `write.js`（`EVENT_TYPE=mixed`）生成测试用户数据；`USER_ID` 可扩展为多用户（需自行改造脚本从文件/数组读取，或按多台压测机使用不同 `USER_ID`）。
3. **压测机部署**：使用多台同地域压测机（避免跨公网/跨可用区抖动），或使用 Grafana k6 Operator（Kubernetes 上分布式运行 k6 CRD），或 k6 Cloud；各实例设置同一 `BASE_URL`、各自唯一 `RUN_ID`（写）/不同 `USER_ID`（读，可选）。
4. **读压测目标**：总到达率 50000/s。例如 10 台压测机各 `RATE=5000`（或每台 `VUS` 按实际单机能力调高、`RATE` 固定更稳定）；单台 k6 能达到的 QPS 取决于压测机 CPU/网络与响应耗时，**以压测机自身不成为瓶颈为准**（观察 k6 的 `dropped_iterations` 与 CPU）。
5. **写压测目标**：总到达率 5000/s，例如 5 台压测机各 `RATE=1000 EVENT_TYPE=mixed`（或按三类事件比例调整脚本），每台唯一 `RUN_ID`；观察 k6 `dropped_iterations`、`events_conflict`/`events_duplicate` 应为 0，P99 写入延迟与后端 outbox/读模型收敛情况。
6. **可见性压测（P99 ≤ 2s）**：写压测期间/结束后，用带预期时间戳的写入 + 轮询看板脚本（或改造 write.js 记录发送时间、read.js 轮询校验状态变化）测量事件发生到看板可见的延迟；当前 `scripts/simulator/simulate.sh` 仅做功能验证。
7. **稳定性与故障演练**：按基线持续时间（如 30–60 分钟浸润）运行；演练 Redis 故障回源、Kafka 不可用积压恢复、MySQL 主备切换（见 `docs/ops/故障处置.md`）。
8. **结果留存**：使用 `k6 run --summary-export=summary.json ...` 保存结果，并记录环境规格、实例数、数据量、阈值达标情况；不要以本地示例数据宣称达标。

### 压测注意事项

- **写压测会产生大量事件**（5000 TPS × 5 分钟 = 150 万条事件及其 outbox、读模型更新等），请只在独立测试/压测库执行，并评估 MySQL 容量与保留策略（事件明细默认保留 180 天，清理任务每小时执行）；不要对共享开发库或生产库随意施压。
- 读压测 `USER_ID` 用真实有数据的用户更能反映缓存命中；空用户看板也会走缓存回源路径，但结果不同，报告中需说明。
- Nginx/网关层若有 `proxy_read_timeout`、连接数限制等，压测前确认配置（参见 `infra/nginx/nginx.conf`）。
- 新写入事件经异步读模型刷新后才会在看板可见；写压测的成功回执不代表读模型已生效（见 API 文档接入语义）。
- 本目录脚本没有删除数据逻辑；压测后清理请遵循测试环境数据管理规范（不要在生产执行脚本清库）。

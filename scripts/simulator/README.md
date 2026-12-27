# 上游事件模拟器（scripts/simulator）

`simulate.sh` 通过**真实接入接口**发送事件，并用看板查询接口验证最终结果；不直接访问数据库/Redis/Kafka，不删除任何数据。每次运行自动生成唯一 `userId`（`sim_u_<时间戳>_<随机>_<场景>`）、`productCode`、`orderId` 与 `eventId`（`evt_sim_<run>_<场景>_<随机>`），不会影响 `demo_u1` 等已有用户。

## 依赖

- `bash`（兼容 macOS 自带 bash 3.2）、`curl`、`python3`（生成带 `+08:00` 的 ISO-8601 时间、解析 JSON 与断言）
- `jq` 可选（脚本内部使用 python3 解析与美化 JSON，不依赖 jq）

## 用法

```bash
# 默认 BASE_URL=http://127.0.0.1:8080
scripts/simulator/simulate.sh normal-buy
scripts/simulator/simulate.sh duplicate
scripts/simulator/simulate.sh out-of-order-sell
scripts/simulator/simulate.sh status-gap
scripts/simulator/simulate.sh old-nav

# 一次跑完全部场景
bash scripts/simulator/simulate.sh all

# 指定后端地址（例如经 Nginx 的入口）
BASE_URL=http://127.0.0.1:8080 FRONTEND_URL=http://localhost:5173 bash scripts/simulator/simulate.sh all
scripts/simulator/simulate.sh --help
```

环境变量：

| 变量 | 默认 | 说明 |
|---|---|---|
| `BASE_URL` | `http://127.0.0.1:8080` | 后端地址（local 单进程；或 Nginx 入口） |
| `FRONTEND_URL` | `http://localhost:5173` | 仅用于打印可访问的看板页面 URL |
| `POLL_TIMEOUT` | `20` | 等待读模型可见/走完等待窗口的超时秒数 |
| `POLL_INTERVAL` | `0.5` | 轮询看板间隔秒数 |
| `CURL_TIMEOUT` | `10` | 单次 curl 超时秒数 |
| `USER_ID` | 自动生成唯一值 | 可选：固定 userId（不要与已有数据冲突；共享环境勿并发重复使用） |

每个场景结束都会打印最终 `GET /api/v1/dashboard/{userId}/getKanBan` 的完整结果（缩进 JSON），并输出通过/失败断言统计；**全部断言通过退出码 0，有失败退出码 1**，参数/依赖错误退出码 2。

## 场景

| 场景 | 发送内容（eventTime 均为 Asia/Shanghai `+08:00`） | 预期结果 |
|---|---|---|
| `normal-buy` | 订单状态 4 条：`PURCHASE` → `PAYING` → `PAY_SUCCESS` → `BUY_CONFIRMED`（发生时间依次 +0/+1/+2/+3 秒）；份额 `BUY 100.00`；净值 `1.2345` | 订单状态 `BUY_CONFIRMED`（买入确认）；持仓份额 `100.00`、净值 `1.2345`、持仓金额 `123.45`、合计 `123.45` |
| `duplicate` | 同一事件（`PURCHASE`）相同报文发送两次；再用同一 `eventId` 发送 `orderAmount` 改为 `26000.00` 的不同报文 | 第 1 次 `duplicate=false`；第 2 次 HTTP 200 `duplicate=true`；不同报文返回 HTTP 409 `EVENT_ID_CONFLICT`；看板仍只有首次内容（状态 `PURCHASE`） |
| `out-of-order-sell` | 先发 `SELL 40.00`（eventTime 为当前 +4s），再发 `BUY 100.00`（eventTime 为当前 +1s，更早但更晚到）；再发净值 `2.0000` | 卖出先到挂起：看板暂不展示该持仓、无负份额、合计 `0.00`；买入到达后按 `(event_time, event_id)` 重放，最终份额 `60.00`、净值 `2.0000`、持仓金额 `120.00` |
| `status-gap` | 先发 `PURCHASE`（+0s），再发 `PAY_SUCCESS`（+2s，跳过 `PAYING`），等待约 2s 后补发 `PAYING`（+1s） | 缺口期间保持最近生效状态 `PURCHASE`（不前跳）；补齐后自动继续回放，最终 `PAY_SUCCESS`（支付成功） |
| `old-nav` | 先买份额 `50.00`，再发新净值 `1.5000`，最后发 `eventTime` 早 60 秒的旧净值 `2.5000` | 旧净值不覆盖新值：看板仍为 `nav=1.5000`、`navTime` 等于新净值发生时间、持仓金额 `75.00` |

## 本次实测（2026-12-28，对运行中的本地后端）

- 后端：`http://127.0.0.1:8080`（Spring Profile `local`，`fund.transport=local`，MySQL 8 + Redis 7）。
- 命令：`bash scripts/simulator/simulate.sh all`
- 结果：**退出码 0；通过 87 项，失败 0 项**；`RUN_TAG=1798390496_74ab`。
- 各场景使用的新用户：`sim_u_1798390496_74ab_buy` / `_dup` / `_oos` / `_gap` / `_nav`（未改动 `demo_u1` 等已有数据）。
- 关键断言：
  - normal-buy：`BUY_CONFIRMED`、份额 `100.00`、净值 `1.2345`、持仓金额/合计 `123.45`；
  - duplicate：第 2 次 `duplicate=true`；不同报文 HTTP 409 `EVENT_ID_CONFLICT`；看板保持 `PURCHASE`；
  - out-of-order-sell：卖出先到挂起无负份额；最终份额 `60.00`、净值 `2.0000`、持仓金额 `120.00`；
  - status-gap：缺口期间 `PURCHASE`；补齐后 `PAY_SUCCESS`；
  - old-nav：最终 `nav=1.5000`、`navTime=2026-12-28T00:55:14.052+08:00`、持仓金额 `75.00`。

> 实测日期与结果仅代表当时本地 `local` 模式环境；Kafka 传输模式、多角色部署未在本次环境实测。

# 基金事件看板 · 前端

Vue 3 + Vite + TypeScript + Vue Router + Axios 实现的看板前端，视觉与交互对齐 `../prototype/index.html`。
主题为纯手写 CSS 变量（日间 / 夜晚），不引入 Tailwind、Element Plus 或其他 UI 组件库（架构决策 D-07）。

## 快速开始

```bash
npm install
npm run dev        # http://localhost:5173/ ，/api 由 Vite 代理到 http://localhost:8080
npm run test:run   # Vitest + @vue/test-utils + jsdom
npm run typecheck  # vue-tsc（应用与测试）+ tsc（vite.config.ts）
npm run build      # 先 typecheck，再 vite build（生产模式，mode=production）
npm run preview    # 本地预览生产构建
```

## 路由

| 路径 | 说明 |
|---|---|
| `/` | 重定向到 `/dashboard/u_10001` |
| `/dashboard/:userId` | 看板页，`userId` 通过 props 传入页面，变化时重新请求 |
| `/simulator` | 上游事件模拟页。仅当 `VITE_ENABLE_SIMULATOR === "true"` 时注册 |
| 其他未知路径 | 重定向到默认看板 |

### 环境变量

| 文件 | `VITE_ENABLE_SIMULATOR` | 说明 |
|---|---|---|
| `.env.development` | `true` | `npm run dev` 与 `vite build --mode development` 注册 `/simulator` |
| `.env.production` | `false` | `npm run build` 的产物不包含模拟页与事件接口代码 |

`VITE_API_BASE_URL` 默认空串（相对路径 `/api/...`，开发时经 Vite 代理，生产由 Nginx 反向代理）；如前端独立域名部署，可在对应 env 文件填写接口前缀。

> 生产构建已实测：`dist/assets` 仅含 `index-*.js` / `index-*.css`，检索不到 `SimulatorPage`、`/simulator`、`/api/v1/events/`；`--mode development` 构建才会产出模拟页分包。

## 接口

- 看板：`GET /api/v1/dashboard/{userId}/getKanBan`（`encodeURIComponent(userId)`），`code=OK` 视为成功。
- 事件（仅模拟页使用）：`POST /api/v1/events/order-status`、`/api/v1/events/share-change`、`/api/v1/events/nav`。
- 统一错误归一在 `src/api/http.ts`：`HTTP 403 → forbidden`；其余 HTTP 错误 / 5xx / 超时（15s）/ 网络错误 → `error`。
  - 请求失败展示「数据加载失败 + 重新加载」，无权限展示「403 · FORBIDDEN 暂无访问权限 + 返回我的看板」（本期预留）。

## 页面状态

- 顶部栏：品牌、userid chip（省略 + `title`）、日夜切换、刷新（加载/失败/无权限时隐藏；加载中 userid 为骨架 chip）。
- 加载中：骨架屏 + `aria-busy="true"` + 隐藏文本「加载中」。
- 正常 / 空数据：汇总卡（`¥` + 千分位、CNY、数据更新时间）、最近订单（最近 5 笔，按后端顺序）、持仓明细（按后端顺序，不重排）。
- 部分无净值：`navAvailable=false` 或 `holdingAmount=null` → 持仓金额「—」+「暂无净值」标签，净值/净值时间「—」，保留份额，展示脚注；合计直接使用后端 `totalHoldingAmount`。
- 超长文本：userid、订单号、产品编码、状态名、持仓金额等均 `ellipsis + title`，不撑破布局。
- 错误与 403、空数据、加载中状态均可切换主题。

### 展示口径（`src/utils/format.ts`）

- 金额：只做字符串千分位分组，不转 `Number`、不改写小数位；合计/订单/持仓金额加 `¥` 前缀（负数 `-¥`）。
- 份额、净值：按响应字符串原样展示（份额不做千分位改写）。
- 时间：`updatedAt` / `navTime` / `dataUpdatedAt` 统一按 `Asia/Shanghai` 解析并输出 `YYYY-MM-DD HH:mm:ss`；带时区的 ISO 字符串换算到上海时间，不带时区的字符串按上海墙上时间理解；`null` / 非法值输出 `—`。
- 状态色：`PURCHASE/PAYING/SELLING/SELL_CONFIRMED=info`、`PAY_SUCCESS/BUY_CONFIRMED/ARRIVED=success`、`CANCELLED/CLOSED=muted`、`PAY_FAILED=danger`、`REFUNDED=warn`，未知=info（状态名原样展示）。

## 主题

- `index.html` 头部内联脚本在首帧前读取 `localStorage["fund-dashboard-theme"]`（`light` / `dark`），无偏好时跟随 `prefers-color-scheme`，设置 `html[data-theme]` 防闪烁。
- `src/styles/tokens.css` 定义日/夜两套完整 token（含状态色、骨架屏、控制台/模拟器）。组件内不写死颜色。
- `src/composables/useTheme.ts`：共享控制器；按钮 `aria-label` / `title` 随主题在「切换到夜晚模式」/「切换到日间模式」间切换；手动切换才写入 localStorage。

## 上游事件模拟页（仅测试构建）

- 全局参数：`userId`（默认 `u_10001`）、`productCode`（默认 `F000001`），并提供 `/dashboard/{userId}` 看板链接。
- 三类事件：订单状态 / 份额变动 / 基金净值；支持「表单」与「JSON」两种输入方式（JSON 按原始字段发送，切回表单会回填）。
- 自动生成唯一 `eventId` 与当前 `eventTime`（`Asia/Shanghai` 的 ISO-8601，含毫秒与 `+08:00`），可手动修改或重新生成。
- 前端校验：标识符 `[A-Za-z0-9_.:-]{1,64}`、带时区 ISO 时间、金额 2 位小数、份额 >0 且最多 2 位小数、净值 4 位小数；未知 `toStatus` 允许发送；不合法时不发请求并提示。
- 场景按钮（每次点击生成新的 eventId / orderId / eventTime，eventTime 落在当前时间之前约 10s，便于发送后立刻查看结果）：
  1. **正常买入流程**：净值 1.2345 → PURCHASE → PAYING → PAY_SUCCESS → BUY_CONFIRMED → 份额 BUY 100.00（订单金额 25000.00）。
  2. **重发上一事件**：以完全相同的 eventId 与报文重发上一事件，验证 `duplicate=true`（网络失败后也可重发）。
  3. **乱序（先发 SELL 后发 BUY）**：先发 SELL 40.00（事件时间更晚，份额不足会挂起），约 0.9s 后发 BUY 100.00（事件时间更早），验证最终份额 +60.00。
  4. **状态缺中间态**：先 PURCHASE、再 PAY_SUCCESS（缺 PAYING 会等待），约 0.9s 后补发事件时间更早的 PAYING，补齐后回放为「支付成功」。
  5. **旧净值晚到**：先发较新净值 2.0000，再发事件时间更早的 1.0000，最新净值应保持 2.0000。
- 请求记录：最新在前（最多 60 条），展示 label、成功/失败/duplicate 徽标、HTTP 状态、错误码（如 409 `EVENT_ID_CONFLICT`）、请求体与响应体（纯文本转义渲染，无 `v-html`）。

## 目录结构

```
frontend/
├── index.html                 # 主题防闪烁内联脚本
├── vite.config.ts             # /api 代理、@ 别名、Vitest 配置
├── tsconfig.json / tsconfig.node.json / env.d.ts
├── .env.development / .env.production
├── src/
│   ├── main.ts / App.vue / constants.ts
│   ├── router/index.ts
│   ├── pages/DashboardPage.vue、SimulatorPage.vue
│   ├── components/BrandBar、ThemeToggleButton、HeroCard、OrderList、HoldingsList、EmptyState、FeedbackState、Skeleton
│   ├── composables/useTheme.ts、useDashboard.ts
│   ├── api/http.ts、dashboard.ts、events.ts
│   ├── utils/format.ts、status.ts、holdings.ts、events.ts
│   ├── styles/tokens.css、base.css
│   └── types/index.ts
└── tests/                     # 9 个 spec，92 个用例
```

## 测试覆盖

| 文件 | 覆盖点 |
|---|---|
| `format.spec.ts` | 上海时区换算（跨日、Z、其他偏移、无时区）、空值 `—`、千分位、`¥` 前缀、负数 |
| `status.spec.ts` | 全部状态色映射、未知回退 info、无净值判定 |
| `useTheme.spec.ts` | 系统深/浅偏好、本地偏好优先、非法值回退、切换持久化、存储异常、共享实例 |
| `brandBar.spec.ts` | 品牌、超长 chip `title`、主题按钮 `aria-label/title` 同步骤变、刷新事件、加载骨架 |
| `dashboard.spec.ts` | 加载骨架 / 正常（5 订单 + 3 持仓）/ 刷新 / 空数据 / 5xx 失败与重试 / 网络错误 / 403 / 部分无净值与脚注、不重排 / 超长 title / userId 变更 / 过期响应丢弃 |
| `api.spec.ts` | 看板相对路径与 encodeURIComponent、非 OK 响应、403/500/网络/超时归一、默认值、baseURL；事件路径、成功回执归一、409 冲突错误体、非 OK 回执 |
| `eventsUtils.spec.ts` | 三类事件校验边界、eventTime 生成、eventId 唯一性、JSON 解析、5 类场景顺序与 eventTime 关系 |
| `simulator.spec.ts` | 默认表单与自动 meta、订单状态提交、校验拦截、重发幂等、409 展示、份额/净值字段隔离、JSON 模式与非法 JSON 回退、场景编排、清空记录 |
| `router.spec.ts` | 根重定向、userId 路由、测试环境不注册 `/simulator`、未知路径回退 |
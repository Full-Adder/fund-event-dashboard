# 基金事件看板（Fund Event Dashboard）

面向基金投资人的实时看板：展示**最近订单状态**、**各产品持仓（份额 × 最新净值）**与**合计持仓金额**。系统接收上游的订单状态变化、份额变动、基金净值三类事件，经异步处理生成读模型；对乱序、重复、延迟到达的事件保持最终一致，不出现负份额、状态误跳或旧净值覆盖新值。

> 本期（按需求 C-05）**不做鉴权**，上线前需由网关完成登录态、限流与 `userId` 归属校验；详见[已知限制与后续](#已知限制与后续)。

> **延伸阅读**：[架构设计与流程图](docs/架构设计与流程图.md)（整体架构、数据模型、数据流、读写流程、状态机、部署拓扑） · [面试题与参考答案](docs/面试题与参考答案.md)（围绕本项目的完整面试题） · [交付测试报告](docs/交付测试报告.md)（实测结果、覆盖率与未验证项）

## 界面预览

<p align="center">
  <img src="docs/screenshots/e2e-dashboard-light.png" alt="看板 · 日间模式" width="49%" />
  <img src="docs/screenshots/e2e-dashboard-dark.png" alt="看板 · 夜晚模式" width="49%" />
</p>
<p align="center">
  <img src="docs/screenshots/e2e-dashboard-mobile-dark.png" alt="看板 · 移动端夜晚模式" width="24%" />
</p>

> 以上截图由 `scripts/verify/e2e-dashboard.mjs` 在真实前后端（Vite 5173 + 后端 8080）上用 Playwright + Chrome 自动生成；模拟页截图见 [docs/screenshots/e2e-simulator.png](docs/screenshots/e2e-simulator.png)。

## 核心能力

- **事件接入与幂等**：三个接入接口（订单状态 / 份额变动 / 净值）；`eventId` 全局唯一，重复同报文返回 HTTP 200 `duplicate=true`，同 `eventId` 不同报文返回 HTTP 409 `EVENT_ID_CONFLICT`；参数非法返回 400 `INVALID_PARAM` / `UNSUPPORTED_VALUE`。
- **事务 Outbox + 异步处理**：接入在同一事务写 `event_logs` 与 `event_outbox_messages`，Outbox Relay 至少一次投递；`local` 模式进程内调度，Kafka 模式经 `fund.order-status.v1` / `fund.share-change.v1` / `fund.nav.v1` 投递。
- **确定性重放**：worker 按业务 key 分区串行、短等待窗口（默认 500ms）后，从 `event_logs` 按 `(event_time, event_id)` 全量重放并覆盖读模型；乱序/迟到/重复自然收敛。
- **看板查询**：Redis 用户快照缓存（TTL 默认 60s）+ 延迟双删，缓存异常回源 MySQL；持仓金额读时按 `份额 × 最新净值` 计算，缺失净值的持仓不计入合计；最近 5 笔订单按状态生效时间倒序。
- **运维能力**：Actuator 健康检查与 Prometheus 指标、内部一致性对账与自动重放修复、事件明细保留清理（默认 180 天）、份额挂起/状态等待阈值监控告警。
- **模拟与验证工具**：`scripts/simulator` 场景模拟、`scripts/verify/smoke.sh` 冒烟、`scripts/loadtest` k6 压测脚本、前端 `/simulator` 模拟页（仅测试构建）。
- **多角色部署**：同一代码库/镜像通过 Spring Profile 激活 `local`（本地单进程）、`ingest`、`worker`、`query` 四种运行角色。

## 架构概览

完整设计见 [docs/design/02.整体架构设计.md](docs/design/02.整体架构设计.md)（另见 [01 功能模块梳理](docs/design/01.功能模块梳理.md)、[03 数据库设计](docs/design/03.数据库设计.md)、[04 API 接口设计](docs/design/04.API接口设计.md)、[05 设计方案评审结果](docs/design/05.设计方案评审结果.md)）。

> 更直观的 Mermaid 架构图、数据流图、读写时序图、状态机与部署拓扑见 **[架构设计与流程图](docs/架构设计与流程图.md)**。

```text
上游（订单系统 / 估值 / 行情）
        │  POST /api/v1/events/{order-status|share-change|nav}
        ▼
Nginx（/api/v1/events/ → ingest 组，/api/v1/dashboard/ → query 组）
        │
        ▼
ingest（校验、幂等、同事务写 event_logs + event_outbox_messages）
        │ Outbox Relay（轮询 PENDING）                    local：进程内调度
        ▼                                                  Kafka：按类型 topic 投递
Kafka topic（fund.order-status.v1 / share-change.v1 / nav.v1）
        │ 消费组 fund-worker
        ▼
worker（键级等待窗口 → 从 event_logs 按 (event_time, event_id) 全量重放）
        │ 写读模型 + 失效缓存
        ▼
MySQL（orders / holdings / product_navs / user_dashboards）+ Redis（用户快照、最新净值缓存）
        ▲
        │ 读：Redis → 回源 MySQL → 读时计算持仓金额
query（GET /api/v1/dashboard/{userId}/getKanBan） → Nginx → 浏览器（Vue 3 前端）
```

**写路径**：接入请求先落 MySQL 事件明细 + Outbox 并立即回执；投递与读模型刷新异步进行，成功回执不代表看板立即可见（正常约 0.5–1s 级，需结合缓存失效与回源）。

**读路径**：`query` 读 Redis 用户快照与最新净值缓存；未命中或 Redis 异常时回源 MySQL 读模型；持仓金额 = `shares × nav`（保留 2 位小数），无净值的产品不计入合计。

### 运行角色

| 角色 | Spring Profile | 模块/职责 | 端口（示例） | 依赖 |
|---|---|---|---|---|
| 本地单进程 | `local` | 全部模块，`fund.transport=local` 进程内传输 | 8080 | MySQL、Redis（Kafka 非必需） |
| 接入 | `ingest` | 事件接入接口、校验、幂等、写事件与 Outbox；不消费、不跑定时任务；`fund.transport=kafka` | 8081 | MySQL、Kafka（业务不依赖 Redis） |
| 处理 | `worker` | Outbox Relay、Kafka 消费、读模型刷新、对账/监控/清理定时任务；不对外暴露业务 HTTP；`fund.transport=kafka` | 8083（仅内网探针） | MySQL、Redis、Kafka |
| 查询 | `query` | 看板查询接口；只读 MySQL/Redis，不消费 Kafka、不写业务数据 | 8082 | MySQL、Redis |

Kafka 模式也可用 `local` Profile 单进程演示（`--fund.transport=kafka`），见[Kafka 模式](#kafka-模式)。

> **角色隔离（2026-12-28 已修复并核查）**：`EventIngestionController` 限定 `local`+`ingest`，`DashboardController` 限定 `local`+`query`；`KafkaEventConsumer`、`KafkaMessagingConfig`、`ProcessingService`、`LocalEventTransport`、`OutboxRelay`、`MaintenanceScheduler` 均限定 `@Profile({"local", "worker"})`。因此 `ingest` Profile 只保留接入与 Kafka 生产者配置，不创建消费者与处理调度，也不会加入 `fund-worker` 消费组；消费与读模型刷新只在 `worker`（或 `local` 单进程）运行。该结论来自代码静态核查，多角色 Kafka 部署仍需在目标环境验证。

## 技术栈

| 层次 | 选型 |
|---|---|
| 后端 | Java 21、Spring Boot 3.5.6、MyBatis-Plus 3.5.12、Flyway、Spring Data Redis、spring-kafka、Actuator + Micrometer（Prometheus） |
| 存储/消息 | MySQL 8（开发镜像 `mysql:8.4`）、Redis 7、Kafka 3.9（KRaft 单节点用于本地开发；生产 3 brokers） |
| 前端 | Vue 3.5 + Vite 8 + TypeScript + vue-router + axios；Vitest + @vue/test-utils（jsdom） |
| 基础设施（示例配置） | Docker Compose（MySQL/Redis/Kafka/Prometheus/Alertmanager/Grafana）、Nginx、k6 压测脚本 |
| 脚本 | Bash 3.2 兼容（macOS 自带）、curl、python3（JSON 解析与时间生成）；jq 可选 |

## 目录结构

```text
事件流转平台/
├── AGENTS.md                         # 项目开发规则入口（详见 docs/rules/）
├── README.md
├── backend/                          # Java 后端（同一代码库，多运行角色）
│   ├── pom.xml
│   ├── src/main/java/com/fund/dashboard/   # ingest/stream/position/orderstatus/nav/dashboard/reconcile/monitor/statusconfig/common/config
│   ├── src/main/resources/           # application*.yml、logback-spring.xml、db/migration/V1__init.sql
│   ├── src/test/java/                # 单元测试 + 集成测试
│   └── target/                       # 构建产物（fund-dashboard-backend-1.0.0.jar）
├── frontend/                         # Vue 3 + Vite + TypeScript
│   ├── src/pages/DashboardPage.vue、SimulatorPage.vue 等
│   ├── tests/                        # Vitest 测试
│   ├── .env.development / .env.production  # 模拟页开关（测试开、生产关）
│   └── dist/                         # 生产构建产物（Nginx 静态资源）
├── infra/
│   ├── docker-compose.yml            # MySQL / Redis / Kafka / Prometheus / Alertmanager / Grafana
│   ├── .env.example                  # Compose 环境变量占位（复制为 infra/.env，已 gitignore）
│   ├── docker/backend.Dockerfile、frontend.Dockerfile
│   ├── nginx/nginx.conf              # 反代 + 静态资源 + SPA 回退 + /actuator 内网限制
│   ├── kafka/create-topics.sh、README.md
│   ├── prometheus/prometheus.yml、alerts.yml
│   ├── alertmanager/alertmanager.yml
│   └── grafana/provisioning/、dashboards/
├── scripts/
│   ├── simulator/simulate.sh、README.md     # 上游事件场景模拟
│   ├── verify/run-backend-tests.sh、smoke.sh、e2e-dashboard.mjs # 后端测试、冒烟、浏览器 E2E
│   ├── loadtest/read.js、write.js、README.md # k6 压测
│   └── sql/schema.sql                # 与 Flyway V1__init.sql 同源的建表脚本
├── docs/
│   ├── 基金事件看板-需求文档.md
│   ├── design/                       # 01–05 设计文档
│   ├── 架构设计与流程图.md            # Mermaid：架构 / 数据流 / 读写流程 / 状态机 / 部署
│   ├── 面试题与参考答案.md            # 围绕本项目的面试题与答案
│   ├── 交付测试报告.md                # 测试结果、覆盖率、未验证项、复现命令
│   ├── screenshots/                  # 浏览器 E2E 截图
│   ├── ops/                          # 部署与上线检查清单、故障处置
│   └── rules/                        # 阶段/领域规则
├── prototype/                        # 已确认原型
└── .local/                           # 本机环境文件（gitignored）：env.sh、logs/、mysql-data/、redis-data/、run/
```

## 本地快速开始

### 1. 前置条件

- JDK 21、Maven 3.9+（构建后端）；Node.js 22+（前端 Vite 8，建议用当前 LTS）；
- MySQL 8 与 Redis 7：可用本机已安装实例，或用 `infra/docker-compose.yml` 启动（需要 Docker daemon；**本交付环境未实际运行 Compose**，见[已知限制](#已知限制与后续)）；
- 运行脚本需要 `curl` 与 `python3`（macOS 自带 bash 3.2 即可）。

### 2. 准备 MySQL / Redis

**方式 A：使用 Docker Compose（推荐有 Docker 的环境）**

```bash
cp infra/.env.example infra/.env      # 修改其中的占位密码（仅本地开发；infra/.env 已被忽略，勿提交）
# 若本机已有 MySQL 3306 / Redis 6379 在运行，先在 infra/.env 改 MYSQL_PORT / REDIS_PORT（或停用本机实例）
docker compose --env-file infra/.env -f infra/docker-compose.yml up -d
docker compose --env-file infra/.env -f infra/docker-compose.yml ps
```

Compose 创建的数据库为 `fund_dashboard`（库名、用户、密码由 `infra/.env` 控制），表结构由后端启动时 Flyway 自动迁移；Kafka 的 3 个 topic 由一次性 `kafka-init` 容器调用 `infra/kafka/create-topics.sh` 创建。更多见 [Compose 与可观测组件](#docker-compose-与可观测组件)。

**方式 B：使用本机 MySQL / Redis**

先创建数据库（表由 Flyway 启动时自动创建；也可参考 `scripts/sql/schema.sql` 手工建表）：

```sql
CREATE DATABASE IF NOT EXISTS fund_dashboard CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

本交付环境已经准备好本机 MySQL（`127.0.0.1:3306`，库 `fund_dashboard`）与 Redis（`127.0.0.1:6379`），连接信息与 JDK 路径在 `.local/env.sh`（该文件被 gitignore，**不要提交或把密码写入仓库**）：

```bash
source .local/env.sh    # 提供 SPRING_DATASOURCE_*、SPRING_DATA_REDIS_*、JAVA_HOME 等
```

若没有 `.local/env.sh`，可按下方模板自行导出（密码替换为实际值）：

```bash
export SPRING_PROFILES_ACTIVE=local
export FUND_TRANSPORT=local
export SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:3306/fund_dashboard?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true'
export SPRING_DATASOURCE_USERNAME=fund
export SPRING_DATASOURCE_PASSWORD='<你的数据库密码>'
export SPRING_DATA_REDIS_HOST=127.0.0.1
export SPRING_DATA_REDIS_PORT=6379
export JAVA_HOME='<JDK 21 路径>'
```

### 3. 启动后端（local 单进程）

已构建的 jar 位于 `backend/target/fund-dashboard-backend-1.0.0.jar`；修改代码后重新构建：`cd backend && mvn -DskipTests package`。

```bash
source .local/env.sh
"$JAVA_HOME/bin/java" -jar backend/target/fund-dashboard-backend-1.0.0.jar --spring.profiles.active=local
```

启动后（首次启动需等 Flyway 迁移与 Spring 初始化，约 30s 级）：

```bash
curl -sS http://127.0.0.1:8080/actuator/health   # => {"status":"UP",...}
curl -sS http://127.0.0.1:8080/actuator/prometheus | head   # Prometheus 指标（仅内网）
```

`local` Profile 为全部模块单进程、`fund.transport=local`（进程内调度，无需 Kafka）。

### 4. 启动前端（开发模式）

```bash
cd frontend
npm install
npm run dev
```

- 开发服务器默认 `http://localhost:5173`（以终端输出为准），`/api` 通过 Vite 代理到 `http://localhost:8080`（见 `frontend/vite.config.ts`）。
- 页面路由：`/dashboard/:userId`；`/` 会重定向到默认用户 `/dashboard/u_10001`（见 `frontend/src/constants.ts`）；`/simulator` 仅当 `VITE_ENABLE_SIMULATOR=true` 时注册（`.env.development` 开启、`.env.production` 关闭）。
- 访问示例：`http://localhost:5173/dashboard/u_10001`。**本次交付的本地库中 `u_10001` 已有一组演示数据**（模拟页生成：订单 `ord-buy-my63hymfrr2x` 状态「买入确认」、产品 `F000001`、100.00 份、净值 1.2345、持仓金额 ¥123.45），打开首页即可看到完整看板。`demo_u1` 等未发送过事件的用户会显示空看板，这是正常状态；本地开发库若被重置，`u_10001` 也会变空，用下一步的模拟器发送事件或点前端 `/simulator` 的「正常买入流程」即可重新生成（模拟页默认 `userId=u_10001`）。

### 5. 用脚本发送模拟事件

```bash
# 正常买入流程（4 条状态 + 份额买入 + 净值）并轮询看板断言
bash scripts/simulator/simulate.sh normal-buy

# 一次跑完所有场景：normal-buy / duplicate / out-of-order-sell / status-gap / old-nav
bash scripts/simulator/simulate.sh all

# 冒烟测试（健康检查 + 一组唯一事件 + 幂等校验 + 轮询看板断言）
bash scripts/verify/smoke.sh
```

脚本每次使用新的唯一 `userId`/`productCode`/`orderId`/`eventId`，只新增自己的测试数据，不删除/不改动已有用户；`BASE_URL` 默认 `http://127.0.0.1:8080`。场景说明见 [scripts/simulator/README.md](scripts/simulator/README.md)。

### 6. 直接调用接口（curl 示例）

```bash
BASE=http://127.0.0.1:8080
# 订单状态事件（eventTime 必须为带时区偏移的 ISO-8601；金额/份额/净值为十进制字符串）
curl -sS -X POST "$BASE/api/v1/events/order-status" -H 'Content-Type: application/json' -d '{
  "eventId":"evt-demo-0001","eventTime":"2026-12-28T10:15:30.250+08:00","userId":"u_demo","orderId":"ord-demo-1",
  "orderType":"BUY","productCode":"F000001","orderAmount":"25000.00","toStatus":"PURCHASE"}'
# 份额变动（direction=BUY|SELL，shares 始终为正）
curl -sS -X POST "$BASE/api/v1/events/share-change" -H 'Content-Type: application/json' -d '{
  "eventId":"evt-demo-0002","eventTime":"2026-12-28T10:15:31.250+08:00","userId":"u_demo","orderId":"ord-demo-1",
  "productCode":"F000001","direction":"BUY","shares":"100.00"}'
# 净值事件
curl -sS -X POST "$BASE/api/v1/events/nav" -H 'Content-Type: application/json' -d '{
  "eventId":"evt-demo-0003","eventTime":"2026-12-28T15:00:00.000+08:00","productCode":"F000001","nav":"1.2345"}'
# 看板查询（等待约 1s 异步处理后再查）
curl -sS "$BASE/api/v1/dashboard/u_demo/getKanBan"
```

事件字段/校验规则（标识 1–64 位 `[A-Za-z0-9_.:-]`、`toStatus` 大写状态码、`eventTime` 带时区、金额≤2 位小数、净值≤4 位小数等）与错误码以 [docs/design/04.API接口设计.md](docs/design/04.API接口设计.md) 为准。

## Kafka 模式

### 1. 启动依赖（Docker Compose）

```bash
cp infra/.env.example infra/.env    # 修改占位密码；确认 MYSQL_PORT/REDIS_PORT 不与本机实例冲突
docker compose --env-file infra/.env -f infra/docker-compose.yml up -d
# 查看初始化与健康状态（kafka-init 成功后退出为正常）
docker compose --env-file infra/.env -f infra/docker-compose.yml ps
docker compose --env-file infra/.env -f infra/docker-compose.yml logs kafka-init
```

- Kafka 为 `apache/kafka:3.9.0` KRaft 单节点，宿主机地址 `localhost:9092`；关闭自动建 topic，由 `kafka-init` 调用 [infra/kafka/create-topics.sh](infra/kafka/create-topics.sh) 创建：`fund.order-status.v1`（12 分区）、`fund.share-change.v1`（12 分区）、`fund.nav.v1`（6 分区），单节点开发 RF=1、`min.insync.replicas=1`、保留 7 天。生产请按 [infra/kafka/README.md](infra/kafka/README.md) 使用 RF=3、`min.insync.replicas=2`。
- 若不用 Compose，可在本机 Kafka 上执行：`KAFKA_MODE=local KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:9092 bash infra/kafka/create-topics.sh`；宿主机执行脚本时默认会优先本地 `kafka-topics.sh`，否则 `docker compose exec kafka`。
- 后端连接 Kafka 的环境变量：`FUND_KAFKA_BOOTSTRAP_SERVERS`（默认 `127.0.0.1:9092`）、`FUND_KAFKA_TOPIC_ORDER_STATUS` / `FUND_KAFKA_TOPIC_SHARE_CHANGE` / `FUND_KAFKA_TOPIC_NAV`、`FUND_KAFKA_GROUP`（默认 `fund-worker`）。

### 2. 本地单进程 + Kafka 传输

```bash
source .local/env.sh
"$JAVA_HOME/bin/java" -jar backend/target/fund-dashboard-backend-1.0.0.jar \
  --spring.profiles.active=local --fund.transport=kafka
```

命令行参数 `--fund.transport=kafka` 优先于 `.local/env.sh` 中的 `FUND_TRANSPORT=local`；也可用 `FUND_TRANSPORT=kafka`。`local` Profile 同时具备接入与消费/处理能力，适合单机联调 Kafka 链路。

### 3. 生产三角色（同一 jar）

```bash
source .local/env.sh    # 或按环境注入 SPRING_DATASOURCE_*、SPRING_DATA_REDIS_*、FUND_KAFKA_BOOTSTRAP_SERVERS 等
JAR=backend/target/fund-dashboard-backend-1.0.0.jar
# ingest：只接入，application-ingest.yml 已设 fund.transport=kafka
"$JAVA_HOME/bin/java" -jar "$JAR" --spring.profiles.active=ingest --server.port=8081
# query：只查询
"$JAVA_HOME/bin/java" -jar "$JAR" --spring.profiles.active=query --server.port=8082
# worker：消费、处理、对账、清理；application-worker.yml 已设 fund.transport=kafka
"$JAVA_HOME/bin/java" -jar "$JAR" --spring.profiles.active=worker --server.port=8083
```

- 三个角色可各自多实例部署（ingest/query 无状态；worker 实例数按分区与消费能力评估）；worker 不对外暴露业务 HTTP，仅内网健康检查/指标。
- 角色隔离：消费者与 `ProcessingService` 仅在 `local`/`worker` 装配，`ingest` 只接入不消费；多角色 Kafka 部署未在本次环境实跑，上线前需在预发验证。
- `application-query.yml` 将 `fund.transport` 设为 `local`（query 不参与传输）；`application-ingest.yml`、`application-worker.yml` 设为 `kafka`。

### 4. Nginx 路由

参考配置 [infra/nginx/nginx.conf](infra/nginx/nginx.conf)：

| 路径 | 转发目标 | 说明 |
|---|---|---|
| `/api/v1/events/` | `upstream backend_ingest`（示例 `127.0.0.1:8081`） | 事件接入 → ingest 实例组（可追加多实例） |
| `/api/v1/dashboard/` | `upstream backend_query`（示例 `127.0.0.1:8082`） | 看板查询 → query 实例组 |
| `/actuator` | `upstream backend_ops`（示例指向 query） | `allow 127.0.0.1` / `::1` + `deny all`，仅内网/白名单 |
| `/`、静态资源 | `frontend/dist` 静态目录 | SPA fallback `try_files $uri $uri/ /index.html`；`/assets/` 长缓存；`index.html` 不缓存；`/simulator` 仅测试构建 |

同时配置了 `client_max_body_size 64k`、gzip、代理连接/读超时、`X-Request-Id $request_id` 透传（后端写入 traceId 并返回 `X-Trace-Id`）。

- 生产静态资源：`cd frontend && npm run build` 生成 `frontend/dist`（不包含模拟器页），部署到 Nginx root（默认 `/usr/share/nginx/html`）。
- **本地单进程（8080）**：无需按角色拆分，把 upstream 都指向 `127.0.0.1:8080` 即可（nginx.conf 末尾有本地反代注释示例）；或开发期直接用 Vite 代理。
- 若 Nginx 运行在容器中，upstream 的 `127.0.0.1` 需改为 `host.docker.internal` 或容器网络服务名。
- 本次交付环境**未安装 nginx**，未执行 `nginx -t`；配置文件已做括号/分号结构检查，上线前请在目标环境执行 `nginx -t` 验证。

## Docker Compose 与可观测组件

`infra/docker-compose.yml` 提供：

| 服务 | 镜像 | 端口（默认绑定 127.0.0.1） | 说明 |
|---|---|---|---|
| `mysql` | `mysql:8.4` | 3306 | 库 `fund_dashboard`、用户 `fund`（密码取 `FUND_DB_PASSWORD`）；`utf8mb4` / `+08:00` |
| `redis` | `redis:7-alpine` | 6379 | AOF 持久化 |
| `kafka` | `apache/kafka:3.9.0` | 9092 | KRaft 单节点；禁用自动建 topic；健康检查通过后由 `kafka-init` 建 topic |
| `kafka-init` | `apache/kafka:3.9.0` | — | 一次性运行 `infra/kafka/create-topics.sh` |
| `prometheus` | `prom/prometheus:v3.5.0` | 9090 | 抓取 `host.docker.internal:8080/actuator/prometheus`（可在 `infra/prometheus/prometheus.yml` 改 targets）；加载 `alerts.yml` |
| `alertmanager` | `prom/alertmanager:v0.28.1` | 9093 | 路由规则；默认占位 webhook（需替换为真实接收器） |
| `grafana` | `grafana/grafana:11.6.0` | 3000 | 自动配置 Prometheus 数据源与基础仪表盘 |

必需环境变量：`MYSQL_ROOT_PASSWORD`、`FUND_DB_PASSWORD`、`GRAFANA_ADMIN_PASSWORD`（未设置时 `docker compose` 会给出中文强提示并拒绝启动）；其它端口/分区/topic 参数见 [infra/.env.example](infra/.env.example)。数据卷：`mysql-data`、`redis-data`、`kafka-data`、`prometheus-data`、`alertmanager-data`、`grafana-data`；网络：`fund-net`。

访问（Compose 启动后，仅本机）：Prometheus `http://127.0.0.1:9090`、Alertmanager `http://127.0.0.1:9093`、Grafana `http://127.0.0.1:3000`（用户 `GRAFANA_ADMIN_USER`，密码 `GRAFANA_ADMIN_PASSWORD`）。

**告警规则（`infra/prometheus/alerts.yml`，阈值均为示例）**：

| 告警 | 表达式摘要 | 严重级别 |
|---|---|---|
| `BackendDown` | `up{job="fund-backend"} == 0` 持续 1m | critical |
| `BackendHttp5xxRateHigh` | 5xx 响应占比 > 1% 持续 5m | warning |
| `DashboardReadLatencyHigh` | 看板查询**平均**耗时 > 50ms 持续 5m | warning |
| `IngestEventIdConflict` | `fund_ingest_events_total{result="conflict"}` 5m 增量 > 0 持续 1m | warning |
| `ProcessingRefreshErrors` | `fund_processing_refresh_total{result="error"}` 5m 增量 > 0 持续 2m | warning |

> 指标说明：后端 `http_server_requests_seconds` 为 **summary** 类型（`_count`/`_sum`/`_max`，无 `_bucket`），因此延迟告警按平均耗时计算，并非 P99；如需 P99 直方图，需要开启 `management.metrics.distribution.percentiles-histogram.http.server.requests=true` 并改用 `histogram_quantile`（详见[部署与上线检查清单](docs/ops/部署与上线检查清单.md)）。Alertmanager 默认接收器为占位 webhook `http://host.docker.internal:5001/fund-alerts`，仓库不包含该服务，需替换为真实告警网关或启用邮件示例（密钥不入库）。

**Docker 镜像构建（多阶段；构建上下文为仓库根目录）**：

```bash
docker build -f infra/docker/backend.Dockerfile  -t fund-backend:local .
docker build -f infra/docker/frontend.Dockerfile -t fund-frontend:local .
```

后端镜像用 `maven:3.9-eclipse-temurin-21` 构建 + `eclipse-temurin:21-jre` 运行（非 root 数字 UID 10001，`SPRING_PROFILES_ACTIVE` 可切换角色）；前端镜像用 `node:22-alpine` 构建（`npm run build`，`.env.production` 不含模拟器）+ `nginx:1.27-alpine` 提供 `frontend/dist`，并拷贝 `infra/nginx/nginx.conf`（upstream 指向 `127.0.0.1` 时适合同机/同 Pod；独立容器部署请挂载修改后的 conf）。**本次环境 Docker daemon 未运行，两个镜像均未实际构建/运行**。

## 配置项

后端配置见 `backend/src/main/resources/application*.yml`；下表为常用环境变量：

| 变量 | 默认 | 说明 |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | 启动参数/环境指定（`local`/`ingest`/`worker`/`query`） | 运行角色 |
| `SERVER_PORT` | `8080` | 监听端口 |
| `FUND_TRANSPORT` | `local`（ingest/worker profile 覆盖为 `kafka`） | `local` 进程内 / `kafka` |
| `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | 本地 JDBC URL / `fund` / 空 | MySQL 连接（密码必须外部注入） |
| `SPRING_DATA_REDIS_HOST` / `SPRING_DATA_REDIS_PORT` | `127.0.0.1` / `6379` | Redis |
| `FUND_KAFKA_BOOTSTRAP_SERVERS` | `127.0.0.1:9092` | Kafka bootstrap |
| `FUND_KAFKA_TOPIC_ORDER_STATUS` / `FUND_KAFKA_TOPIC_SHARE_CHANGE` / `FUND_KAFKA_TOPIC_NAV` | `fund.order-status.v1` / `fund.share-change.v1` / `fund.nav.v1` | topic 名 |
| `FUND_KAFKA_GROUP` | `fund-worker` | 消费组 |
| `FUND_WAIT_WINDOW_MS` | `500` | 键级等待窗口（毫秒） |
| `FUND_PROCESSING_STRIPES` | `4` | 处理条带数 |
| `FUND_OUTBOX_POLL_MS` | `100` | Outbox Relay 轮询间隔（毫秒） |
| `FUND_CACHE_TTL_SECONDS` | `60` | 用户看板快照缓存 TTL（秒） |
| `FUND_DELAYED_DOUBLE_DELETE_MS` | `500` | 缓存延迟双删（毫秒） |
| `FUND_RECONCILE_INTERVAL_MS` / `FUND_RECONCILE_INITIAL_DELAY_MS` | `300000` / `60000` | 对账周期 / 首次延迟 |
| `FUND_MONITOR_INTERVAL_MS` / `FUND_MONITOR_INITIAL_DELAY_MS` | `60000` / `30000` | 阈值监控周期 / 首次延迟 |
| `FUND_RETENTION_INTERVAL_MS` / `FUND_RETENTION_INITIAL_DELAY_MS` | `3600000` / `600000` | 事件保留清理周期 / 首次延迟 |

其它（`fund.processing.*`、`fund.outbox.*`、`fund.cache.*` 等）与 `sys_configs` 配置项（`event_retention_days=180`、`pending_threshold_seconds=300`、`status_wait_threshold_seconds=300`）见 `application.yml` 与 `scripts/sql/schema.sql`。Compose 侧环境变量见 [infra/.env.example](infra/.env.example)。

## 测试与验证

### 已验证 / 已知结果

| 项目 | 命令 | 结果 |
|---|---|---|
| 后端测试 | `bash scripts/verify/run-backend-tests.sh`（需要 MySQL 测试库，默认 `fund_dashboard_test`，可用 `FUND_TEST_DB_URL` 覆盖） | 本次交付环境实测 **24 项通过（14 单元 + 10 集成），0 失败 / 0 跳过**；JaCoCo 行覆盖 87.4%、分支 70.7%、指令 88.9%、方法 94.8%（`mvn test` 生成 `backend/target/site/jacoco/index.html`） |
| 前端测试与构建 | `cd frontend && npm run test:run && npm run typecheck && npm run build` | 本次交付环境实测 **9 个测试文件 / 92 个用例通过**；`vue-tsc` 通过；生产构建通过（JS 170.20 kB / gzip 63.29 kB，产物不含模拟页） |
| 冒烟测试 | `bash scripts/verify/smoke.sh` | 本次交付环境实测 **通过：43 项断言 0 失败**（用户 `smoke_u_1798390490_ecc6`，对 `http://127.0.0.1:8080` local 模式） |
| 模拟器（全部场景） | `bash scripts/simulator/simulate.sh all` | 本次交付环境实测 **通过：87 项断言 0 失败，退出码 0**（`RUN_TAG=1798390496_74ab`），详见 [scripts/simulator/README.md](scripts/simulator/README.md) |
| 浏览器 E2E | `node scripts/verify/e2e-dashboard.mjs`（需 Playwright + 本机 Chrome；前后端已启动） | 本次交付环境实测 **通过**：看板渲染、主题切换与 localStorage、1280 与 390 视口无横向溢出、无控制台错误（用户 `e2e_u_my63gz98`）；截图见 `docs/screenshots/` |
| 模拟页实点 | 浏览器打开 `http://127.0.0.1:5173/simulator` 点击「正常买入流程」 | 本次交付环境实测 **通过**：6 个事件 HTTP 200、日志 6 条均成功，`/dashboard/u_10001` 显示 `BUY_CONFIRMED / 100.00 份 / 1.2345 / ¥123.45`；截图 `docs/screenshots/e2e-simulator.png` |
| Kafka 传输 | 本机单节点 Kafka 3.9.0 KRaft + `local` Profile `--fund.transport=kafka`（8081，独立库 `fund_dashboard_kafka`） | 单进程形式实测 **通过**：事件 200、Outbox 全部 `SENT`、消费组 `fund-worker` 分区已分配并前进、看板最终正确；ingest/worker/query 多角色部署未实跑 |
| k6 压测 | 见 [scripts/loadtest/README.md](scripts/loadtest/README.md) | **未运行**（本机未安装 k6）；仅 Node 语法检查通过 |
| Docker Compose / 镜像 | 见 [infra/docker-compose.yml](infra/docker-compose.yml)、`infra/docker/*.Dockerfile` | **未实际启动/构建**（Docker daemon 未运行）；仅 `docker compose config` 静态校验通过（需提供 `.env` 变量） |
| Nginx | 见 [infra/nginx/nginx.conf](infra/nginx/nginx.conf) | **未执行 `nginx -t`**（本机无 nginx）；仅括号/分号结构检查 |

本次实测时间：2026-12-28（Asia/Shanghai）；冒烟 / 模拟器 / 浏览器 E2E 针对 `local` Profile、`fund.transport=local`、本机 MySQL 8.4 + Redis 8.10；Kafka 传输另以 `local` 单进程 + `--fund.transport=kafka` 独立验证（见上表）。实测只针对当时运行的本地后端；`demo_u1` 等已有数据未被脚本修改。详细结果、覆盖率与未验证项见 [docs/交付测试报告.md](docs/交付测试报告.md)。

### 脚本说明

- 冒烟：健康检查（失败即退出 1）→ 发送唯一事件（4 条状态 + 份额 + 净值）→ 重复事件幂等校验 → 轮询看板并逐字段断言（状态、份额、净值、持仓金额、合计）；最后打印 GET URL 与完整 JSON。
- 模拟器：见 [scripts/simulator/README.md](scripts/simulator/README.md)（五个场景及输出说明）。
- 压测：见 [scripts/loadtest/README.md](scripts/loadtest/README.md)（读 5 万 QPS / 写 5000 TPS 基线需要分布式压测与已扩容环境；本地示例不代表基线达标）。

## 运维要点

- **健康检查**：`GET /actuator/health`（含 `liveness`/`readiness` probes）；Nginx/网关内网探针使用；`/actuator/prometheus` 指标仅内网/Prometheus 访问，Nginx 示例对 `/actuator` 仅放行本机并 `deny all`。
- **指标**：`fund_ingest_events_total{type,result}`（accepted/duplicate/conflict）、`fund_processing_refresh_total{type,result}`（ok/error）、`http_server_requests_seconds_{count,sum,max}`、`jvm_*`、`hikaricp_*`、`process_*`、`up`。
- **告警**：`infra/prometheus/alerts.yml` + `infra/alertmanager/alertmanager.yml`；阈值需按压测/线上基线校准；`/actuator` 指标为 summary，延迟告警用平均耗时。
- **对账**：`worker`/`local` 定时任务（默认每 5 分钟，首次延迟 60s）按 `event_logs` 重算读模型并比对，差异写 `reconciliation_diffs` 后按事件重放修复并告警；本期仅内部一致性审计，**上游对账数据源与回补接口待 C-01**。
- **事件保留**：`sys_configs.event_retention_days` 默认 180 天；清理任务（默认每小时，首次延迟 10 分钟）分批删除过期 `event_logs` 与已发送（SENT）的过期 Outbox；**PENDING Outbox 不会被清理**；删除前请确认重放/审计需求。
- **Outbox 重试**：失败按指数退避（基准 500ms，上限 30s）重试；`fund.outbox.max-retries=30` 达到后仅记录 ERROR 日志，消息仍为 PENDING 并继续重试（无自动 DLQ/丢弃），需要监控与人工介入 Kafka/topic。
- **阈值监控**：份额卖出挂起或订单状态等待超过阈值（默认 300s，`sys_configs` 可配）时输出 `ALERT ...` 日志，可结合日志告警；详情与处置见 [docs/ops/故障处置.md](docs/ops/故障处置.md)。
- **部署上线**：按 [docs/ops/部署与上线检查清单.md](docs/ops/部署与上线检查清单.md) 逐项确认（角色、Kafka、网关、鉴权、指标、压测、回滚与演练）。

## 常见问题（FAQ）

**Q：打开 `/` 后看到的是空看板？**
A：`/` 会重定向到 `/dashboard/u_10001`。本地库被重置后该用户可能没有数据；用 `bash scripts/simulator/simulate.sh normal-buy` 或前端 `/simulator` 页面的「正常买入流程」发一组事件（默认 `userId=u_10001`），约 1 秒后刷新即可看到订单、持仓与合计金额。

**Q：事件接入返回 HTTP 200，但看板没有立刻变化？**
A：接入成功只代表事件已落库（`event_logs` + Outbox）并回执，读模型是异步刷新的，正常情况下 0.5–1 秒可见；刚启动 Kafka 模式时首次消费组 rebalance 约需 20 秒，期间看板尚未更新。

**Q：乱序、重复、延迟或缺失事件会不会导致数据错误？**
A：不会出现负份额、旧净值覆盖新值或状态误跳：份额与订单均按 `(eventTime, eventId)` 排序做确定性重放，卖出份额不足先挂起、状态缺口进入等待；重复事件被 `eventId` 幂等吸收；缺失事件到达后按 key 重放自动收敛。上游对账/自动回补（C-01）不在本期范围。

**Q：生产上线前还需要做什么？**
A：按 [部署与上线检查清单](docs/ops/部署与上线检查清单.md) 补验 Docker Compose / Nginx / k6 压测与多角色部署，接入网关鉴权与 `userId` 归属校验（C-05），并确认容灾目标（A-05）。当前实测范围见 [交付测试报告](docs/交付测试报告.md) §5。

**Q：为什么仓库里没有 `.local/`、`node_modules/`、`target/`？**
A：这些是本地环境、依赖与构建产物，已在 `.gitignore` 中排除；`.local/env.sh` 含本机数据库凭据，不随仓库分发。按[本地快速开始](#本地快速开始)自行准备环境即可。

## 开发过程（devflow + DSH）

本项目按 `devflow` 阶段门禁流程推进，每个阶段有对应规则与产出，并通过门禁校验后才进入下一阶段：

`需求分析 → 原型 → 功能模块梳理 → 技术选型与整体架构 → 数据库设计 → API 设计 → 整体评审与定稿 → 开发实现与测试`

- 阶段规则与约束见 [AGENTS.md](AGENTS.md)、[docs/rules/](docs/rules/)；各阶段产出见 [docs/design/](docs/design/)。
- 开发阶段由 DSH（DeepSeek Harness）驱动：前端、设计文档、基础设施与运行文档等由子 agent 并行完成，主 agent 负责架构/数据库/后端实现与测试、Kafka 链路验证、浏览器 E2E、覆盖率补强与最终复核。
- 开发过程中发现并修复的真实问题：`ingest` 角色误装配 Kafka 消费者（补充 `@Profile({"local", "worker"})`）、空看板快照不应写缓存、schema 注释与分区键口径不一致、集成测试竞态；详见 [交付测试报告](docs/交付测试报告.md) §9 与 [评审结果 §10](docs/design/05.设计方案评审结果.md)。
- 代码分支 `feature/fund-dashboard`；提交遵循 `type(scope): subject`。

## 已知限制与后续

1. **鉴权本期不做（C-05）**：任何知道 `userId` 的人可直接查询看板；后端 `WebConfig` 当前对 `/api/**` 放开 `allowedOriginPatterns("*")`。上线前须由网关完成登录态、限流、`userId` 归属校验并收紧 CORS。
2. **上游对账/回补待 C-01**：本期仅基于 `event_logs` 的内部一致性审计与自动重放修复；上游对账数据源、缺失事件自动回补接口未接入，挂起卖出/等待状态需上游补发事件后恢复。
3. **可观测性限制**：读延迟目前无机内 P99 直方图（summary 指标）；事件可见性 P99 无专门指标（需日志/链路或压测采样）；Outbox 积压/消费 lag/挂起数量等无业务 gauge，依赖日志告警、MySQL 查询与 Kafka 消费组 lag。
4. **Outbox 无 DLQ**：超过最大重试次数仅记录 ERROR 日志并继续重试，不自动隔离/丢弃；生产可考虑补充死信状态、积压指标与告警。
5. **本地未实测项**：本次交付环境未实际运行 Docker Compose（daemon 未运行）、未构建 Docker 镜像、未执行 `nginx -t`（无 nginx）、未运行 k6 压测（无 k6）；ingest/worker/query 多角色独立部署与 Redis/Kafka 故障演练未在本机验证（Kafka 传输仅以 `local` 单进程 + `--fund.transport=kafka` 验证）。上线前需在预发/目标环境按检查清单补验。
6. **对账/清理无单活锁**：多实例下允许重复执行（逻辑幂等），如需严格单活可后续叠加 ShedLock 或命名锁。
7. **前端测试/端到端**：前端 92 项测试、typecheck、build 与浏览器 E2E（headless Chrome 桌面 1280 宽 + 移动视口 390 宽）已通过，未覆盖 Firefox / Safari 与真机；`/simulator` 页面仅存在于测试构建，生产构建不包含。结果见 [docs/交付测试报告.md](docs/交付测试报告.md)。

## 文档索引

- 需求：[docs/基金事件看板-需求文档.md](docs/基金事件看板-需求文档.md)
- 设计：[01 功能模块梳理](docs/design/01.功能模块梳理.md) · [02 整体架构设计](docs/design/02.整体架构设计.md) · [03 数据库设计](docs/design/03.数据库设计.md) · [04 API 接口设计](docs/design/04.API接口设计.md) · [05 设计方案评审结果](docs/design/05.设计方案评审结果.md)
- 架构与流程：[架构设计与流程图](docs/架构设计与流程图.md)（Mermaid 图：整体架构、ER 模型、数据流、写/读时序、状态机、部署拓扑）
- 面试：[面试题与参考答案](docs/面试题与参考答案.md)
- 测试：[交付测试报告](docs/交付测试报告.md)（最终结果、覆盖率、未验证项与复现命令）
- 运维：[部署与上线检查清单](docs/ops/部署与上线检查清单.md) · [故障处置](docs/ops/故障处置.md)
- 开发规则：[AGENTS.md](AGENTS.md)（阶段与领域规则在 `docs/rules/`，按需加载）
- 工具说明：[模拟器](scripts/simulator/README.md) · [压测](scripts/loadtest/README.md) · [Kafka topic](infra/kafka/README.md) · [infra 环境变量示例](infra/.env.example)
- 数据库脚本：[scripts/sql/schema.sql](scripts/sql/schema.sql)（与 `backend/src/main/resources/db/migration/V1__init.sql` 同源）
- 原型：`prototype/`（已确认原型视觉基线）

---

[![](https://img.shields.io/badge/powered_by-dsh-4D6BFE?style=flat-square&logo=deepseek&logoColor=white)](https://github.com/deepseek-ai/deepseek-harness)

> 项目按 devflow 阶段门禁流程完成，README、架构图与面试题文档由 DSH 辅助整理。

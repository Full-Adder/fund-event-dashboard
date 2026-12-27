# Kafka topics（infra/kafka）

`create-topics.sh` 创建并校验三类业务 topic，默认单节点开发配置：

| topic | 默认分区 | 生产分区建议 | 生产者分区键 | 说明 |
|---|---|---|---|---|
| `fund.order-status.v1` | 12 | 12 | `orderId` | 订单状态变化事件 |
| `fund.share-change.v1` | 12 | 12 | `userId\|productCode` | 份额变动事件 |
| `fund.nav.v1` | 6 | 6 | `productCode` | 基金净值事件 |

默认参数：`replication-factor=1`、`min.insync.replicas=1`、`retention.ms=604800000`（7 天）。topic 名称与后端 `FUND_KAFKA_TOPIC_*` 环境变量一致。

## 使用方式

```bash
# 1) Compose 启动时会由 kafka-init 一次性容器自动执行（无需手动）
docker compose --env-file infra/.env -f infra/docker-compose.yml up -d

# 2) 手动执行（宿主机）：自动优先本地 kafka-topics.sh，否则 docker compose exec 进 kafka 容器
bash infra/kafka/create-topics.sh

# 3) 本机安装 Kafka CLI 并连接宿主机 Kafka
KAFKA_MODE=local KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:9092 bash infra/kafka/create-topics.sh

# 4) 指定 docker 模式与容器内地址
KAFKA_MODE=docker KAFKA_BOOTSTRAP_SERVERS=kafka:29092 bash infra/kafka/create-topics.sh
```

脚本幂等：`--if-not-exists`，已存在的 topic 不会被改动。可覆盖的环境变量：

| 环境变量 | 默认 | 说明 |
|---|---|---|
| `ORDER_STATUS_PARTITIONS` / `SHARE_CHANGE_PARTITIONS` / `NAV_PARTITIONS` | 12 / 12 / 6 | 新建 topic 的分区数 |
| `KAFKA_REPLICATION_FACTOR` | 1 | 副本因子；单节点开发只能为 1 |
| `KAFKA_MIN_INSYNC_REPLICAS` | RF>1 时 2，否则 1 | 必须 ≤ RF，否则 `acks=all` 写入失败 |
| `KAFKA_RETENTION_MS` | 604800000 | 保留时长（7 天） |
| `KAFKA_BOOTSTRAP_SERVERS` | local 模式 `localhost:9092`；docker 模式 `kafka:29092` | broker 地址 |
| `KAFKA_MODE` | `auto` | `auto` / `local` / `docker` |
| `KAFKA_TOPICS_BIN` | 自动探测 | 本地 `kafka-topics.sh` 路径 |
| `KAFKA_COMPOSE_FILE` | `infra/docker-compose.yml` | docker 模式使用的 compose 文件 |
| `KAFKA_DOCKER_SERVICE` | `kafka` | docker 模式 exec 的服务名 |
| `KAFKA_WAIT_SECONDS` | 30 | 等待 broker 可用的秒数 |

## 生产环境建议

- **3 brokers（KRaft 或 ZooKeeper）**，`replication-factor=3`、`min.insync.replicas=2`（与后端生产者 `acks=all`、`enable.idempotence=true` 配合，保证至少 2 副本落盘）。
- `retention.ms=604800000`（7 天）；`retention.bytes` 可按磁盘容量设置上限。
- 高吞吐可把 `fund.order-status.v1` / `fund.share-change.v1` 调到 12 分区、`fund.nav.v1` 6 分区；分区数只能增加不能减少，且与 worker 实例数、消费者并发相关（实例数 ≤ 分区数）。
- 生产执行示例：

```bash
KAFKA_MODE=local KAFKA_TOPICS_BIN=/opt/kafka/bin/kafka-topics.sh \
  KAFKA_BOOTSTRAP_SERVERS='broker1:9092,broker2:9092,broker3:9092' \
  KAFKA_REPLICATION_FACTOR=3 KAFKA_MIN_INSYNC_REPLICAS=2 \
  ORDER_STATUS_PARTITIONS=12 SHARE_CHANGE_PARTITIONS=12 NAV_PARTITIONS=6 \
  bash infra/kafka/create-topics.sh
```

- 已存在 topic 调整分区：

```bash
kafka-topics.sh --bootstrap-server broker1:9092 --alter --topic fund.order-status.v1 --partitions 24
```

- 查看消费组 lag（worker 消费组默认 `fund-worker`）：

```bash
kafka-consumer-groups.sh --bootstrap-server broker1:9092 --describe --group fund-worker
```

> 注意：Compose 中设置了 `KAFKA_AUTO_CREATE_TOPICS_ENABLE=false`，topic 必须由本脚本或运维显式创建；否则 Relay 生产/消费者会报 `UNKNOWN_TOPIC_OR_PARTITION`。

#!/usr/bin/env bash
# 基金事件看板 · Kafka topic 初始化脚本
#
# 创建三个业务 topic（幂等，已存在则跳过）：
#   fund.order-status.v1  默认 12 分区
#   fund.share-change.v1  默认 12 分区
#   fund.nav.v1           默认 6 分区
# 默认副本因子 1（单节点开发），保留 7 天；生产环境请使用 RF=3、min.insync.replicas=2（见 infra/kafka/README.md）。
#
# 用法：
#   宿主机（自动优先本地 kafka-topics.sh，其次 `docker compose exec` 进 kafka 容器）：
#     bash infra/kafka/create-topics.sh
#     或 KAFKA_MODE=docker KAFKA_BOOTSTRAP_SERVERS=kafka:29092 bash infra/kafka/create-topics.sh
#   本机已有 Kafka CLI：
#     KAFKA_MODE=local KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:9092 bash infra/kafka/create-topics.sh
#   Compose 内（kafka-init 一次性容器自动执行）：
#     KAFKA_MODE=local KAFKA_BOOTSTRAP_SERVERS=kafka:29092 /bin/bash /scripts/create-topics.sh
#
# 可覆盖的环境变量：
#   ORDER_STATUS_PARTITIONS(12) SHARE_CHANGE_PARTITIONS(12) NAV_PARTITIONS(6)
#   KAFKA_REPLICATION_FACTOR(1) KAFKA_MIN_INSYNC_REPLICAS(默认 RF>1 时 2，否则 1)
#   KAFKA_RETENTION_MS(604800000=7 天) KAFKA_BOOTSTRAP_SERVERS(local: localhost:9092 / docker: kafka:29092)
#   KAFKA_MODE(auto|local|docker) KAFKA_TOPICS_BIN KAFKA_COMPOSE_FILE KAFKA_DOCKER_SERVICE(kafka) KAFKA_WAIT_SECONDS(30)
# 兼容 bash 与 POSIX sh（容器内用 /bin/sh 执行时无 pipefail 也能运行）
set -eu
if [ -n "${BASH_VERSION:-}" ]; then
  set -o pipefail
fi

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
INFRA_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

TOPIC_ORDER_STATUS="${FUND_KAFKA_TOPIC_ORDER_STATUS:-fund.order-status.v1}"
TOPIC_SHARE_CHANGE="${FUND_KAFKA_TOPIC_SHARE_CHANGE:-fund.share-change.v1}"
TOPIC_NAV="${FUND_KAFKA_TOPIC_NAV:-fund.nav.v1}"
ORDER_STATUS_PARTITIONS="${ORDER_STATUS_PARTITIONS:-12}"
SHARE_CHANGE_PARTITIONS="${SHARE_CHANGE_PARTITIONS:-12}"
NAV_PARTITIONS="${NAV_PARTITIONS:-6}"
REPLICATION_FACTOR="${KAFKA_REPLICATION_FACTOR:-1}"
RETENTION_MS="${KAFKA_RETENTION_MS:-604800000}"
KAFKA_MODE="${KAFKA_MODE:-auto}"
KAFKA_COMPOSE_FILE="${KAFKA_COMPOSE_FILE:-$INFRA_DIR/docker-compose.yml}"
KAFKA_DOCKER_SERVICE="${KAFKA_DOCKER_SERVICE:-kafka}"
KAFKA_TOPICS_BIN="${KAFKA_TOPICS_BIN:-}"
KAFKA_WAIT_SECONDS="${KAFKA_WAIT_SECONDS:-30}"

is_uint() {
  case "$1" in
    ''|*[!0-9]*) return 1 ;;
    *) return 0 ;;
  esac
}

die() {
  echo "ERROR: $*" >&2
  exit 1
}

for pair in "ORDER_STATUS_PARTITIONS=$ORDER_STATUS_PARTITIONS" "SHARE_CHANGE_PARTITIONS=$SHARE_CHANGE_PARTITIONS" \
            "NAV_PARTITIONS=$NAV_PARTITIONS" "KAFKA_REPLICATION_FACTOR=$REPLICATION_FACTOR" \
            "KAFKA_RETENTION_MS=$RETENTION_MS"; do
  name="${pair%%=*}"
  value="${pair#*=}"
  is_uint "$value" || die "$name 必须是非负整数，当前值: '$value'"
done
[ "$ORDER_STATUS_PARTITIONS" -ge 1 ] || die "ORDER_STATUS_PARTITIONS 必须 >= 1"
[ "$SHARE_CHANGE_PARTITIONS" -ge 1 ] || die "SHARE_CHANGE_PARTITIONS 必须 >= 1"
[ "$NAV_PARTITIONS" -ge 1 ] || die "NAV_PARTITIONS 必须 >= 1"
[ "$REPLICATION_FACTOR" -ge 1 ] || die "KAFKA_REPLICATION_FACTOR 必须 >= 1"
[ "$RETENTION_MS" -ge 1 ] || die "KAFKA_RETENTION_MS 必须 >= 1"

if [ -z "${KAFKA_MIN_INSYNC_REPLICAS:-}" ]; then
  if [ "$REPLICATION_FACTOR" -gt 1 ]; then
    MIN_ISR=2
  else
    MIN_ISR=1
  fi
else
  MIN_ISR="$KAFKA_MIN_INSYNC_REPLICAS"
  is_uint "$MIN_ISR" || die "KAFKA_MIN_INSYNC_REPLICAS 必须是非负整数，当前值: '$MIN_ISR'"
  [ "$MIN_ISR" -ge 1 ] || die "KAFKA_MIN_INSYNC_REPLICAS 必须 >= 1"
  [ "$MIN_ISR" -le "$REPLICATION_FACTOR" ] || die "KAFKA_MIN_INSYNC_REPLICAS($MIN_ISR) 不能大于 KAFKA_REPLICATION_FACTOR($REPLICATION_FACTOR)，否则 acks=all 写入会失败"
fi

find_local_kafka_topics() {
  if [ -n "$KAFKA_TOPICS_BIN" ] && [ -x "$KAFKA_TOPICS_BIN" ]; then
    return 0
  fi
  if command -v kafka-topics.sh >/dev/null 2>&1; then
    KAFKA_TOPICS_BIN="$(command -v kafka-topics.sh)"
    return 0
  fi
  if [ -n "${KAFKA_HOME:-}" ] && [ -x "$KAFKA_HOME/bin/kafka-topics.sh" ]; then
    KAFKA_TOPICS_BIN="$KAFKA_HOME/bin/kafka-topics.sh"
    return 0
  fi
  if [ -x /opt/kafka/bin/kafka-topics.sh ]; then
    KAFKA_TOPICS_BIN=/opt/kafka/bin/kafka-topics.sh
    return 0
  fi
  return 1
}

case "$KAFKA_MODE" in
  auto)
    if find_local_kafka_topics; then
      RESOLVED_MODE=local
    elif command -v docker >/dev/null 2>&1; then
      RESOLVED_MODE=docker
    else
      die "未找到 kafka-topics.sh，且没有 docker 命令；请安装 Kafka CLI，或设置 KAFKA_MODE/KAFKA_TOPICS_BIN"
    fi
    ;;
  local)
    find_local_kafka_topics || die "KAFKA_MODE=local 但未找到 kafka-topics.sh；请设置 KAFKA_TOPICS_BIN 或 KAFKA_HOME"
    RESOLVED_MODE=local
    ;;
  docker)
    command -v docker >/dev/null 2>&1 || die "KAFKA_MODE=docker 但未找到 docker 命令"
    [ -f "$KAFKA_COMPOSE_FILE" ] || die "找不到 compose 文件: $KAFKA_COMPOSE_FILE"
    RESOLVED_MODE=docker
    ;;
  *)
    die "KAFKA_MODE 仅支持 auto|local|docker，当前值: '$KAFKA_MODE'"
    ;;
esac

if [ -z "${KAFKA_BOOTSTRAP_SERVERS:-}" ]; then
  if [ "$RESOLVED_MODE" = "docker" ]; then
    BOOTSTRAP_SERVERS="kafka:29092"
  else
    BOOTSTRAP_SERVERS="localhost:9092"
  fi
else
  BOOTSTRAP_SERVERS="$KAFKA_BOOTSTRAP_SERVERS"
fi

run_kafka() {
  if [ "$RESOLVED_MODE" = "local" ]; then
    "$KAFKA_TOPICS_BIN" --bootstrap-server "$BOOTSTRAP_SERVERS" "$@"
  else
    docker compose -f "$KAFKA_COMPOSE_FILE" exec -T "$KAFKA_DOCKER_SERVICE" \
      /opt/kafka/bin/kafka-topics.sh --bootstrap-server "$BOOTSTRAP_SERVERS" "$@"
  fi
}

echo "[create-topics] mode=$RESOLVED_MODE bootstrap=$BOOTSTRAP_SERVERS replication_factor=$REPLICATION_FACTOR min.insync.replicas=$MIN_ISR retention.ms=$RETENTION_MS"

# 等待 Kafka 可用（Compose 中由 kafka-init 的 depends_on healthy 保证；宿主机执行时做有限重试）
DEADLINE=$(( $(date +%s) + KAFKA_WAIT_SECONDS ))
until run_kafka list >/dev/null 2>&1; do
  NOW=$(date +%s)
  if [ "$NOW" -ge "$DEADLINE" ]; then
    die "Kafka($BOOTSTRAP_SERVERS) 在 ${KAFKA_WAIT_SECONDS}s 内不可用；请确认 broker 已启动、KAFKA_MODE 与 bootstrap 地址正确"
  fi
  sleep 2
done

create_topic() {
  topic="$1"
  partitions="$2"
  echo "==> 创建/确认 topic: $topic (partitions=$partitions, replication-factor=$REPLICATION_FACTOR, min.insync.replicas=$MIN_ISR, retention.ms=$RETENTION_MS)"
  # --if-not-exists 保证幂等；已存在的 topic 不会被修改分区/配置（需要调整请用 kafka-topics.sh --alter，见 README）
  run_kafka create --if-not-exists \
    --topic "$topic" \
    --partitions "$partitions" \
    --replication-factor "$REPLICATION_FACTOR" \
    --config "min.insync.replicas=$MIN_ISR" \
    --config "retention.ms=$RETENTION_MS"
}

create_topic "$TOPIC_ORDER_STATUS" "$ORDER_STATUS_PARTITIONS"
create_topic "$TOPIC_SHARE_CHANGE" "$SHARE_CHANGE_PARTITIONS"
create_topic "$TOPIC_NAV" "$NAV_PARTITIONS"

echo "==> 当前 Kafka topics:"
run_kafka list

for t in "$TOPIC_ORDER_STATUS" "$TOPIC_SHARE_CHANGE" "$TOPIC_NAV"; do
  echo "--- describe: $t"
  run_kafka describe --topic "$t"
done

echo "[create-topics] done."

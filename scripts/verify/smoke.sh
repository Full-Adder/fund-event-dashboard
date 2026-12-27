#!/usr/bin/env bash
# 基金事件看板 · 冒烟测试脚本（bash + curl + python3）
#
# 流程：
#   1) GET /actuator/health 必须为 UP（最多重试 3 次）
#   2) 用唯一 userId / productCode / orderId / eventId 发送一组事件：
#      订单状态 PURCHASE → PAYING → PAY_SUCCESS → BUY_CONFIRMED、份额 BUY 100.00、净值 1.2345
#   3) 重复发送第 1 条状态事件，校验幂等回执 duplicate=true
#   4) 轮询 GET /api/v1/dashboard/{userId}/getKanBan，直到状态 BUY_CONFIRMED、份额 100.00、
#      净值 1.2345、持仓金额 123.45、合计 123.45；随后逐字段断言
#
# 只写新用户的测试数据，不删除、不改动已有数据（如 demo_u1）；不直接访问数据库。
#
# 用法：
#   scripts/verify/smoke.sh
#   BASE_URL=http://127.0.0.1:8080 POLL_TIMEOUT=20 scripts/verify/smoke.sh
#
# 环境变量：BASE_URL（默认 http://127.0.0.1:8080）、POLL_TIMEOUT（默认 20 秒）、
#           POLL_INTERVAL（默认 0.5 秒）、CURL_TIMEOUT（默认 10 秒）
# 依赖：bash 3.2+、curl、python3；退出码：0 全部通过；1 失败；2 依赖缺失。
set -uo pipefail

BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
BASE_URL="${BASE_URL%/}"
POLL_TIMEOUT="${POLL_TIMEOUT:-20}"
POLL_INTERVAL="${POLL_INTERVAL:-0.5}"
CURL_TIMEOUT="${CURL_TIMEOUT:-10}"

command -v curl >/dev/null 2>&1 || { echo 'ERROR: 需要 curl' >&2; exit 2; }
command -v python3 >/dev/null 2>&1 || { echo 'ERROR: 需要 python3' >&2; exit 2; }

RUN_TS="$(date +%s)"
RUN_RAND="$(python3 -c 'import secrets; print(secrets.token_hex(2))')"
TAG="${RUN_TS}_${RUN_RAND}"
USER_ID="smoke_u_${TAG}"
PRODUCT="F_SMOKE_${TAG}"
ORDER_ID="ord_smoke_${TAG}"

CHECKS=0
FAILS=0
HTTP_CODE=""
HTTP_BODY=""
DASH_BODY=""

step() { printf '\n---- %s ----\n' "$*"; }
pass() { CHECKS=$((CHECKS + 1)); printf '[PASS] %s\n' "$*"; }
fail() { CHECKS=$((CHECKS + 1)); FAILS=$((FAILS + 1)); printf '[FAIL] %s\n' "$*" >&2; }
check_eq() { # actual expected label
  if [ "$1" = "$2" ]; then
    pass "$3 = $1"
  else
    fail "$3：期望 '$2'，实际 '$1'"
  fi
}

pretty_print() { # $1=json
  python3 - "$1" <<'PY'
import json, sys
try:
    print(json.dumps(json.loads(sys.argv[1]), ensure_ascii=False, indent=2))
except Exception:
    print(sys.argv[1])
PY
}

compact_print() { # $1=json
  python3 - "$1" <<'PY'
import json, sys
try:
    print(json.dumps(json.loads(sys.argv[1]), ensure_ascii=False, separators=(',', ':')))
except Exception:
    print(sys.argv[1])
PY
}

json_get() { # $1=json $2=dotted path
  python3 - "$1" "$2" <<'PY'
import json, sys
raw, path = sys.argv[1], sys.argv[2]
try:
    cur = json.loads(raw)
except Exception:
    print('')
    sys.exit(0)
for part in path.split('.'):
    if part == '':
        continue
    if isinstance(cur, list):
        try:
            cur = cur[int(part)]
        except Exception:
            print('')
            sys.exit(0)
    elif isinstance(cur, dict):
        if part not in cur:
            print('')
            sys.exit(0)
        cur = cur[part]
    else:
        print('')
        sys.exit(0)
if cur is None:
    print('null')
elif isinstance(cur, bool):
    print('true' if cur else 'false')
elif isinstance(cur, (dict, list)):
    print(json.dumps(cur, ensure_ascii=False, separators=(',', ':')))
else:
    print(cur)
PY
}

iso_time() { # $1=相对当前时间偏移秒数（Asia/Shanghai +08:00，毫秒）
  python3 - "$1" <<'PY'
import sys
from datetime import datetime, timedelta, timezone
offset = int(sys.argv[1])
tz = timezone(timedelta(hours=8))
now = datetime.now(tz)
now = now.replace(microsecond=(now.microsecond // 1000) * 1000)
print((now + timedelta(seconds=offset)).isoformat(timespec='milliseconds'))
PY
}

http_request() { # $1=GET|POST $2=path [$3=body]；设置 HTTP_CODE / HTTP_BODY
  local method="$1" path="$2" data="${3:-}" out
  if [ "$method" = "POST" ]; then
    if ! out="$(curl -s -m "$CURL_TIMEOUT" -X POST "${BASE_URL}${path}" -H 'Content-Type: application/json' --data-binary "$data" -w $'\n%{http_code}')"; then
      HTTP_CODE="000"; HTTP_BODY=""; return 1
    fi
  else
    if ! out="$(curl -s -m "$CURL_TIMEOUT" "${BASE_URL}${path}" -w $'\n%{http_code}')"; then
      HTTP_CODE="000"; HTTP_BODY=""; return 1
    fi
  fi
  HTTP_CODE="${out##*$'\n'}"
  HTTP_BODY="${out%$'\n'*}"
  return 0
}

post_event() { # label path body expectedEventId
  local label="$1" path="$2" body="$3" eid="$4"
  if ! http_request POST "$path" "$body"; then
    fail "${label}：请求失败（HTTP ${HTTP_CODE}，无法连接 ${BASE_URL}）"
    return 0
  fi
  check_eq "$HTTP_CODE" "200" "${label} HTTP 状态"
  check_eq "$(json_get "$HTTP_BODY" 'code')" "OK" "${label} code"
  check_eq "$(json_get "$HTTP_BODY" 'data.eventId')" "$eid" "${label} data.eventId"
  check_eq "$(json_get "$HTTP_BODY" 'data.duplicate')" "false" "${label} data.duplicate"
}

# ---------- 1. 健康检查 ----------
step "1/4 健康检查 GET ${BASE_URL}/actuator/health"
HEALTH_OK=0
for _ in 1 2 3; do
  if http_request GET "/actuator/health" && [ "$HTTP_CODE" = "200" ] && [ "$(json_get "$HTTP_BODY" 'status')" = "UP" ]; then
    HEALTH_OK=1
    break
  fi
  sleep 1
done
if [ "$HEALTH_OK" != "1" ]; then
  fail "健康检查失败：GET /actuator/health 未返回 HTTP 200 + status=UP（最后 HTTP=${HTTP_CODE}，响应=$(compact_print "$HTTP_BODY")）"
  echo "冒烟失败：后端不可用，终止（${BASE_URL}）" >&2
  exit 1
fi
pass "健康检查 UP（HTTP 200）"

# ---------- 2. 发送唯一事件 ----------
step "2/4 发送唯一事件：userId=${USER_ID} productCode=${PRODUCT} orderId=${ORDER_ID}"
T0="$(iso_time 0)"
T1="$(iso_time 1)"
T2="$(iso_time 2)"
T3="$(iso_time 3)"
E1="evt_smoke_${TAG}_status_1"
E2="evt_smoke_${TAG}_status_2"
E3="evt_smoke_${TAG}_status_3"
E4="evt_smoke_${TAG}_status_4"
E5="evt_smoke_${TAG}_share"
E6="evt_smoke_${TAG}_nav"
BODY1="$(printf '{"eventId":"%s","eventTime":"%s","userId":"%s","orderId":"%s","orderType":"BUY","productCode":"%s","orderAmount":"25000.00","toStatus":"PURCHASE"}' "$E1" "$T0" "$USER_ID" "$ORDER_ID" "$PRODUCT")"
BODY2="$(printf '{"eventId":"%s","eventTime":"%s","userId":"%s","orderId":"%s","orderType":"BUY","productCode":"%s","orderAmount":"25000.00","toStatus":"PAYING"}' "$E2" "$T1" "$USER_ID" "$ORDER_ID" "$PRODUCT")"
BODY3="$(printf '{"eventId":"%s","eventTime":"%s","userId":"%s","orderId":"%s","orderType":"BUY","productCode":"%s","orderAmount":"25000.00","toStatus":"PAY_SUCCESS"}' "$E3" "$T2" "$USER_ID" "$ORDER_ID" "$PRODUCT")"
BODY4="$(printf '{"eventId":"%s","eventTime":"%s","userId":"%s","orderId":"%s","orderType":"BUY","productCode":"%s","orderAmount":"25000.00","toStatus":"BUY_CONFIRMED"}' "$E4" "$T3" "$USER_ID" "$ORDER_ID" "$PRODUCT")"
BODY5="$(printf '{"eventId":"%s","eventTime":"%s","userId":"%s","orderId":"%s","productCode":"%s","direction":"BUY","shares":"100.00"}' "$E5" "$(iso_time 3)" "$USER_ID" "$ORDER_ID" "$PRODUCT")"
BODY6="$(printf '{"eventId":"%s","eventTime":"%s","productCode":"%s","nav":"1.2345"}' "$E6" "$(iso_time 3)" "$PRODUCT")"
post_event "状态 PURCHASE" "/api/v1/events/order-status" "$BODY1" "$E1"
post_event "状态 PAYING" "/api/v1/events/order-status" "$BODY2" "$E2"
post_event "状态 PAY_SUCCESS" "/api/v1/events/order-status" "$BODY3" "$E3"
post_event "状态 BUY_CONFIRMED" "/api/v1/events/order-status" "$BODY4" "$E4"
post_event "份额 BUY 100.00" "/api/v1/events/share-change" "$BODY5" "$E5"
post_event "净值 NAV 1.2345" "/api/v1/events/nav" "$BODY6" "$E6"

# ---------- 3. 幂等校验 ----------
step "3/4 重复发送同一事件（eventId=${E1}），期望 HTTP 200 且 duplicate=true"
if ! http_request POST "/api/v1/events/order-status" "$BODY1"; then
  fail "重复事件请求失败（HTTP ${HTTP_CODE}）"
else
  check_eq "$HTTP_CODE" "200" "重复事件 HTTP 状态"
  check_eq "$(json_get "$HTTP_BODY" 'code')" "OK" "重复事件 code"
  check_eq "$(json_get "$HTTP_BODY" 'data.eventId')" "$E1" "重复事件 data.eventId"
  check_eq "$(json_get "$HTTP_BODY" 'data.duplicate')" "true" "重复事件 data.duplicate"
fi

# ---------- 4. 轮询看板 ----------
step "4/4 轮询看板直到状态/份额/净值/金额符合预期（超时 ${POLL_TIMEOUT}s）"
POLL_OK=0
DEADLINE=$(( $(date +%s) + POLL_TIMEOUT ))
while :; do
  if http_request GET "/api/v1/dashboard/${USER_ID}/getKanBan" && [ "$HTTP_CODE" = "200" ]; then
    DASH_BODY="$HTTP_BODY"
    if USER_ID="$USER_ID" ORDER_ID="$ORDER_ID" PRODUCT="$PRODUCT" python3 - "$DASH_BODY" <<'PY'
import json, os, sys
try:
    payload = json.loads(sys.argv[1])
except Exception:
    sys.exit(1)
if payload.get('code') != 'OK':
    sys.exit(1)
d = payload.get('data') or {}
user, order, product = os.environ['USER_ID'], os.environ['ORDER_ID'], os.environ['PRODUCT']
orders = [o for o in d.get('recentOrders', []) if o.get('orderId') == order]
holdings = [h for h in d.get('holdings', []) if h.get('productCode') == product]
cond = (
    d.get('userId') == user
    and len(orders) == 1 and orders[0].get('statusCode') == 'BUY_CONFIRMED' and orders[0].get('statusName') == '买入确认'
    and len(holdings) == 1 and holdings[0].get('shares') == '100.00' and holdings[0].get('nav') == '1.2345'
    and holdings[0].get('navAvailable') is True and holdings[0].get('holdingAmount') == '123.45'
    and d.get('totalHoldingAmount') == '123.45'
)
sys.exit(0 if cond else 1)
PY
    then
      POLL_OK=1
      break
    fi
  fi
  if [ "$(date +%s)" -ge "$DEADLINE" ]; then
    break
  fi
  sleep "$POLL_INTERVAL"
done
if [ "$POLL_OK" = "1" ]; then
  pass "看板在 ${POLL_TIMEOUT}s 内达到预期（状态 BUY_CONFIRMED、份额 100.00、净值 1.2345、持仓金额 123.45）"
  if ! http_request GET "/api/v1/dashboard/${USER_ID}/getKanBan" || [ "$HTTP_CODE" != "200" ]; then
    fail "最终看板查询失败（HTTP ${HTTP_CODE}）"
  else
    DASH_BODY="$HTTP_BODY"
    check_eq "$(json_get "$DASH_BODY" 'code')" "OK" "看板 code"
    check_eq "$(json_get "$DASH_BODY" 'data.userId')" "$USER_ID" "看板 data.userId"
    check_eq "$(json_get "$DASH_BODY" 'data.recentOrders.0.orderId')" "$ORDER_ID" "最近订单 orderId"
    check_eq "$(json_get "$DASH_BODY" 'data.recentOrders.0.orderType')" "BUY" "最近订单 orderType"
    check_eq "$(json_get "$DASH_BODY" 'data.recentOrders.0.statusCode')" "BUY_CONFIRMED" "最近订单 statusCode"
    check_eq "$(json_get "$DASH_BODY" 'data.recentOrders.0.statusName')" "买入确认" "最近订单 statusName"
    check_eq "$(json_get "$DASH_BODY" 'data.recentOrders.0.orderAmount')" "25000.00" "最近订单 orderAmount"
    check_eq "$(json_get "$DASH_BODY" 'data.holdings.0.productCode')" "$PRODUCT" "持仓 productCode"
    check_eq "$(json_get "$DASH_BODY" 'data.holdings.0.shares')" "100.00" "持仓 shares"
    check_eq "$(json_get "$DASH_BODY" 'data.holdings.0.nav')" "1.2345" "持仓 nav"
    check_eq "$(json_get "$DASH_BODY" 'data.holdings.0.navAvailable')" "true" "持仓 navAvailable"
    check_eq "$(json_get "$DASH_BODY" 'data.holdings.0.holdingAmount')" "123.45" "持仓 holdingAmount"
    check_eq "$(json_get "$DASH_BODY" 'data.totalHoldingAmount')" "123.45" "合计 totalHoldingAmount"
    printf '\n看板查询：GET %s/api/v1/dashboard/%s/getKanBan\n' "$BASE_URL" "$USER_ID"
    pretty_print "$DASH_BODY" | sed 's/^/  /'
  fi
else
  fail "轮询超时：${POLL_TIMEOUT}s 内看板未达到预期（最后 HTTP=${HTTP_CODE}，响应=$(compact_print "$DASH_BODY")）"
fi

echo
echo "=============================================="
echo "冒烟测试完成：userId=${USER_ID}，断言 ${CHECKS} 项，失败 ${FAILS} 项"
if [ "$FAILS" -gt 0 ]; then
  echo "结果：FAILED"
  exit 1
fi
echo "结果：PASSED"
exit 0

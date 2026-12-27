#!/usr/bin/env bash
# 基金事件看板 · 上游事件模拟器（curl + python3）
#
# 通过真实接入接口（POST /api/v1/events/*）发送事件，并用看板查询接口（GET /api/v1/dashboard/{userId}/getKanBan）验证最终一致。
# 不直接访问数据库/Redis/Kafka，不删除任何数据；每次运行使用唯一 userId / productCode / orderId / eventId，不影响 demo_u1 等已有数据。
#
# 用法：
#   scripts/simulator/simulate.sh [normal-buy|duplicate|out-of-order-sell|status-gap|old-nav|all]
#   BASE_URL=http://127.0.0.1:8080 FRONTEND_URL=http://localhost:5173 scripts/simulator/simulate.sh normal-buy
#
# 环境变量：
#   BASE_URL        后端地址，默认 http://127.0.0.1:8080
#   FRONTEND_URL    打印看板页面 URL 用，默认 http://localhost:5173
#   POLL_TIMEOUT    等待读模型可见的超时秒数，默认 20
#   POLL_INTERVAL   轮询间隔秒数，默认 0.5
#   CURL_TIMEOUT    单次 curl 超时秒数，默认 10
#   USER_ID         可选：指定 userId（默认自动生成唯一值）；指定后请勿在共享环境并发重复使用
#
# 依赖：bash、curl、python3（用于生成带 +08:00 的 ISO 时间与解析 JSON）；jq 可选（仅用于美化输出，本脚本内置 python 解析）。
# 退出码：0 全部断言通过；1 存在断言失败或请求失败；2 参数/依赖错误。
set -uo pipefail

BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
BASE_URL="${BASE_URL%/}"
FRONTEND_URL="${FRONTEND_URL:-http://localhost:5173}"
FRONTEND_URL="${FRONTEND_URL%/}"
POLL_TIMEOUT="${POLL_TIMEOUT:-20}"
POLL_INTERVAL="${POLL_INTERVAL:-0.5}"
CURL_TIMEOUT="${CURL_TIMEOUT:-10}"

if ! command -v curl >/dev/null 2>&1; then echo "ERROR: 需要 curl" >&2; exit 2; fi
if ! command -v python3 >/dev/null 2>&1; then echo "ERROR: 需要 python3（生成 ISO 时间与解析 JSON）" >&2; exit 2; fi

# ---------- 运行标识（唯一 user / eventId） ----------
RUN_TS="$(date +%s)"
RUN_RAND="$(python3 -c 'import secrets; print(secrets.token_hex(2))')"
RUN_TAG="${RUN_TS}_${RUN_RAND}"
EVENT_SEQ=0
PASS_COUNT=0
FAIL_COUNT=0
HTTP_CODE=""
HTTP_BODY=""
DASH_BODY=""
DASH_CODE=""

# ---------- 输出辅助 ----------
step() { printf '\n=== %s ===\n' "$*"; }
info() { printf '  %s\n' "$*"; }
pass() { PASS_COUNT=$((PASS_COUNT + 1)); printf '  [PASS] %s\n' "$*"; }
fail() { FAIL_COUNT=$((FAIL_COUNT + 1)); printf '  [FAIL] %s\n' "$*" >&2; }

assert_eq() { # actual expected label
  if [ "$1" = "$2" ]; then
    pass "$3 = $1"
  else
    fail "$3：期望 '$2'，实际 '$1'"
  fi
}

pretty_print() { # $1=json string
  python3 - "$1" <<'PY'
import json, sys
try:
    print(json.dumps(json.loads(sys.argv[1]), ensure_ascii=False, indent=2))
except Exception:
    print(sys.argv[1])
PY
}

compact_print() { # $1=json string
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

# ---------- 时间与事件构造（eventTime 统一 Asia/Shanghai +08:00，毫秒精度，兼容 macOS） ----------
iso_time() { # $1=相对当前时间的偏移秒数（可为负）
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

next_event_id() { # $1=场景标签；使用随机后缀，保证在 $(...) 子 shell 中也唯一
  local r
  r="$(python3 -c 'import secrets; print(secrets.token_hex(3))')"
  printf 'evt_sim_%s_%s_%s' "$RUN_TAG" "$1" "$r"
}

order_status_json() { # eventId eventTime userId orderId productCode toStatus
  printf '{"eventId":"%s","eventTime":"%s","userId":"%s","orderId":"%s","orderType":"BUY","productCode":"%s","orderAmount":"25000.00","toStatus":"%s"}' \
    "$1" "$2" "$3" "$4" "$5" "$6"
}

share_json() { # eventId eventTime userId orderId productCode direction shares
  printf '{"eventId":"%s","eventTime":"%s","userId":"%s","orderId":"%s","productCode":"%s","direction":"%s","shares":"%s"}' \
    "$1" "$2" "$3" "$4" "$5" "$6" "$7"
}

nav_json() { # eventId eventTime productCode nav
  printf '{"eventId":"%s","eventTime":"%s","productCode":"%s","nav":"%s"}' \
    "$1" "$2" "$3" "$4"
}

# ---------- HTTP 辅助（设置 HTTP_CODE / HTTP_BODY） ----------
http_request() { # $1=GET|POST $2=path $3=optional json body
  local method="$1" path="$2" data="${3:-}" out
  if [ "$method" = "POST" ]; then
    out="$(curl -s -m "$CURL_TIMEOUT" -X POST "${BASE_URL}${path}" \
      -H 'Content-Type: application/json' \
      -H "X-Request-Id: sim-${RUN_TAG}-${EVENT_SEQ}" \
      --data-binary "$data" -w $'\n%{http_code}')" || { HTTP_CODE="000"; HTTP_BODY=""; return 1; }
  else
    out="$(curl -s -m "$CURL_TIMEOUT" "${BASE_URL}${path}" -w $'\n%{http_code}')" || { HTTP_CODE="000"; HTTP_BODY=""; return 1; }
  fi
  HTTP_CODE="${out##*$'\n'}"
  HTTP_BODY="${out%$'\n'*}"
  return 0
}

fetch_dashboard() { # $1=userId -> DASH_BODY / DASH_CODE
  if http_request GET "/api/v1/dashboard/$1/getKanBan"; then
    DASH_BODY="$HTTP_BODY"
    DASH_CODE="$HTTP_CODE"
    [ "$DASH_CODE" = "200" ]
  else
    DASH_BODY=""
    DASH_CODE="000"
    return 1
  fi
}

dash_eval() { # $1=python 表达式，变量 d 为看板 data 对象
  python3 - "$DASH_BODY" "$1" <<'PY'
import json, sys
raw = sys.argv[1]
try:
    payload = json.loads(raw)
    d = payload.get('data') or {}
except Exception:
    print('')
    sys.exit(0)
try:
    v = eval(sys.argv[2], {'__builtins__': __builtins__}, {'d': d})
except Exception:
    print('')
    sys.exit(0)
if v is None:
    print('null')
elif isinstance(v, bool):
    print('true' if v else 'false')
elif isinstance(v, (dict, list)):
    print(json.dumps(v, ensure_ascii=False, separators=(',', ':')))
else:
    print(v)
PY
}

poll_dashboard() { # $1=userId $2=python 条件表达式 $3=超时秒数
  local user="$1" cond="$2" timeout="${3:-$POLL_TIMEOUT}" deadline now
  deadline=$(( $(date +%s) + timeout ))
  while :; do
    if fetch_dashboard "$user"; then
      if python3 - "$DASH_BODY" "$cond" <<'PY'
import json, sys
try:
    payload = json.loads(sys.argv[1])
    d = payload.get('data') or {}
except Exception:
    sys.exit(1)
try:
    ok = bool(eval(sys.argv[2], {'__builtins__': __builtins__}, {'d': d}))
except Exception:
    ok = False
sys.exit(0 if ok else 1)
PY
      then
        return 0
      fi
    fi
    now=$(date +%s)
    if [ "$now" -ge "$deadline" ]; then
      return 1
    fi
    sleep "$POLL_INTERVAL"
  done
}

wait_dashboard() { # userId condition description [timeout]
  local user="$1" cond="$2" desc="$3" timeout="${4:-$POLL_TIMEOUT}"
  if poll_dashboard "$user" "$cond" "$timeout"; then
    pass "$desc"
    return 0
  fi
  fail "${desc}（等待 ${timeout}s 超时）"
  return 1
}

# ---------- 事件发送辅助 ----------
post_ok() { # label path body expectedEventId expectedDuplicate
  local label="$1" path="$2" body="$3" exp_eid="$4" exp_dup="$5"
  step "$label"
  info "POST ${BASE_URL}${path}"
  info "body: $body"
  if ! http_request POST "$path" "$body"; then
    fail "${label}：HTTP 请求失败（curl 退出非 0）"
    return 0
  fi
  if [ "$HTTP_CODE" = "200" ]; then
    pass "$label HTTP 200"
  else
    fail "${label}：期望 HTTP 200，实际 ${HTTP_CODE}（响应：$(compact_print "$HTTP_BODY")）"
  fi
  assert_eq "$(json_get "$HTTP_BODY" 'code')" "OK" "$label 回执 code"
  assert_eq "$(json_get "$HTTP_BODY" 'data.eventId')" "$exp_eid" "$label 回执 data.eventId"
  if [ -n "$exp_dup" ]; then
    assert_eq "$(json_get "$HTTP_BODY" 'data.duplicate')" "$exp_dup" "$label 回执 data.duplicate"
  fi
  info "响应: $(compact_print "$HTTP_BODY")"
  return 0
}

print_dashboard() { # userId label
  local user="$1" label="${2:-看板}"
  step "${label}：GET ${BASE_URL}/api/v1/dashboard/${user}/getKanBan"
  if fetch_dashboard "$user"; then
    info "HTTP ${DASH_CODE}；浏览器页面：${FRONTEND_URL}/dashboard/${user}"
    pretty_print "$DASH_BODY" | sed 's/^/  /'
  else
    fail "$label 查询失败：HTTP ${DASH_CODE}"
  fi
}

# ======================================================================
# 场景 1：normal-buy —— 正常买入流程（状态 4 条 + 份额买入 + 净值）
# ======================================================================
scenario_normal_buy() {
  local user="${USER_ID:-sim_u_${RUN_TAG}_buy}"
  local product="F_SIM_${RUN_TAG}_buy"
  local order="ord_sim_${RUN_TAG}_buy"
  local t0 t1 t2 t3 e1 e2 e3 e4 e5 e6
  t0="$(iso_time 0)"; t1="$(iso_time 1)"; t2="$(iso_time 2)"; t3="$(iso_time 3)"
  e1="$(next_event_id normal_buy)"; e2="$(next_event_id normal_buy)"; e3="$(next_event_id normal_buy)"
  e4="$(next_event_id normal_buy)"; e5="$(next_event_id normal_buy)"; e6="$(next_event_id normal_buy)"
  step "场景 normal-buy：userId=${user} productCode=${product} orderId=${order}"
  info "eventTime（+08:00）：PURCHASE=${t0}，PAYING=${t1}，PAY_SUCCESS=${t2}，BUY_CONFIRMED=${t3}"
  post_ok "状态 1/4 PURCHASE" "/api/v1/events/order-status" "$(order_status_json "$e1" "$t0" "$user" "$order" "$product" PURCHASE)" "$e1" false
  post_ok "状态 2/4 PAYING" "/api/v1/events/order-status" "$(order_status_json "$e2" "$t1" "$user" "$order" "$product" PAYING)" "$e2" false
  post_ok "状态 3/4 PAY_SUCCESS" "/api/v1/events/order-status" "$(order_status_json "$e3" "$t2" "$user" "$order" "$product" PAY_SUCCESS)" "$e3" false
  post_ok "状态 4/4 BUY_CONFIRMED" "/api/v1/events/order-status" "$(order_status_json "$e4" "$t3" "$user" "$order" "$product" BUY_CONFIRMED)" "$e4" false
  post_ok "份额买入 BUY 100.00" "/api/v1/events/share-change" "$(share_json "$e5" "$(iso_time 3)" "$user" "$order" "$product" BUY 100.00)" "$e5" false
  post_ok "净值 NAV 1.2345" "/api/v1/events/nav" "$(nav_json "$e6" "$(iso_time 3)" "$product" 1.2345)" "$e6" false
  local cond
  cond="any(o.get('orderId') == '${order}' and o.get('statusCode') == 'BUY_CONFIRMED' and o.get('statusName') == '买入确认' for o in d.get('recentOrders', [])) and any(h.get('productCode') == '${product}' and h.get('shares') == '100.00' and h.get('nav') == '1.2345' and h.get('navAvailable') is True and h.get('holdingAmount') == '123.45' for h in d.get('holdings', [])) and d.get('totalHoldingAmount') == '123.45'"
  wait_dashboard "$user" "$cond" "看板最终一致：状态 BUY_CONFIRMED、份额 100.00、净值 1.2345、持仓金额 123.45"
  print_dashboard "$user" "normal-buy 看板结果"
  info "可通过浏览器访问：${FRONTEND_URL}/dashboard/${user}"
}

# ======================================================================
# 场景 2：duplicate —— 同一事件重复发送（幂等）+ 同 eventId 不同报文（409 冲突）
# ======================================================================
scenario_duplicate() {
  local user="${USER_ID:-sim_u_${RUN_TAG}_dup}"
  local product="F_SIM_${RUN_TAG}_dup"
  local order="ord_sim_${RUN_TAG}_dup"
  local e1 t0 body1 body_conflict
  t0="$(iso_time 0)"
  e1="$(next_event_id duplicate)"
  body1="$(order_status_json "$e1" "$t0" "$user" "$order" "$product" PURCHASE)"
  step "场景 duplicate：userId=${user} orderId=${order} eventId=${e1}"
  info "同一 eventId + 完全一致报文重复发送：第一次 duplicate=false，第二次 duplicate=true（不重复生效）"
  post_ok "第 1 次发送（首次接收）" "/api/v1/events/order-status" "$body1" "$e1" false
  post_ok "第 2 次发送（同一报文重试）" "/api/v1/events/order-status" "$body1" "$e1" true
  # 同一 eventId 但报文不同（orderAmount 从 25000.00 改为 26000.00）→ 409 EVENT_ID_CONFLICT
  body_conflict="$(printf '{"eventId":"%s","eventTime":"%s","userId":"%s","orderId":"%s","orderType":"BUY","productCode":"%s","orderAmount":"26000.00","toStatus":"PURCHASE"}' "$e1" "$t0" "$user" "$order" "$product")"
  step "同一 eventId、不同报文（orderAmount 25000.00 → 26000.00）应被拒绝为 409 EVENT_ID_CONFLICT"
  if ! http_request POST "/api/v1/events/order-status" "$body_conflict"; then
    fail "冲突请求失败：curl 退出非 0"
  else
    assert_eq "$HTTP_CODE" "409" "冲突响应 HTTP 状态"
    assert_eq "$(json_get "$HTTP_BODY" 'code')" "EVENT_ID_CONFLICT" "冲突响应 code"
    info "响应: $(compact_print "$HTTP_BODY")"
  fi
  wait_dashboard "$user" "any(o.get('orderId') == '${order}' and o.get('statusCode') == 'PURCHASE' for o in d.get('recentOrders', []))" "看板仅体现首次接收内容：订单状态 PURCHASE（未被重复/冲突报文改写）"
  print_dashboard "$user" "duplicate 看板结果"
}

# ======================================================================
# 场景 3：out-of-order-sell —— 卖出先到（eventTime 较晚）、买入后到（eventTime 较早），最终不出现负份额
# ======================================================================
scenario_out_of_order_sell() {
  local user="${USER_ID:-sim_u_${RUN_TAG}_oos}"
  local product="F_SIM_${RUN_TAG}_oos"
  local order_sell="ord_sim_${RUN_TAG}_oos_sell"
  local order_buy="ord_sim_${RUN_TAG}_oos_buy"
  local t_sell t_buy e_sell e_buy e_nav
  t_sell="$(iso_time 4)"
  t_buy="$(iso_time 1)"
  e_sell="$(next_event_id oos)"; e_buy="$(next_event_id oos)"; e_nav="$(next_event_id oos)"
  step "场景 out-of-order-sell：userId=${user} productCode=${product}"
  info "先发送 SELL 40.00（eventTime=${t_sell}），再发送 BUY 100.00（eventTime=${t_buy}，更早但更晚到达）"
  info "预期：卖出先到挂起（不出现负份额、看板暂不显示持仓）；买入到达后按 (eventTime,eventId) 重放，最终份额 = 100.00 - 40.00 = 60.00"
  post_ok "步骤 1：先发 SELL 40.00" "/api/v1/events/share-change" "$(share_json "$e_sell" "$t_sell" "$user" "$order_sell" "$product" SELL 40.00)" "$e_sell" false
  wait_dashboard "$user" "d.get('dataUpdatedAt') not in (None, '') and not any(h.get('productCode') == '${product}' for h in d.get('holdings', []))" "卖出先到已处理：看板不显示该持仓（挂起中，无负份额）"
  if fetch_dashboard "$user"; then
    assert_eq "$(dash_eval "d.get('totalHoldingAmount')")" "0.00" "卖出挂起期间 totalHoldingAmount"
    assert_eq "$(dash_eval "any(h.get('productCode') == '${product}' and float(h.get('shares', '0')) < 0 for h in d.get('holdings', []))")" "false" "不存在负份额持仓"
  fi
  print_dashboard "$user" "卖出先到（挂起）时的看板"
  post_ok "步骤 2：补发更早 eventTime 的 BUY 100.00" "/api/v1/events/share-change" "$(share_json "$e_buy" "$t_buy" "$user" "$order_buy" "$product" BUY 100.00)" "$e_buy" false
  wait_dashboard "$user" "any(h.get('productCode') == '${product}' and h.get('shares') == '60.00' for h in d.get('holdings', []))" "买入后乱序重放收敛：最终份额 60.00（100.00 - 40.00）"
  post_ok "步骤 3：附带净值 NAV 2.0000" "/api/v1/events/nav" "$(nav_json "$e_nav" "$(iso_time 6)" "$product" 2.0000)" "$e_nav" false
  wait_dashboard "$user" "any(h.get('productCode') == '${product}' and h.get('shares') == '60.00' and h.get('nav') == '2.0000' and h.get('holdingAmount') == '120.00' for h in d.get('holdings', []))" "看板最终一致：份额 60.00、净值 2.0000、持仓金额 120.00"
  if fetch_dashboard "$user"; then
    assert_eq "$(dash_eval "[h.get('shares') for h in d.get('holdings', []) if h.get('productCode') == '${product}'][0]")" "60.00" "最终份额"
  fi
  print_dashboard "$user" "out-of-order-sell 看板结果"
}

# ======================================================================
# 场景 4：status-gap —— 缺失中间状态 PAYING：先等待不前跳，补齐后继续回放
# ======================================================================
scenario_status_gap() {
  local user="${USER_ID:-sim_u_${RUN_TAG}_gap}"
  local product="F_SIM_${RUN_TAG}_gap"
  local order="ord_sim_${RUN_TAG}_gap"
  local t0 t1 t2 e1 e2 e3
  t0="$(iso_time 0)"; t1="$(iso_time 1)"; t2="$(iso_time 2)"
  e1="$(next_event_id gap)"; e2="$(next_event_id gap)"; e3="$(next_event_id gap)"
  step "场景 status-gap：userId=${user} orderId=${order}"
  info "PURCHASE(eventTime=${t0}) → PAY_SUCCESS(eventTime=${t2}，缺失 PAYING) → 补发 PAYING(eventTime=${t1})"
  info "预期：缺中间态时保持最近生效状态 PURCHASE（不前跳、不报错）；补齐 PAYING 后按发生时间重放至 PAY_SUCCESS"
  post_ok "步骤 1：PURCHASE" "/api/v1/events/order-status" "$(order_status_json "$e1" "$t0" "$user" "$order" "$product" PURCHASE)" "$e1" false
  wait_dashboard "$user" "any(o.get('orderId') == '${order}' and o.get('statusCode') == 'PURCHASE' for o in d.get('recentOrders', []))" "PURCHASE 已生效"
  post_ok "步骤 2：PAY_SUCCESS（跳过 PAYING，制造状态缺口）" "/api/v1/events/order-status" "$(order_status_json "$e2" "$t2" "$user" "$order" "$product" PAY_SUCCESS)" "$e2" false
  info "等待读模型处理该事件（约 2s）后检查：状态应仍为 PURCHASE（等待缺失的 PAYING，不前跳）"
  sleep 2
  wait_dashboard "$user" "any(o.get('orderId') == '${order}' and o.get('statusCode') == 'PURCHASE' for o in d.get('recentOrders', []))" "状态缺口期间保持 PURCHASE，未错误前进到 PAY_SUCCESS"
  if fetch_dashboard "$user"; then
    assert_eq "$(dash_eval "[o.get('statusCode') for o in d.get('recentOrders', []) if o.get('orderId') == '${order}'][0]")" "PURCHASE" "缺口期间订单状态"
  fi
  print_dashboard "$user" "status-gap 缺口期间看板"
  post_ok "步骤 3：补发 PAYING（eventTime 介于 PURCHASE 与 PAY_SUCCESS 之间）" "/api/v1/events/order-status" "$(order_status_json "$e3" "$t1" "$user" "$order" "$product" PAYING)" "$e3" false
  wait_dashboard "$user" "any(o.get('orderId') == '${order}' and o.get('statusCode') == 'PAY_SUCCESS' and o.get('statusName') == '支付成功' for o in d.get('recentOrders', []))" "补齐 PAYING 后自动继续回放：最终状态 PAY_SUCCESS（支付成功）"
  if fetch_dashboard "$user"; then
    assert_eq "$(dash_eval "[o.get('statusCode') for o in d.get('recentOrders', []) if o.get('orderId') == '${order}'][0]")" "PAY_SUCCESS" "补齐后订单状态"
  fi
  print_dashboard "$user" "status-gap 补齐后看板结果"
}

# ======================================================================
# 场景 5：old-nav —— 先发新净值，再发 eventTime 更早的旧净值，旧值不得覆盖新值
# ======================================================================
scenario_old_nav() {
  local user="${USER_ID:-sim_u_${RUN_TAG}_nav}"
  local product="F_SIM_${RUN_TAG}_nav"
  local order="ord_sim_${RUN_TAG}_nav"
  local t_new t_old new_nav_time e_buy e_new e_old new_nav_json
  t_new="$(iso_time 1)"
  t_old="$(iso_time -60)"
  e_buy="$(next_event_id nav)"; e_new="$(next_event_id nav)"; e_old="$(next_event_id nav)"
  step "场景 old-nav：userId=${user} productCode=${product}"
  info "先发新净值 NAV 1.5000（eventTime=${t_new}），再发旧净值 NAV 2.5000（eventTime=${t_old}，更早但更晚到达）"
  info "预期：旧净值不覆盖新净值，看板保持 nav=1.5000、navTime=${t_new}"
  post_ok "步骤 1：买入份额 50.00（用于让看板展示该产品净值）" "/api/v1/events/share-change" "$(share_json "$e_buy" "$(iso_time 0)" "$user" "$order" "$product" BUY 50.00)" "$e_buy" false
  post_ok "步骤 2：发送新净值 1.5000" "/api/v1/events/nav" "$(nav_json "$e_new" "$t_new" "$product" 1.5000)" "$e_new" false
  wait_dashboard "$user" "any(h.get('productCode') == '${product}' and h.get('shares') == '50.00' and h.get('nav') == '1.5000' for h in d.get('holdings', []))" "新净值 1.5000 已生效（持仓 50.00，持仓金额 75.00）"
  post_ok "步骤 3：发送旧净值 2.5000（eventTime 早 60s）" "/api/v1/events/nav" "$(nav_json "$e_old" "$t_old" "$product" 2.5000)" "$e_old" false
  info "等待读模型处理旧净值事件（约 2s）后验证：不得覆盖为 2.5000"
  sleep 2
  wait_dashboard "$user" "any(h.get('productCode') == '${product}' and h.get('nav') == '1.5000' and h.get('navTime') == '${t_new}' and h.get('holdingAmount') == '75.00' for h in d.get('holdings', []))" "旧净值未覆盖：看板仍为 nav=1.5000、navTime=${t_new}、holdingAmount=75.00"
  if fetch_dashboard "$user"; then
    assert_eq "$(dash_eval "[h.get('nav') for h in d.get('holdings', []) if h.get('productCode') == '${product}'][0]")" "1.5000" "最终净值"
    assert_eq "$(dash_eval "[h.get('navTime') for h in d.get('holdings', []) if h.get('productCode') == '${product}'][0]")" "$t_new" "navTime（应为新净值发生时间）"
  fi
  print_dashboard "$user" "old-nav 看板结果"
}

# ======================================================================
# 入口
# ======================================================================
usage() {
  cat <<'EOF'
基金事件看板 · 上游事件模拟器

用法：
  scripts/simulator/simulate.sh <scenario>

场景：
  normal-buy         正常买入：4 条状态事件 + 份额 BUY + 净值，验证 BUY_CONFIRMED / 100.00 / 1.2345 / 123.45
  duplicate          同一事件重复发送（duplicate=false → true）+ 同 eventId 不同报文（409 EVENT_ID_CONFLICT）
  out-of-order-sell  卖出先到（较晚 eventTime）再买入后到（较早 eventTime），最终份额 60.00 且无负份额
  status-gap         先 PURCHASE、再 PAY_SUCCESS（缺 PAYING）、补发 PAYING，缺口期间保持 PURCHASE，补齐后 PAY_SUCCESS
  old-nav            新净值先到、旧净值后到，旧值不覆盖新值
  all                依次运行全部场景

环境变量：BASE_URL（默认 http://127.0.0.1:8080）、FRONTEND_URL（默认 http://localhost:5173）、
          POLL_TIMEOUT（默认 20s）、POLL_INTERVAL（默认 0.5s）、CURL_TIMEOUT（默认 10s）、USER_ID（可选，默认自动唯一）
EOF
}

main() {
  local scenario="${1:-normal-buy}"
  case "$scenario" in
    -h|--help|help) usage; exit 0 ;;
  esac
  printf '基金事件看板模拟器：BASE_URL=%s RUN_TAG=%s scenario=%s\n' "$BASE_URL" "$RUN_TAG" "$scenario"
  case "$scenario" in
    normal-buy) scenario_normal_buy ;;
    duplicate) scenario_duplicate ;;
    out-of-order-sell) scenario_out_of_order_sell ;;
    status-gap) scenario_status_gap ;;
    old-nav) scenario_old_nav ;;
    all)
      scenario_normal_buy
      scenario_duplicate
      scenario_out_of_order_sell
      scenario_status_gap
      scenario_old_nav
      ;;
    *) echo "ERROR: 未知场景 '$scenario'" >&2; usage >&2; exit 2 ;;
  esac
  echo
  echo "=============================================="
  echo "场景 '${scenario}' 完成：通过 ${PASS_COUNT} 项，失败 ${FAIL_COUNT} 项"
  if [ "$FAIL_COUNT" -gt 0 ]; then
    echo "结果：FAILED"
    exit 1
  fi
  echo "结果：PASSED"
}

main "$@"

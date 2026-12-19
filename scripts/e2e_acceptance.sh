#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
BASE_URL="${BASE_URL%/}"

PASS_COUNT=0
FAIL_COUNT=0

pass() {
  PASS_COUNT=$((PASS_COUNT + 1))
  echo "  [PASS] $1"
}

fail() {
  FAIL_COUNT=$((FAIL_COUNT + 1))
  echo "  [FAIL] $1"
}

json_get() {
  python3 -c '
import sys, json
data = json.load(sys.stdin)
path = sys.argv[1].split(".")
cur = data
for p in path:
    if isinstance(cur, list):
        cur = cur[int(p)]
    elif isinstance(cur, dict):
        cur = cur.get(p)
    else:
        cur = None
        break
print("" if cur is None else cur)
' "$1"
}

echo "================================================================"
echo " flash-trade v3.0 全链路集成验收 (V1~V16, 26 项检查)"
echo " Target: ${BASE_URL}"
echo "================================================================"

# [1] Health + DB UP + X-Request-Id
echo ""
echo ">>> [1/26] 健康检查、数据库连接、节点角色与 X-Request-Id"
HDR_FILE=$(mktemp)
BODY=$(curl -sS -D "$HDR_FILE" "${BASE_URL}/api/health")
DB_STATUS=$(echo "$BODY" | json_get "data.database")
REQ_ID=$(grep -i '^x-request-id:' "$HDR_FILE" | head -n1 | awk '{print $2}' | tr -d '\r')
rm -f "$HDR_FILE"
if [[ "$DB_STATUS" == "UP" && -n "$REQ_ID" ]]; then
  pass "GET /api/health -> database=UP, X-Request-Id=${REQ_ID}"
else
  fail "GET /api/health 异常: database=${DB_STATUS}, reqId=${REQ_ID}"
fi

# [2] SPA History mode fallback
echo ">>> [2/22] Vue History 模式路由转发（含 /profile 与 /checkin，无 # 刷新不 404）"
SPA_OK=1
for route in "/" "/events/4" "/wallet" "/auth" "/profile" "/checkin" "/organizer"; do
  CODE=$(curl -sS -o /dev/null -w "%{http_code}" "${BASE_URL}${route}")
  if [[ "$CODE" != "200" ]]; then
    fail "路由 ${route} 返回 HTTP ${CODE}（期望 200）"
    SPA_OK=0
  fi
done
if [[ "$SPA_OK" == "1" ]]; then
  pass "全部 7 个 SPA History 路由返回 HTTP 200"
fi

# [3] Events catalog + cities + FX rates
echo ">>> [3/14] 公开活动目录、城市列表与汇率接口"
EVENTS_JSON=$(curl -sS "${BASE_URL}/api/events")
CITIES_JSON=$(curl -sS "${BASE_URL}/api/events/cities")
FX_JSON=$(curl -sS "${BASE_URL}/api/fx/rates")
CATALOG_INFO=$(python3 -c '
import json, sys
events = json.loads(sys.argv[1]).get("data") or []
cities = json.loads(sys.argv[2]).get("data") or []
fx = json.loads(sys.argv[3]).get("data") or []
tier_id = ""
tier_stock = 0
for e in events:
    for t in (e.get("tiers") or []):
        if (t.get("stock") or 0) >= 5 and (t.get("limitPerUser") or 0) >= 2:
            tier_id = str(t["id"])
            tier_stock = int(t["stock"])
            break
    if tier_id:
        break
print(f"{len(events)}|{len(cities)}|{len(fx)}|{tier_id}|{tier_stock}")
' "$EVENTS_JSON" "$CITIES_JSON" "$FX_JSON")

IFS='|' read -r EV_CNT CITY_CNT FX_CNT TEST_TIER_ID INIT_STOCK <<< "$CATALOG_INFO"
if [[ "$EV_CNT" -ge 1 && "$CITY_CNT" -ge 1 && "$FX_CNT" -ge 7 && -n "$TEST_TIER_ID" ]]; then
  pass "events=${EV_CNT}, cities=${CITY_CNT}, fx=${FX_CNT}, 选中验收票档 tierId=${TEST_TIER_ID} (初始库存=${INIT_STOCK})"
else
  fail "基础目录数据不足: events=${EV_CNT}, cities=${CITY_CNT}, fx=${FX_CNT}, tierId=${TEST_TIER_ID}"
  exit 1
fi

# [4] Auth guard (401 unauthenticated, 403 non-admin)
echo ">>> [4/14] 认证与角色隔离（匿名 401、普通用户访问管理端 403）"
UNAUTH_CODE=$(curl -sS -o /dev/null -w "%{http_code}" "${BASE_URL}/api/orders")
TS=$(date +%s)
USER_A="e2e_a_${TS}"
USER_B="e2e_b_${TS}"
REG_A=$(curl -sS -X POST "${BASE_URL}/api/auth/register" -H "Content-Type: application/json" \
  -d "{\"username\":\"${USER_A}\",\"password\":\"Pass123456\",\"displayName\":\"E2E User A\"}")
TOKEN_A=$(echo "$REG_A" | json_get "data.token")
REG_B=$(curl -sS -X POST "${BASE_URL}/api/auth/register" -H "Content-Type: application/json" \
  -d "{\"username\":\"${USER_B}\",\"password\":\"Pass123456\",\"displayName\":\"E2E User B\"}")
TOKEN_B=$(echo "$REG_B" | json_get "data.token")
NON_ADMIN_CODE=$(curl -sS -o /dev/null -w "%{http_code}" -H "Authorization: Bearer ${TOKEN_A}" "${BASE_URL}/api/admin/stats")
if [[ "$UNAUTH_CODE" == "401" && -n "$TOKEN_A" && -n "$TOKEN_B" && "$NON_ADMIN_CODE" == "403" ]]; then
  pass "匿名拦截 401、普通用户注册成功、访问 /api/admin/stats 拦截 403"
else
  fail "认证隔离异常: unauth=${UNAUTH_CODE}, nonAdmin=${NON_ADMIN_CODE}, tokenLen=${#TOKEN_A}"
fi

get_tier_stock() {
  curl -sS "${BASE_URL}/api/events" | python3 -c '
import sys, json
tid = int(sys.argv[1])
for e in (json.load(sys.stdin).get("data") or []):
    for t in (e.get("tiers") or []):
        if int(t["id"]) == tid:
            print(int(t["stock"]))
            sys.exit(0)
print(-1)
' "$1"
}

# [5] Place order with CNY currency snapshot + stock decrement
echo ">>> [5/14] 下单锁库存 + 多币种汇率快照（CNY）"
IDEM_1="e2e-idem-1-${TS}"
ORD1_JSON=$(curl -sS -X POST "${BASE_URL}/api/orders" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"tierId\":${TEST_TIER_ID},\"quantity\":1,\"idempotencyKey\":\"${IDEM_1}\",\"currency\":\"CNY\"}")
ORD1_ID=$(echo "$ORD1_JSON" | json_get "data.id")
ORD1_STATUS=$(echo "$ORD1_JSON" | json_get "data.status")
ORD1_CURR=$(echo "$ORD1_JSON" | json_get "data.currency")
ORD1_MINOR=$(echo "$ORD1_JSON" | json_get "data.payAmountMinor")
STOCK_AFTER_1=$(get_tier_stock "$TEST_TIER_ID")
if [[ -n "$ORD1_ID" && "$ORD1_STATUS" == "CREATED" && "$ORD1_CURR" == "CNY" && "$ORD1_MINOR" -gt 0 && "$STOCK_AFTER_1" -eq $((INIT_STOCK - 1)) ]]; then
  pass "订单 #${ORD1_ID} 创建成功 (CNY, minor=${ORD1_MINOR}), 库存 ${INIT_STOCK} -> ${STOCK_AFTER_1}"
else
  fail "下单失败或库存/币种异常: id=${ORD1_ID}, status=${ORD1_STATUS}, curr=${ORD1_CURR}, stock=${STOCK_AFTER_1}"
fi

# [6] Idempotency duplicate rejection
echo ">>> [6/14] 幂等防重（重复 idempotencyKey 拦截且不二次扣库存）"
DUP_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST "${BASE_URL}/api/orders" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"tierId\":${TEST_TIER_ID},\"quantity\":1,\"idempotencyKey\":\"${IDEM_1}\",\"currency\":\"CNY\"}")
STOCK_AFTER_DUP=$(get_tier_stock "$TEST_TIER_ID")
if [[ "$DUP_HTTP" != "200" && "$STOCK_AFTER_DUP" -eq "$STOCK_AFTER_1" ]]; then
  pass "重复幂等键返回 HTTP ${DUP_HTTP}，库存保持 ${STOCK_AFTER_DUP} 未重复扣减"
else
  fail "幂等校验异常: http=${DUP_HTTP}, stock=${STOCK_AFTER_DUP}"
fi

# [7] IDOR protection (User B cannot access/pay/refund User A's order)
echo ">>> [7/14] 越权防护（IDOR：用户 B 操作用户 A 订单必须返回 403）"
IDOR_GET=$(curl -sS -o /dev/null -w "%{http_code}" -H "Authorization: Bearer ${TOKEN_B}" "${BASE_URL}/api/orders/${ORD1_ID}")
IDOR_PAY=$(curl -sS -o /dev/null -w "%{http_code}" -X POST -H "Authorization: Bearer ${TOKEN_B}" -H "Content-Type: application/json" \
  -d "{\"paymentNo\":\"pay-idor-${TS}\"}" "${BASE_URL}/api/orders/${ORD1_ID}/pay")
if [[ "$IDOR_GET" == "403" && "$IDOR_PAY" == "403" ]]; then
  pass "用户 B 查单 (${IDOR_GET}) 与代付 (${IDOR_PAY}) 均被严格拦截"
else
  fail "IDOR 防护异常: get=${IDOR_GET}, pay=${IDOR_PAY}"
fi

# [8] Cancel unpaid order restores stock
echo ">>> [8/14] 取消未支付订单并回补库存"
CANCEL_JSON=$(curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" "${BASE_URL}/api/orders/${ORD1_ID}/cancel")
CANCEL_STATUS=$(echo "$CANCEL_JSON" | json_get "data.status")
STOCK_AFTER_CANCEL=$(get_tier_stock "$TEST_TIER_ID")
if [[ "$CANCEL_STATUS" == "CANCELLED" && "$STOCK_AFTER_CANCEL" -eq "$INIT_STOCK" ]]; then
  pass "订单 #${ORD1_ID} 已取消，库存精准回补至 ${STOCK_AFTER_CANCEL}"
else
  fail "取消订单异常: status=${CANCEL_STATUS}, stock=${STOCK_AFTER_CANCEL} (期望 ${INIT_STOCK})"
fi

# [9] Pay order -> issue UNUSED ticket
echo ">>> [9/14] 支付出票（订单 PAID + 签发 UNUSED 二维码票码）"
ORD2_JSON=$(curl -sS -X POST "${BASE_URL}/api/orders" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"tierId\":${TEST_TIER_ID},\"quantity\":1,\"idempotencyKey\":\"e2e-idem-2-${TS}\",\"currency\":\"USD\"}")
ORD2_ID=$(echo "$ORD2_JSON" | json_get "data.id")
PAY2_JSON=$(curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"paymentNo\":\"pay-e2e-2-${TS}\"}" "${BASE_URL}/api/orders/${ORD2_ID}/pay")
PAY2_STATUS=$(echo "$PAY2_JSON" | json_get "data.status")
TKT2_JSON=$(curl -sS -H "Authorization: Bearer ${TOKEN_A}" "${BASE_URL}/api/orders/${ORD2_ID}/tickets")
TKT2_CODE=$(echo "$TKT2_JSON" | json_get "data.0.ticketCode")
TKT2_STATUS=$(echo "$TKT2_JSON" | json_get "data.0.status")
if [[ "$PAY2_STATUS" == "PAID" && -n "$TKT2_CODE" && "$TKT2_STATUS" == "UNUSED" ]]; then
  pass "订单 #${ORD2_ID} 支付成功，签发电子票 ${TKT2_CODE} (UNUSED)"
else
  fail "支付出票异常: payStatus=${PAY2_STATUS}, ticket=${TKT2_CODE}/${TKT2_STATUS}"
fi

# [10] Admin login for gate check-in & ledger verification
echo ">>> [10/14] 管理员登录"
ADMIN_JSON=$(curl -sS -X POST "${BASE_URL}/api/auth/login" -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123"}')
ADMIN_TOKEN=$(echo "$ADMIN_JSON" | json_get "data.token")
if [[ -n "$ADMIN_TOKEN" ]]; then
  pass "管理员登录成功"
else
  fail "管理员登录失败"
  exit 1
fi

# [11] Refund unused ticket -> VOID + stock restored + gate rejects VOID ticket
echo ">>> [11/14] 未使用票自助退款 -> 票作废 (VOID) + 库存回补 + 闸机拒核销"
REF2_JSON=$(curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d '{"reason":"E2E_REFUND"}' "${BASE_URL}/api/orders/${ORD2_ID}/refund")
REF2_STATUS=$(echo "$REF2_JSON" | json_get "data.status")
TKT2_AFTER=$(curl -sS -H "Authorization: Bearer ${TOKEN_A}" "${BASE_URL}/api/orders/${ORD2_ID}/tickets" | json_get "data.0.status")
STOCK_AFTER_REF=$(get_tier_stock "$TEST_TIER_ID")
VOID_CHECKIN_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST \
  -H "Authorization: Bearer ${ADMIN_TOKEN}" -H "Content-Type: application/json" \
  -d "{\"ticketCode\":\"${TKT2_CODE}\",\"gateId\":\"GATE-E2E\"}" "${BASE_URL}/api/checkin/verify")
if [[ "$REF2_STATUS" == "REFUNDED" && "$TKT2_AFTER" == "VOID" && "$STOCK_AFTER_REF" -eq "$INIT_STOCK" && "$VOID_CHECKIN_HTTP" != "200" ]]; then
  pass "退款成功 (REFUNDED)，票变 VOID，库存回补至 ${STOCK_AFTER_REF}，闸机拒核销 (HTTP ${VOID_CHECKIN_HTTP})"
else
  fail "退款或 VOID 防入场异常: ref=${REF2_STATUS}, tkt=${TKT2_AFTER}, stock=${STOCK_AFTER_REF}, gateHttp=${VOID_CHECKIN_HTTP}"
fi

# [12] Check-in once -> USED; double check-in rejected; refund after USED rejected (409)
echo ">>> [12/14] 闸机核销、防二次核销、以及核销后禁止退款互斥"
ORD3_ID=$(curl -sS -X POST "${BASE_URL}/api/orders" \
  -H "Authorization: Bearer ${TOKEN_B}" -H "Content-Type: application/json" \
  -d "{\"tierId\":${TEST_TIER_ID},\"quantity\":1,\"idempotencyKey\":\"e2e-idem-3-${TS}\",\"currency\":\"USD\"}" | json_get "data.id")
curl -sS -X POST -H "Authorization: Bearer ${TOKEN_B}" -H "Content-Type: application/json" \
  -d "{\"paymentNo\":\"pay-e2e-3-${TS}\"}" "${BASE_URL}/api/orders/${ORD3_ID}/pay" > /dev/null
TKT3_CODE=$(curl -sS -H "Authorization: Bearer ${TOKEN_B}" "${BASE_URL}/api/orders/${ORD3_ID}/tickets" | json_get "data.0.ticketCode")

CHK1_STATUS=$(curl -sS -X POST -H "Authorization: Bearer ${ADMIN_TOKEN}" -H "Content-Type: application/json" \
  -d "{\"ticketCode\":\"${TKT3_CODE}\",\"gateId\":\"GATE-E2E\"}" "${BASE_URL}/api/checkin/verify" | json_get "data.status")
CHK2_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST -H "Authorization: Bearer ${ADMIN_TOKEN}" -H "Content-Type: application/json" \
  -d "{\"ticketCode\":\"${TKT3_CODE}\",\"gateId\":\"GATE-E2E\"}" "${BASE_URL}/api/checkin/verify")
REF_USED_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST -H "Authorization: Bearer ${TOKEN_B}" -H "Content-Type: application/json" \
  -d '{"reason":"TRY_AFTER_USED"}' "${BASE_URL}/api/orders/${ORD3_ID}/refund")

if [[ "$CHK1_STATUS" == "USED" && "$CHK2_HTTP" != "200" && "$REF_USED_HTTP" == "409" ]]; then
  pass "首次核销 USED、二次核销被拒 (HTTP ${CHK2_HTTP})、核销后退票被互斥拦截 (HTTP 409)"
else
  fail "核销互斥异常: chk1=${CHK1_STATUS}, chk2=${CHK2_HTTP}, refUsed=${REF_USED_HTTP}"
fi

# [13] Append-only ledger verification
echo ">>> [13/15] 不可变财务账本对账（PAYMENT_IN + REFUND_OUT）"
LEDGER_JSON=$(curl -sS -H "Authorization: Bearer ${ADMIN_TOKEN}" "${BASE_URL}/api/admin/ledger?page=1&size=20")
LEDGER_OK=$(python3 -c '
import json, sys
data = json.loads(sys.argv[1]).get("data") or {}
items = (data.get("page") or {}).get("items") or []
types = {i.get("entryType") for i in items}
print("1" if ("PAYMENT_IN" in types and "REFUND_OUT" in types) else "0")
' "$LEDGER_JSON")
if [[ "$LEDGER_OK" == "1" ]]; then
  pass "财务账本同时记录到 PAYMENT_IN 与 REFUND_OUT 流水"
else
  fail "财务账本缺少 PAYMENT_IN 或 REFUND_OUT 流水"
fi

# [14] Outbox events verification
echo ">>> [14/15] Outbox 领域事件留痕"
OUTBOX_JSON=$(curl -sS -H "Authorization: Bearer ${ADMIN_TOKEN}" "${BASE_URL}/api/admin/outbox/events?limit=20")
OUTBOX_CNT=$(python3 -c '
import json, sys
data = json.loads(sys.argv[1]).get("data")
items = data.get("items") if isinstance(data, dict) else (data or [])
print(len(items or []))
' "$OUTBOX_JSON")
if [[ "$OUTBOX_CNT" -ge 1 ]]; then
  pass "Outbox 已记录 ${OUTBOX_CNT} 条领域事件"
else
  fail "Outbox 事件为空"
fi

# [15] V11 Multi-tenant organizer & event lifecycle
echo ">>> [15/15] V11 多租户主办方组织、草稿隔离、无票档拒发布与跨租户 403"
ORG_ID=$(curl -sS -X POST "${BASE_URL}/api/organizations" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"name\":\"E2E Org ${TS}\",\"description\":\"e2e test org\"}" | json_get "data.id")
VENUE_ID=$(curl -sS -X POST "${BASE_URL}/api/organizations/${ORG_ID}/venues" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"name\":\"E2E Livehouse ${TS}\",\"city\":\"Shenzhen\",\"capacity\":200}" | json_get "data.id")
DRAFT_ID=$(curl -sS -X POST "${BASE_URL}/api/organizations/${ORG_ID}/events" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"venueId\":${VENUE_ID},\"title\":\"E2E Draft Show ${TS}\",\"eventType\":\"concert\",\"eventTime\":\"2027-01-15T20:00:00Z\"}" | json_get "data.id")
PUB_NO_TIER_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST \
  -H "Authorization: Bearer ${TOKEN_A}" "${BASE_URL}/api/organizations/${ORG_ID}/events/${DRAFT_ID}/publish")
ORG_IDOR_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" \
  -H "Authorization: Bearer ${TOKEN_B}" "${BASE_URL}/api/organizations/${ORG_ID}/events")
curl -sS -X POST "${BASE_URL}/api/organizations/${ORG_ID}/events/${DRAFT_ID}/tiers" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d '{"tierCode":"GA","tierName":"Standard","priceCents":2500,"stock":50,"limitPerUser":4}' > /dev/null
PUB_STATUS=$(curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" \
  "${BASE_URL}/api/organizations/${ORG_ID}/events/${DRAFT_ID}/publish" | json_get "data.status")
UNPUB_STATUS=$(curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" \
  "${BASE_URL}/api/organizations/${ORG_ID}/events/${DRAFT_ID}/unpublish" | json_get "data.status")
CANCEL_EV_STATUS=$(curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" \
  "${BASE_URL}/api/organizations/${ORG_ID}/events/${DRAFT_ID}/cancel" | json_get "data.status")
if [[ -n "$ORG_ID" && -n "$VENUE_ID" && -n "$DRAFT_ID" && "$PUB_NO_TIER_HTTP" == "400" && "$ORG_IDOR_HTTP" == "403" && "$PUB_STATUS" == "LIVE" && "$UNPUB_STATUS" == "UNPUBLISHED" && "$CANCEL_EV_STATUS" == "CANCELED" ]]; then
  pass "V11 全链路通过: org=#${ORG_ID}, venue=#${VENUE_ID}, draft=#${DRAFT_ID}, 无票档拒发(400), 跨租户拦截(403), LIVE->UNPUBLISHED->CANCELED"
else
  fail "V11 主办方链路异常: org=${ORG_ID}, pubNoTier=${PUB_NO_TIER_HTTP}, idor=${ORG_IDOR_HTTP}, pub=${PUB_STATUS}, unpub=${UNPUB_STATUS}, cancel=${CANCEL_EV_STATUS}"
fi

# [16] V12 Pricing calculation (6% service fee) + Multi-tier Checkout + Buyer update + Cancel restore
echo ">>> [16/22] V12 定价引擎（6% 服务费）+ 多票档结账建单 + 购票人信息更新 + 取消回补"
QUOTE_JSON=$(curl -sS -X POST "${BASE_URL}/api/pricing/calculate" \
  -H "Content-Type: application/json" \
  -d "{\"items\":[{\"tierId\":${TEST_TIER_ID},\"quantity\":1}],\"currency\":\"USD\"}")
QUOTE_SUB=$(echo "$QUOTE_JSON" | json_get "data.subtotalCents")
QUOTE_FEE=$(echo "$QUOTE_JSON" | json_get "data.serviceFeeCents")
QUOTE_TOTAL=$(echo "$QUOTE_JSON" | json_get "data.totalUsdCents")
CHK_JSON=$(curl -sS -X POST "${BASE_URL}/api/checkout/orders" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"items\":[{\"tierId\":${TEST_TIER_ID},\"quantity\":1}],\"currency\":\"USD\",\"idempotencyKey\":\"e2e-chk-${TS}\",\"buyerName\":\"Alice QA\",\"buyerEmail\":\"alice_qa_${TS}@example.com\"}")
CHK_ORD_ID=$(echo "$CHK_JSON" | json_get "data.order.id")
UPD_BUYER=$(curl -sS -X PATCH "${BASE_URL}/api/checkout/orders/${CHK_ORD_ID}/buyer" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d '{"buyerName":"Alice Updated","buyerEmail":"alice_updated@example.com"}' | json_get "data.buyerName")
curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" "${BASE_URL}/api/orders/${CHK_ORD_ID}/cancel" > /dev/null
if [[ -n "$QUOTE_TOTAL" && "$QUOTE_TOTAL" -eq $((QUOTE_SUB + QUOTE_FEE)) && -n "$CHK_ORD_ID" && "$UPD_BUYER" == "Alice Updated" ]]; then
  pass "V12 计价 (${QUOTE_SUB}+${QUOTE_FEE}=${QUOTE_TOTAL})、结账单 #${CHK_ORD_ID} 与购票人更新通过"
else
  fail "V12 计价/结账异常: sub=${QUOTE_SUB}, fee=${QUOTE_FEE}, total=${QUOTE_TOTAL}, ord=${CHK_ORD_ID}, buyer=${UPD_BUYER}"
fi

# [17] V12 Calendar .ics export (RFC 5545)
echo ">>> [17/22] V12 活动 .ics 日历导出（RFC 5545）"
FIRST_EV_ID=$(echo "$EVENTS_JSON" | json_get "data.0.event.id")
ICS_BODY=$(curl -sS "${BASE_URL}/api/events/${FIRST_EV_ID}/calendar.ics")
if echo "$ICS_BODY" | grep -q "BEGIN:VCALENDAR" && echo "$ICS_BODY" | grep -q "BEGIN:VEVENT"; then
  pass "GET /api/events/${FIRST_EV_ID}/calendar.ics 返回合法 RFC 5545 日历流"
else
  fail "ICS 日历导出异常"
fi

# [18] V12 Organizer Insights + Cross-tenant IDOR 403
echo ">>> [18/22] V12 主办方活动销售洞察 + 跨组织 IDOR 拦截"
INSIGHT_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -H "Authorization: Bearer ${TOKEN_A}" \
  "${BASE_URL}/api/organizations/${ORG_ID}/events/${DRAFT_ID}/summary")
INSIGHT_IDOR=$(curl -sS -o /dev/null -w "%{http_code}" -H "Authorization: Bearer ${TOKEN_B}" \
  "${BASE_URL}/api/organizations/${ORG_ID}/events/${DRAFT_ID}/summary")
if [[ "$INSIGHT_HTTP" == "200" && "$INSIGHT_IDOR" == "403" ]]; then
  pass "主办方销售洞察正常返回 200，跨组织越权查数拦截 403"
else
  fail "主办方洞察异常: own=${INSIGHT_HTTP}, idor=${INSIGHT_IDOR}"
fi

# [19] Payment Gateway channels + Stripe Webhook anti-forgery 400
echo ">>> [19/22] 支付中台渠道列表 + Stripe Webhook 伪造签名 400 拦截"
CH_JSON=$(curl -sS "${BASE_URL}/api/payments/channels")
HAS_STRIPE=$(echo "$CH_JSON" | grep -c '"STRIPE"' || true)
STRIPE_BAD_SIG=$(curl -sS -o /dev/null -w "%{http_code}" -X POST "${BASE_URL}/api/payments/stripe/webhook" \
  -H "Content-Type: application/json" -H "Stripe-Signature: t=1700000000,v1=deadbeef" \
  -d '{"type":"checkout.session.completed"}')
if [[ "$HAS_STRIPE" -ge 1 && "$STRIPE_BAD_SIG" == "400" ]]; then
  pass "支付中台包含 STRIPE 插件，伪造 Stripe-Signature 严格拦截 (HTTP 400)"
else
  fail "支付中台或 Stripe 验签异常: hasStripe=${HAS_STRIPE}, badSigHttp=${STRIPE_BAD_SIG}"
fi

# [20] V13 Register with email + Email dual-login + Duplicate email 409
echo ">>> [20/22] V13 邮箱注册 + 邮箱大小写不敏感登录 + 重复邮箱 409 拦截"
EMAIL_C="e2e_c_${TS}@example.com"
REG_C_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST "${BASE_URL}/api/auth/register" \
  -H "Content-Type: application/json" \
  -d "{\"username\":\"e2e_c_${TS}\",\"password\":\"Pass123456\",\"displayName\":\"Email User\",\"email\":\"${EMAIL_C}\"}")
TOKEN_C=$(curl -sS -X POST "${BASE_URL}/api/auth/login" -H "Content-Type: application/json" \
  -d "{\"username\":\"E2E_C_${TS}@EXAMPLE.COM\",\"password\":\"Pass123456\"}" | json_get "data.token")
DUP_EMAIL_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST "${BASE_URL}/api/auth/register" \
  -H "Content-Type: application/json" \
  -d "{\"username\":\"e2e_c2_${TS}\",\"password\":\"Pass123456\",\"displayName\":\"Dup Email\",\"email\":\"${EMAIL_C}\"}")
if [[ "$REG_C_HTTP" == "200" && -n "$TOKEN_C" && "$DUP_EMAIL_HTTP" == "409" ]]; then
  pass "V13 邮箱注册、大写邮箱登录成功，重复邮箱注册被 409 拦截"
else
  fail "V13 邮箱登录链路异常: reg=${REG_C_HTTP}, tokenLen=${#TOKEN_C}, dupEmail=${DUP_EMAIL_HTTP}"
fi

# [21] V13 Profile update + XSS avatar URL rejection + Change password
echo ">>> [21/22] V13 个人中心改资料 + 恶意头像 URL 拦截 + 修改密码闭环"
BAD_AVATAR_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X PATCH "${BASE_URL}/api/auth/profile" \
  -H "Authorization: Bearer ${TOKEN_C}" -H "Content-Type: application/json" \
  -d '{"displayName":"Bad","avatarUrl":"javascript:alert(1)"}')
PROF_NAME=$(curl -sS -X PATCH "${BASE_URL}/api/auth/profile" \
  -H "Authorization: Bearer ${TOKEN_C}" -H "Content-Type: application/json" \
  -d '{"displayName":"Profile Verified","bio":"Integration test ok"}' | json_get "data.displayName")
CHG_PWD_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST "${BASE_URL}/api/auth/change-password" \
  -H "Authorization: Bearer ${TOKEN_C}" -H "Content-Type: application/json" \
  -d '{"currentPassword":"Pass123456","newPassword":"NewPass9876"}')
NEW_LOGIN_TOKEN=$(curl -sS -X POST "${BASE_URL}/api/auth/login" -H "Content-Type: application/json" \
  -d "{\"username\":\"${EMAIL_C}\",\"password\":\"NewPass9876\"}" | json_get "data.token")
if [[ "$BAD_AVATAR_HTTP" == "400" && "$PROF_NAME" == "Profile Verified" && "$CHG_PWD_HTTP" == "200" && -n "$NEW_LOGIN_TOKEN" ]]; then
  pass "V13 恶意头像拦截(400)、资料更新与改密后新密码登录全部通过"
else
  fail "V13 个人中心异常: badAvatar=${BAD_AVATAR_HTTP}, name=${PROF_NAME}, chgPwd=${CHG_PWD_HTTP}, newLogin=${#NEW_LOGIN_TOKEN}"
fi

# [22] V13 OAuth 2.0 providers + Tampered state rejection
echo ">>> [22/22] V13 OAuth 2.0 (Google/GitHub) 渠道查询 + 篡改 state 回跳防护"
OAUTH_JSON=$(curl -sS "${BASE_URL}/api/auth/oauth/providers")
HAS_GOOGLE=$(echo "$OAUTH_JSON" | grep -c '"GOOGLE"' || true)
HAS_GITHUB=$(echo "$OAUTH_JSON" | grep -c '"GITHUB"' || true)
OAUTH_BAD_LOC=$(curl -sS -D - -o /dev/null "${BASE_URL}/api/auth/oauth/google/callback?code=fake&state=tampered.sig" | grep -i '^location:' | tr -d '\r')
if [[ "$HAS_GOOGLE" -ge 1 && "$HAS_GITHUB" -ge 1 && "$OAUTH_BAD_LOC" == *"oauth_error="* ]]; then
  pass "OAuth 渠道包含 GOOGLE/GITHUB，篡改 state 被安全重定向至 oauth_error"
else
  fail "OAuth 渠道或 state 防护异常: google=${HAS_GOOGLE}, github=${HAS_GITHUB}, loc=${OAUTH_BAD_LOC}"
fi

# [23] V14 Geo-IP locale detect + Dynamic Chinese translation overlay + Chinese keyword search
echo ">>> [23/26] V14 IP 节点语系侦测 + 动态内容中文译文覆盖 + 中文搜活动"
LOC_CN_CURR=$(curl -sS -H "CF-IPCountry: CN" "${BASE_URL}/api/locale/detect" | json_get "data.suggestedCurrency")
ZH_EVENTS_JSON=$(curl -sS -H "Accept-Language: zh" "${BASE_URL}/api/events")
ZH_SEARCH_CNT=$(curl -sS -H "Accept-Language: zh" "${BASE_URL}/api/events?keyword=%E7%88%B5%E5%A3%AB" | python3 -c 'import sys,json; print(len(json.load(sys.stdin).get("data") or []))')
HAS_ZH_TITLE=$(echo "$ZH_EVENTS_JSON" | grep -c "午夜铜管" || true)
if [[ "$LOC_CN_CURR" == "CNY" && "$HAS_ZH_TITLE" -ge 1 && "$ZH_SEARCH_CNT" -ge 1 ]]; then
  pass "Geo-IP (CN->CNY)、V14 中文译文覆盖与中文搜「爵士」(命中 ${ZH_SEARCH_CNT} 场) 全部通过"
else
  fail "V14 多语言链路异常: cnCurr=${LOC_CN_CURR}, hasZhTitle=${HAS_ZH_TITLE}, zhSearch=${ZH_SEARCH_CNT}"
fi

# [24] Search suggest autocomplete + weighted related events
echo ">>> [24/26] 搜索栏热词联想 (/api/events/suggest) + 详情页加权相关推荐 (/related)"
SUG_HOT_CNT=$(curl -sS -H "Accept-Language: zh" "${BASE_URL}/api/events/suggest?q=jazz" | python3 -c 'import sys,json; d=json.load(sys.stdin).get("data") or {}; print(len(d.get("hotKeywords") or []))')
REL_CNT=$(curl -sS "${BASE_URL}/api/events/${FIRST_EV_ID}/related?limit=4" | python3 -c 'import sys,json; print(len(json.load(sys.stdin).get("data") or []))')
if [[ "$SUG_HOT_CNT" -ge 5 && "$REL_CNT" -ge 1 ]]; then
  pass "搜索热词联想 (${SUG_HOT_CNT} 个热词) 与加权相关推荐 (${REL_CNT} 场) 正常"
else
  fail "搜索联想或相关推荐异常: hot=${SUG_HOT_CNT}, rel=${REL_CNT}"
fi

# [25] V15 Atomic ticket transfer + old code invalidation + post-transfer refund 409 block
echo ">>> [25/26] V15 电子票安全转赠（原票作废 TRANSFERRED + 好友获新码 + 转赠后禁退票 409）"
ORD_TR_ID=$(curl -sS -X POST "${BASE_URL}/api/orders" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"tierId\":${TEST_TIER_ID},\"quantity\":1,\"idempotencyKey\":\"e2e-tr-${TS}\",\"currency\":\"USD\"}" | json_get "data.id")
curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"paymentNo\":\"pay-tr-${TS}\"}" "${BASE_URL}/api/orders/${ORD_TR_ID}/pay" > /dev/null
SRC_TKT_ID=$(curl -sS -H "Authorization: Bearer ${TOKEN_A}" "${BASE_URL}/api/orders/${ORD_TR_ID}/tickets" | json_get "data.0.id")
TR_RES=$(curl -sS -X POST "${BASE_URL}/api/tickets/${SRC_TKT_ID}/transfer" \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d "{\"recipient\":\"${USER_B}\",\"note\":\"E2E Gift\"}")
NEW_TKT_CODE=$(echo "$TR_RES" | json_get "data.newTicketCode")
REF_AFTER_TR_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST \
  -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
  -d '{"reason":"TRY_AFTER_TRANSFER"}' "${BASE_URL}/api/orders/${ORD_TR_ID}/refund")
if [[ -n "$NEW_TKT_CODE" && "$REF_AFTER_TR_HTTP" == "409" ]]; then
  pass "V15 转赠成功，好友获新票码 ${NEW_TKT_CODE}，原买家转赠后再申请退款被 409 拦截"
else
  fail "V15 转赠或退票互斥异常: newCode=${NEW_TKT_CODE}, refAfterTr=${REF_AFTER_TR_HTTP}"
fi

# [26] V16 Visual venue seat map hold + concurrent conflict 409 + cancel auto-release
echo ">>> [26/26] V16 场馆可视化选座（锁座 -> 二次抢同座 409 -> 取消订单自动释放回 AVAILABLE）"
SEAT_TARGET=$(curl -sS "${BASE_URL}/api/events" | python3 -c '
import sys, json, urllib.request
base = sys.argv[1]
for e in (json.load(sys.stdin).get("data") or []):
    ev_id = e["event"]["id"]
    if e["event"].get("eventType") in ("concert", "theater", "conference"):
        with urllib.request.urlopen(f"{base}/api/events/{ev_id}/seats", timeout=15) as r:
            seats = json.loads(r.read().decode()).get("data") or []
        avail = [s for s in seats if s.get("status") == "AVAILABLE"]
        if avail:
            print(f"{ev_id}|{avail[0][\"id\"]}|{avail[0][\"seatLabel\"]}")
            sys.exit(0)
print("||")
' "${BASE_URL}")
IFS='|' read -r SEAT_EV_ID SEAT_ID SEAT_LABEL <<< "$SEAT_TARGET"
if [[ -n "$SEAT_EV_ID" && -n "$SEAT_ID" ]]; then
  SEAT_ORD_ID=$(curl -sS -X POST "${BASE_URL}/api/events/${SEAT_EV_ID}/seats/checkout" \
    -H "Authorization: Bearer ${TOKEN_A}" -H "Content-Type: application/json" \
    -d "{\"seatIds\":[${SEAT_ID}],\"currency\":\"USD\",\"idempotencyKey\":\"e2e-seat-${TS}\"}" | json_get "data.order.id")
  SEAT_CONFLICT_HTTP=$(curl -sS -o /dev/null -w "%{http_code}" -X POST "${BASE_URL}/api/events/${SEAT_EV_ID}/seats/checkout" \
    -H "Authorization: Bearer ${TOKEN_B}" -H "Content-Type: application/json" \
    -d "{\"seatIds\":[${SEAT_ID}],\"currency\":\"USD\",\"idempotencyKey\":\"e2e-seat-b-${TS}\"}")
  curl -sS -X POST -H "Authorization: Bearer ${TOKEN_A}" "${BASE_URL}/api/orders/${SEAT_ORD_ID}/cancel" > /dev/null
  SEAT_AFTER_STATUS=$(curl -sS "${BASE_URL}/api/events/${SEAT_EV_ID}/seats" | python3 -c '
import sys, json
sid = int(sys.argv[1])
for s in (json.load(sys.stdin).get("data") or []):
    if int(s["id"]) == sid:
        print(s["status"])
        sys.exit(0)
print("")
' "$SEAT_ID")
  if [[ -n "$SEAT_ORD_ID" && "$SEAT_CONFLICT_HTTP" == "409" && "$SEAT_AFTER_STATUS" == "AVAILABLE" ]]; then
    pass "V16 选座闭环通过: 活动 #${SEAT_EV_ID} 座位 ${SEAT_LABEL} 锁单 #${SEAT_ORD_ID}，他人抢同座被 409 拦截，取消后自动释放为 AVAILABLE"
  else
    fail "V16 选座锁座异常: ord=${SEAT_ORD_ID}, conflict=${SEAT_CONFLICT_HTTP}, after=${SEAT_AFTER_STATUS}"
  fi
else
  fail "V16 未找到带可视化座位图的演出"
fi

echo ""
echo "================================================================"
echo " 验收汇总: PASS=${PASS_COUNT} / FAIL=${FAIL_COUNT} (Total=26)"
echo "================================================================"
if [[ "$FAIL_COUNT" -gt 0 ]]; then
  exit 1
fi

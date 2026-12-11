#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
CSV_FILE="${1:-scripts/sample_dirty_events.csv}"

echo "=== [1/5] 登入管理員帳號 (admin / admin123) ==="
LOGIN_JSON=$(curl -sS -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123"}')

TOKEN=$(printf '%s' "$LOGIN_JSON" | python3 -c '
import sys, json
res = json.load(sys.stdin)
assert res.get("code") == 200, f"登入失敗: {res}"
print(res["data"]["token"])
')
echo "成功取得 ADMIN Token（長度 ${#TOKEN}）"

echo ""
echo "=== [2/5] 上傳髒資料 CSV: ${CSV_FILE} ==="
BATCH_JSON=$(curl -sS -X POST "${BASE_URL}/api/admin/imports/events" \
  -H "Authorization: Bearer ${TOKEN}" \
  -F "file=@${CSV_FILE}")
printf '%s\n' "$BATCH_JSON" | python3 -m json.tool

BATCH_ID=$(printf '%s' "$BATCH_JSON" | python3 -c '
import sys, json
print(json.load(sys.stdin)["data"]["id"])
')

echo ""
echo "=== [3/5] 查詢批次 #${BATCH_ID} 被隔離的錯誤行 ==="
ERRORS_JSON=$(curl -sS -H "Authorization: Bearer ${TOKEN}" \
  "${BASE_URL}/api/admin/imports/${BATCH_ID}/errors")
printf '%s\n' "$ERRORS_JSON" | python3 -m json.tool

ERR_ID=$(printf '%s' "$ERRORS_JSON" | python3 -c '
import sys, json
rows = json.load(sys.stdin)["data"]
if not rows:
    print("")
else:
    bad_price = [r for r in rows if r.get("externalId") == "csv-demo-bad-price"]
    target = bad_price[0] if bad_price else rows[0]
    print(target["id"])
')

if [ -n "$ERR_ID" ]; then
  echo ""
  echo "=== [4/5] 修復錯誤行 #${ERR_ID}（priceCents: -100 -> 28000）並重試 ==="
  curl -sS -X POST "${BASE_URL}/api/admin/imports/errors/${ERR_ID}/retry" \
    -H "Authorization: Bearer ${TOKEN}" \
    -H "Content-Type: application/json" \
    -d '{
      "externalId": "csv-demo-bad-price",
      "title": "價格異常測試場",
      "eventType": "concert",
      "performer": "測試藝人",
      "venueName": "Livehouse",
      "city": "Shenzhen",
      "eventTime": "2026-12-21T20:00:00Z",
      "tierCode": "STD",
      "tierName": "普通區",
      "priceCents": 28000,
      "stock": 50,
      "limitPerUser": 2
    }' | python3 -m json.tool
else
  echo ""
  echo "=== [4/5] 本批資料無錯行，跳過單行重試 ==="
fi

echo ""
echo "=== [5/5] 直接查詢 PostgreSQL 真實資料表 ==="
docker compose exec -T db psql -U dev -d flashtrade -c \
  "SELECT id, file_name, total_rows, success_rows, duplicate_rows, error_rows, status FROM import_batches ORDER BY id DESC LIMIT 5;"
docker compose exec -T db psql -U dev -d flashtrade -c \
  "SELECT id, batch_id, row_num, external_id, status, error_message FROM import_row_errors WHERE batch_id = ${BATCH_ID} ORDER BY id;"

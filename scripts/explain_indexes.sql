-- FlashTrade 核心查詢索引命中驗證（在本地 Docker PostgreSQL 執行）
-- 用法：docker compose exec -T db psql -U dev -d flashtrade < scripts/explain_indexes.sql

\echo '=== 1. 超時關單部分索引 idx_orders_expire_created ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT id
FROM orders
WHERE status = 'CREATED' AND expire_at <= NOW()
ORDER BY expire_at ASC
LIMIT 50;

\echo '=== 2. Outbox 本地消息表待發部分索引 idx_outbox_pending ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, event_type, status
FROM outbox_events
WHERE status = 'PENDING' AND next_retry_at <= NOW()
ORDER BY next_retry_at ASC, id ASC
LIMIT 20;

\echo '=== 3. 使用者歷史訂單複合索引 idx_orders_user_time ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, status, total_cents, created_at
FROM orders
WHERE user_id = 1
ORDER BY created_at DESC
LIMIT 50;

\echo '=== 4. 依訂單查電子票索引 idx_tickets_order ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, ticket_code, status
FROM tickets
WHERE order_id = 1
ORDER BY id ASC;

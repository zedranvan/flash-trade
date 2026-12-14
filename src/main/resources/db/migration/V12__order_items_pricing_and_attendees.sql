-- V12: 多票檔訂單明細表（order_items）、費用拆解欄位與持票人資訊

CREATE TABLE IF NOT EXISTS order_items (
    id                BIGSERIAL PRIMARY KEY,
    order_id          BIGINT NOT NULL REFERENCES orders(id) ON DELETE RESTRICT,
    tier_id           BIGINT NOT NULL REFERENCES ticket_tiers(id),
    quantity          INT    NOT NULL CHECK (quantity > 0),
    unit_price_cents  INT    NOT NULL CHECK (unit_price_cents >= 0),
    service_fee_cents INT    NOT NULL DEFAULT 0 CHECK (service_fee_cents >= 0),
    line_total_cents  INT    NOT NULL CHECK (line_total_cents >= 0),
    UNIQUE (order_id, tier_id)
    );

CREATE INDEX IF NOT EXISTS idx_order_items_order
    ON order_items (order_id);

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS subtotal_cents    INT NOT NULL DEFAULT 0 CHECK (subtotal_cents >= 0),
    ADD COLUMN IF NOT EXISTS service_fee_cents INT NOT NULL DEFAULT 0 CHECK (service_fee_cents >= 0),
    ADD COLUMN IF NOT EXISTS buyer_name        VARCHAR(80),
    ADD COLUMN IF NOT EXISTS buyer_email       VARCHAR(160);

ALTER TABLE tickets
    ADD COLUMN IF NOT EXISTS order_item_id  BIGINT REFERENCES order_items(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS attendee_name  VARCHAR(80),
    ADD COLUMN IF NOT EXISTS attendee_email VARCHAR(160);

-- 回填既有舊訂單：每張舊單補齊 subtotal_cents 並生成 1 筆 order_items 明細
UPDATE orders
SET subtotal_cents = total_cents + discount_cents
WHERE subtotal_cents = 0 AND (total_cents > 0 OR discount_cents > 0);

INSERT INTO order_items (order_id, tier_id, quantity, unit_price_cents, service_fee_cents, line_total_cents)
SELECT o.id, o.tier_id, o.quantity, t.price_cents, 0, o.total_cents
FROM orders o
JOIN ticket_tiers t ON t.id = o.tier_id
ON CONFLICT (order_id, tier_id) DO NOTHING;

UPDATE tickets tk
SET order_item_id = oi.id
FROM order_items oi
WHERE tk.order_item_id IS NULL
  AND oi.order_id = tk.order_id
  AND oi.tier_id = tk.tier_id;
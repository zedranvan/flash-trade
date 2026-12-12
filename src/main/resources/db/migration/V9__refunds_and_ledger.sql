-- V9: 已支付訂單退款欄位 + 不可變資金流水帳本（Append-Only Ledger）

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS refunded_at   TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS refund_reason VARCHAR(255);

CREATE TABLE IF NOT EXISTS ledger_entries (
    id           BIGSERIAL PRIMARY KEY,
    order_id     BIGINT        NOT NULL REFERENCES orders(id) ON DELETE RESTRICT,
    user_id      BIGINT        NOT NULL,
    entry_type   VARCHAR(24)   NOT NULL,
    usd_cents    BIGINT        NOT NULL,
    currency     VARCHAR(10)   NOT NULL DEFAULT 'USD',
    fx_rate      NUMERIC(18,6) NOT NULL DEFAULT 1.000000,
    amount_minor BIGINT        NOT NULL,
    reference_no VARCHAR(128),
    note         VARCHAR(255),
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_ledger_entry_type CHECK (entry_type IN ('PAYMENT_IN', 'REFUND_OUT'))
);

CREATE INDEX IF NOT EXISTS idx_ledger_order_time
    ON ledger_entries (order_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_ledger_created
    ON ledger_entries (created_at DESC, id DESC);

-- V8: Transactional Outbox 本地消息表 + 第三方支付 Webhook 防重放與對帳審計表

CREATE TABLE IF NOT EXISTS outbox_events (
    id             BIGSERIAL PRIMARY KEY,
    aggregate_type VARCHAR(32) NOT NULL,
    aggregate_id   VARCHAR(64) NOT NULL,
    event_type     VARCHAR(64) NOT NULL,
    payload        TEXT        NOT NULL,
    status         VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    retry_count    INT         NOT NULL DEFAULT 0,
    max_retries    INT         NOT NULL DEFAULT 5,
    next_retry_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_error     TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    processed_at   TIMESTAMPTZ,
    CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING', 'PROCESSED', 'DEAD_LETTER'))
);

CREATE INDEX IF NOT EXISTS idx_outbox_pending
    ON outbox_events (next_retry_at ASC, id ASC)
    WHERE status = 'PENDING';

CREATE INDEX IF NOT EXISTS idx_outbox_created
    ON outbox_events (created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS payment_webhooks (
    id              BIGSERIAL PRIMARY KEY,
    webhook_id      VARCHAR(128) NOT NULL UNIQUE,
    order_id        BIGINT       NOT NULL,
    payment_no      VARCHAR(128) NOT NULL,
    event_type      VARCHAR(64)  NOT NULL,
    handling_result VARCHAR(40)  NOT NULL,
    raw_payload     TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_payment_webhooks_order
    ON payment_webhooks (order_id, created_at DESC);

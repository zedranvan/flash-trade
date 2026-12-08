-- 雲端啟動自動冪等建表（CREATE TABLE/INDEX IF NOT EXISTS）
CREATE TABLE IF NOT EXISTS events (
    id            BIGSERIAL PRIMARY KEY,
    external_id   VARCHAR(64) NOT NULL UNIQUE,
    title         VARCHAR(200) NOT NULL,
    event_type    VARCHAR(32) NOT NULL DEFAULT 'concert',
    performer     VARCHAR(120) NOT NULL,
    venue_name    VARCHAR(150) NOT NULL,
    city          VARCHAR(100) NOT NULL,
    event_time    TIMESTAMPTZ NOT NULL,
    source_url    TEXT,
    accent_color  VARCHAR(16) DEFAULT '#2e405b',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS ticket_tiers (
    id              BIGSERIAL PRIMARY KEY,
    event_id        BIGINT NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    tier_code       VARCHAR(32) NOT NULL,
    tier_name       VARCHAR(80) NOT NULL,
    price_cents     INT NOT NULL CHECK (price_cents >= 0),
    stock           INT NOT NULL CHECK (stock >= 0),
    limit_per_user  INT NOT NULL DEFAULT 2 CHECK (limit_per_user > 0),
    UNIQUE (event_id, tier_code)
);

CREATE TABLE IF NOT EXISTS orders (
    id               BIGSERIAL PRIMARY KEY,
    user_id          BIGINT NOT NULL,
    tier_id          BIGINT NOT NULL REFERENCES ticket_tiers(id),
    quantity         INT NOT NULL CHECK (quantity > 0),
    total_cents      INT NOT NULL CHECK (total_cents >= 0),
    status           VARCHAR(20) NOT NULL DEFAULT 'CREATED',
    idempotency_key  VARCHAR(64) NOT NULL UNIQUE,
    payment_no       VARCHAR(64) UNIQUE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expire_at        TIMESTAMPTZ NOT NULL,
    paid_at          TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS user_ticket_limits (
    user_id        BIGINT NOT NULL,
    tier_id        BIGINT NOT NULL REFERENCES ticket_tiers(id),
    purchased_qty  INT NOT NULL DEFAULT 0 CHECK (purchased_qty >= 0),
    PRIMARY KEY (user_id, tier_id)
);

CREATE TABLE IF NOT EXISTS tickets (
    id           BIGSERIAL PRIMARY KEY,
    order_id     BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    user_id      BIGINT NOT NULL,
    tier_id      BIGINT NOT NULL REFERENCES ticket_tiers(id),
    ticket_code  VARCHAR(32) NOT NULL UNIQUE,
    status       VARCHAR(20) NOT NULL DEFAULT 'UNUSED',
    gate_id      VARCHAR(32),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    verified_at  TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_orders_expire_created
    ON orders (expire_at) WHERE status = 'CREATED';

CREATE INDEX IF NOT EXISTS idx_orders_user_time
    ON orders (user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_orders_tier_status_time
    ON orders (tier_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_tickets_order
    ON tickets (order_id);

CREATE INDEX IF NOT EXISTS idx_tickets_tier_status_verified
    ON tickets (tier_id, status, verified_at DESC);

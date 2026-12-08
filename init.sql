-- ============================================================
-- Flash-Trade Ticketing System Schema (PostgreSQL 16)
-- SPU (events) -> SKU (ticket_tiers) -> Orders -> User Limits
-- ============================================================

DROP TABLE IF EXISTS tickets CASCADE;
DROP TABLE IF EXISTS user_ticket_limits CASCADE;
DROP TABLE IF EXISTS orders CASCADE;
DROP TABLE IF EXISTS ticket_tiers CASCADE;
DROP TABLE IF EXISTS events CASCADE;

-- 1. 演出場次表（SPU：冷資料，適合 Redis 快取）
CREATE TABLE events (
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

-- 2. 票檔庫存表（SKU：熱資料，行鎖競爭收斂在單一票檔）
CREATE TABLE ticket_tiers (
    id              BIGSERIAL PRIMARY KEY,
    event_id        BIGINT NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    tier_code       VARCHAR(32) NOT NULL,
    tier_name       VARCHAR(80) NOT NULL,
    price_cents     INT NOT NULL CHECK (price_cents >= 0),
    stock           INT NOT NULL CHECK (stock >= 0),
    limit_per_user  INT NOT NULL DEFAULT 2 CHECK (limit_per_user > 0),
    UNIQUE (event_id, tier_code)
);

-- 3. 訂單表（價格快照 + 雙冪等鍵 + 狀態機 + 過期死線）
CREATE TABLE orders (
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

-- 4. 用戶限購計數表（單行行鎖防併發繞過限購）
CREATE TABLE user_ticket_limits (
    user_id        BIGINT NOT NULL,
    tier_id        BIGINT NOT NULL REFERENCES ticket_tiers(id),
    purchased_qty  INT NOT NULL DEFAULT 0 CHECK (purchased_qty >= 0),
    PRIMARY KEY (user_id, tier_id)
);

-- 5. 電子票與閘機核銷表（一票一行，支付後自動出票）
CREATE TABLE tickets (
    id           BIGSERIAL PRIMARY KEY,
    order_id     BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    user_id      BIGINT NOT NULL,
    tier_id      BIGINT NOT NULL REFERENCES ticket_tiers(id),
    ticket_code  VARCHAR(32) NOT NULL UNIQUE,   -- 唯一核銷碼，例如 TKT-8F3A9C12
    status       VARCHAR(20) NOT NULL DEFAULT 'UNUSED', -- UNUSED / USED / VOID
    gate_id      VARCHAR(32),                   -- 核銷閘機編號，例如 GATE-01
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    verified_at  TIMESTAMPTZ
);

-- ============================================================
-- 索引設計（SQL 調優實戰）
-- ============================================================
CREATE INDEX idx_orders_expire_created
    ON orders (expire_at) WHERE status = 'CREATED';

CREATE INDEX idx_orders_user_time
    ON orders (user_id, created_at DESC);

CREATE INDEX idx_orders_tier_status_time
    ON orders (tier_id, status, created_at DESC);

CREATE INDEX idx_tickets_order
    ON tickets (order_id);

CREATE INDEX idx_tickets_tier_status_verified
    ON tickets (tier_id, status, verified_at DESC);

-- ============================================================
-- 初始真實種子資料（來自 SeatGeek API 真實演出）
-- ============================================================
INSERT INTO events (external_id, title, event_type, performer, venue_name, city, event_time, source_url, accent_color)
VALUES
    ('sg_18758295', 'Factory Basel - 5 Day Pass (18+)', 'concert', 'Factory Basel', 'Factory Town', 'Miami, FL', '2026-12-02T08:30:00Z', 'https://seatgeek.com/factory-basel-tickets/miami-florida-factory-town-2026-12-02-3-30-am/concert/18758295', '#1f2937'),
    ('sg_18392892', 'The Hold Steady - 4 Night Pass', 'concert', 'The Hold Steady', 'Brooklyn Bowl - NY', 'Brooklyn, NY', '2026-12-02T08:30:00Z', 'https://seatgeek.com/the-hold-steady-tickets/brooklyn-new-york-brooklyn-bowl-ny-2026-12-02-3-30-am/concert/18392892', '#482916'),
    ('sg_18549529', 'unKommon Art Week 2026 | 4-Day Pass (21+)', 'concert', 'Unkommon', 'Little River Studios - Miami', 'Miami, FL', '2026-12-02T08:30:00Z', 'https://seatgeek.com/unkommon-tickets/miami-florida-little-river-studios-miami-2026-12-02-3-30-am/concert/18549529', '#2e405b');

INSERT INTO ticket_tiers (event_id, tier_code, tier_name, price_cents, stock, limit_per_user)
SELECT id, 'GA', 'General Admission', 6800, 50, 2 FROM events WHERE external_id = 'sg_18758295'
UNION ALL
SELECT id, 'VIP', 'VIP Pass', 16800, 10, 1 FROM events WHERE external_id = 'sg_18758295'
UNION ALL
SELECT id, 'GA', 'General Admission', 7500, 40, 2 FROM events WHERE external_id = 'sg_18392892'
UNION ALL
SELECT id, 'VIP', 'VIP Pass', 18000, 8, 1 FROM events WHERE external_id = 'sg_18392892'
UNION ALL
SELECT id, 'GA', 'General Admission', 5900, 30, 2 FROM events WHERE external_id = 'sg_18549529'
UNION ALL
SELECT id, 'VIP', 'VIP Pass', 14900, 6, 1 FROM events WHERE external_id = 'sg_18549529';

-- V3: 限量優惠碼引擎 + 售罄候補排隊（對標 alf.io PromoCode 與 WaitingQueue）

CREATE TABLE IF NOT EXISTS promo_codes (
    id              BIGSERIAL PRIMARY KEY,
    code            VARCHAR(32) NOT NULL UNIQUE,
    discount_type   VARCHAR(20) NOT NULL DEFAULT 'FIXED_CENTS', -- FIXED_CENTS / PERCENT
    discount_value  INT NOT NULL CHECK (discount_value > 0),    -- FIXED_CENTS 為分；PERCENT 為 1~99
    max_uses        INT NOT NULL CHECK (max_uses > 0),
    used_count      INT NOT NULL DEFAULT 0 CHECK (used_count >= 0 AND used_count <= max_uses),
    expire_at       TIMESTAMPTZ NOT NULL,
    active          BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS promo_code_usages (
    id             BIGSERIAL PRIMARY KEY,
    promo_code_id  BIGINT NOT NULL REFERENCES promo_codes(id) ON DELETE CASCADE,
    user_id        BIGINT NOT NULL,
    order_id       BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (promo_code_id, user_id) -- 保證每個用戶對同一優惠碼最多使用 1 次
);

ALTER TABLE orders ADD COLUMN IF NOT EXISTS promo_code_id BIGINT REFERENCES promo_codes(id);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS discount_cents INT NOT NULL DEFAULT 0 CHECK (discount_cents >= 0);

CREATE TABLE IF NOT EXISTS waiting_queue (
    id                  BIGSERIAL PRIMARY KEY,
    tier_id             BIGINT NOT NULL REFERENCES ticket_tiers(id) ON DELETE CASCADE,
    user_id             BIGINT NOT NULL,
    quantity            INT NOT NULL CHECK (quantity > 0),
    status              VARCHAR(20) NOT NULL DEFAULT 'WAITING', -- WAITING / ALLOCATED / CANCELLED
    allocated_order_id  BIGINT REFERENCES orders(id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 部分索引：只索引仍在排隊的候補，退票時毫秒級撈出排第 1 名
CREATE INDEX IF NOT EXISTS idx_waiting_queue_tier_created
    ON waiting_queue (tier_id, created_at ASC) WHERE status = 'WAITING';

-- 預設種子優惠碼（方便演示與驗收）
INSERT INTO promo_codes (code, discount_type, discount_value, max_uses, expire_at)
VALUES
    ('EARLY50', 'FIXED_CENTS', 5000, 20, NOW() + INTERVAL '90 days'),
    ('VIP20OFF', 'PERCENT', 20, 10, NOW() + INTERVAL '90 days')
ON CONFLICT (code) DO NOTHING;

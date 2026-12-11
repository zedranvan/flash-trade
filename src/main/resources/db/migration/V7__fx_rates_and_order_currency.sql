-- V7: 多幣種匯率表與訂單結算匯率快照（防止匯率波動影響歷史訂單對帳與退款）
CREATE TABLE IF NOT EXISTS fx_rates (
    currency         VARCHAR(8) PRIMARY KEY,
    base_currency    VARCHAR(8) NOT NULL DEFAULT 'USD',
    rate_from_base   NUMERIC(18, 6) NOT NULL CHECK (rate_from_base > 0),
    minor_unit_scale INT NOT NULL DEFAULT 100 CHECK (minor_unit_scale IN (1, 100)),
    source           VARCHAR(32) NOT NULL DEFAULT 'SEED',
    rate_date        VARCHAR(16),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO fx_rates (currency, base_currency, rate_from_base, minor_unit_scale, source, rate_date)
VALUES
    ('USD', 'USD', 1.000000, 100, 'SEED', '2026-12-01'),
    ('CNY', 'USD', 7.240000, 100, 'SEED', '2026-12-01'),
    ('HKD', 'USD', 7.780000, 100, 'SEED', '2026-12-01'),
    ('JPY', 'USD', 151.500000, 1, 'SEED', '2026-12-01'),
    ('EUR', 'USD', 0.920000, 100, 'SEED', '2026-12-01'),
    ('SGD', 'USD', 1.340000, 100, 'SEED', '2026-12-01'),
    ('GBP', 'USD', 0.790000, 100, 'SEED', '2026-12-01')
ON CONFLICT (currency) DO NOTHING;

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS currency VARCHAR(8) NOT NULL DEFAULT 'USD',
    ADD COLUMN IF NOT EXISTS fx_rate NUMERIC(18, 6) NOT NULL DEFAULT 1.000000,
    ADD COLUMN IF NOT EXISTS pay_amount_minor BIGINT NOT NULL DEFAULT 0;

UPDATE orders
SET pay_amount_minor = total_cents
WHERE pay_amount_minor = 0 AND total_cents > 0;

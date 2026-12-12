-- V10: 資料完整性加固（外鍵、狀態 CHECK、防誤刪 RESTRICT、候補去重）與模糊搜尋 GIN 索引

-- 1. 統一保護財務/票務資料：禁止刪除訂單時連帶刪除電子票（與 ledger_entries 的 RESTRICT 保持一致）
ALTER TABLE tickets
    DROP CONSTRAINT IF EXISTS tickets_order_id_fkey,
    ADD CONSTRAINT tickets_order_id_fkey
        FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE RESTRICT;

-- 2. 狀態與角色 CHECK 約束（避免拼字錯誤或非法狀態寫入資料庫）
ALTER TABLE orders
    ADD CONSTRAINT chk_orders_status
        CHECK (status IN ('CREATED', 'PAID', 'CANCELLED', 'EXPIRED', 'REFUNDED'));

ALTER TABLE tickets
    ADD CONSTRAINT chk_tickets_status
        CHECK (status IN ('UNUSED', 'USED', 'VOID'));

ALTER TABLE waiting_queue
    ADD CONSTRAINT chk_waiting_queue_status
        CHECK (status IN ('WAITING', 'ALLOCATED', 'CANCELLED'));

ALTER TABLE users
    ADD CONSTRAINT chk_users_role
        CHECK (role IN ('USER', 'ORGANIZER', 'ADMIN'));

ALTER TABLE import_batches
    ADD CONSTRAINT chk_import_batches_status
        CHECK (status IN ('PROCESSING', 'COMPLETED', 'COMPLETED_WITH_ERRORS'));

ALTER TABLE import_row_errors
    ADD CONSTRAINT chk_import_row_errors_status
        CHECK (status IN ('PENDING', 'RESOLVED'));

-- 3. 補齊 user_id 外鍵（先以 NOT VALID 立即強制所有新寫入，若庫內無孤兒資料則自動升級為 VALID）
ALTER TABLE orders
    ADD CONSTRAINT fk_orders_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE tickets
    ADD CONSTRAINT fk_tickets_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE waiting_queue
    ADD CONSTRAINT fk_waiting_queue_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE promo_code_usages
    ADD CONSTRAINT fk_promo_code_usages_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE ledger_entries
    ADD CONSTRAINT fk_ledger_entries_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE user_ticket_limits
    ADD CONSTRAINT fk_user_ticket_limits_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT NOT VALID;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM orders t LEFT JOIN users u ON u.id = t.user_id WHERE u.id IS NULL) THEN
        ALTER TABLE orders VALIDATE CONSTRAINT fk_orders_user;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM tickets t LEFT JOIN users u ON u.id = t.user_id WHERE u.id IS NULL) THEN
        ALTER TABLE tickets VALIDATE CONSTRAINT fk_tickets_user;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM waiting_queue t LEFT JOIN users u ON u.id = t.user_id WHERE u.id IS NULL) THEN
        ALTER TABLE waiting_queue VALIDATE CONSTRAINT fk_waiting_queue_user;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM promo_code_usages t LEFT JOIN users u ON u.id = t.user_id WHERE u.id IS NULL) THEN
        ALTER TABLE promo_code_usages VALIDATE CONSTRAINT fk_promo_code_usages_user;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM ledger_entries t LEFT JOIN users u ON u.id = t.user_id WHERE u.id IS NULL) THEN
        ALTER TABLE ledger_entries VALIDATE CONSTRAINT fk_ledger_entries_user;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM user_ticket_limits t LEFT JOIN users u ON u.id = t.user_id WHERE u.id IS NULL) THEN
        ALTER TABLE user_ticket_limits VALIDATE CONSTRAINT fk_user_ticket_limits_user;
    END IF;
END $$;

-- 4. 候補排隊去重：清理潛在重複 WAITING 紀錄後建立部分唯一索引（同一用戶同一票檔僅允許 1 筆排隊中）
WITH ranked AS (
    SELECT id,
           ROW_NUMBER() OVER (PARTITION BY user_id, tier_id ORDER BY created_at ASC, id ASC) AS rn
    FROM waiting_queue
    WHERE status = 'WAITING'
)
UPDATE waiting_queue
SET status = 'CANCELLED'
WHERE id IN (SELECT id FROM ranked WHERE rn > 1);

CREATE UNIQUE INDEX IF NOT EXISTS uq_wq_user_tier_waiting
    ON waiting_queue (user_id, tier_id)
    WHERE status = 'WAITING';

-- 5. 關鍵字模糊搜尋（ILIKE '%keyword%'）Trigram GIN 索引，消除全表掃描
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX IF NOT EXISTS idx_events_title_trgm
    ON events USING gin (title gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_events_performer_trgm
    ON events USING gin (performer gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_events_venue_name_trgm
    ON events USING gin (venue_name gin_trgm_ops);

-- 6. events.updated_at 自動更新觸發器
CREATE OR REPLACE FUNCTION touch_updated_at()
RETURNS trigger AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_events_touch ON events;
CREATE TRIGGER trg_events_touch
    BEFORE UPDATE ON events
    FOR EACH ROW
    EXECUTE FUNCTION touch_updated_at();

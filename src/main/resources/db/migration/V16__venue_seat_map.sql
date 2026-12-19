-- V16: 场馆可视化选座表（支持行锁防并发撞座、15分钟锁座、取消/超时/退票自动释放）

CREATE TABLE IF NOT EXISTS event_seats (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    tier_id BIGINT NOT NULL REFERENCES ticket_tiers(id) ON DELETE CASCADE,
    section_name VARCHAR(48) NOT NULL,
    row_label VARCHAR(12) NOT NULL,
    seat_number INT NOT NULL,
    seat_label VARCHAR(24) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE',
    locked_order_id BIGINT REFERENCES orders(id) ON DELETE SET NULL,
    locked_by_user_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_event_seat_label UNIQUE (event_id, seat_label),
    CONSTRAINT chk_event_seats_status CHECK (status IN ('AVAILABLE', 'LOCKED', 'SOLD'))
);

CREATE INDEX IF NOT EXISTS idx_event_seats_event_id ON event_seats(event_id, row_label, seat_number);
CREATE INDEX IF NOT EXISTS idx_event_seats_order_id ON event_seats(locked_order_id) WHERE locked_order_id IS NOT NULL;

ALTER TABLE tickets
    ADD COLUMN IF NOT EXISTS seat_label VARCHAR(24);

-- 为所有剧场、音乐厅、峰会类活动幂等生成 6 排 × 8 座（48 座）标准场馆座位图
DO $$
DECLARE
    ev RECORD;
    low_tier_id BIGINT;
    high_tier_id BIGINT;
    r_idx INT;
    s_idx INT;
    r_label TEXT;
    target_tier BIGINT;
    sec_name TEXT;
    rows_arr TEXT[] := ARRAY['A', 'B', 'C', 'D', 'E', 'F'];
BEGIN
    FOR ev IN
        SELECT id FROM events
        WHERE event_type IN ('concert', 'theater', 'conference')
          AND status = 'LIVE'
    LOOP
        SELECT id INTO low_tier_id
        FROM ticket_tiers
        WHERE event_id = ev.id
        ORDER BY price_cents ASC, id ASC
        LIMIT 1;

        SELECT id INTO high_tier_id
        FROM ticket_tiers
        WHERE event_id = ev.id
        ORDER BY price_cents DESC, id DESC
        LIMIT 1;

        IF low_tier_id IS NOT NULL THEN
            IF high_tier_id IS NULL THEN
                high_tier_id := low_tier_id;
            END IF;

            FOR r_idx IN 1..array_length(rows_arr, 1) LOOP
                r_label := rows_arr[r_idx];
                IF r_idx <= 2 THEN
                    target_tier := high_tier_id;
                    sec_name := 'VIP Front';
                ELSE
                    target_tier := low_tier_id;
                    sec_name := 'Main Hall';
                END IF;

                FOR s_idx IN 1..8 LOOP
                    INSERT INTO event_seats (event_id, tier_id, section_name, row_label, seat_number, seat_label, status)
                    VALUES (ev.id, target_tier, sec_name, r_label, s_idx, r_label || '-' || LPAD(s_idx::TEXT, 2, '0'), 'AVAILABLE')
                    ON CONFLICT (event_id, seat_label) DO NOTHING;
                END LOOP;
            END LOOP;
        END IF;
    END LOOP;
END $$;

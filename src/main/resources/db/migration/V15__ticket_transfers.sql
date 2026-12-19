-- V15: 電子票安全轉贈審計表（原票作廢 TRANSFERRED、簽發新票碼防截圖一票多用）

ALTER TABLE tickets
    DROP CONSTRAINT IF EXISTS chk_tickets_status,
    ADD CONSTRAINT chk_tickets_status
        CHECK (status IN ('UNUSED', 'USED', 'VOID', 'TRANSFERRED'));

CREATE TABLE IF NOT EXISTS ticket_transfers (
    id BIGSERIAL PRIMARY KEY,
    source_ticket_id BIGINT NOT NULL REFERENCES tickets(id) ON DELETE RESTRICT,
    new_ticket_id BIGINT NOT NULL REFERENCES tickets(id) ON DELETE RESTRICT,
    from_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    to_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    recipient_identifier VARCHAR(160) NOT NULL,
    note VARCHAR(240),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ticket_transfers_from_user ON ticket_transfers(from_user_id);
CREATE INDEX IF NOT EXISTS idx_ticket_transfers_to_user ON ticket_transfers(to_user_id);

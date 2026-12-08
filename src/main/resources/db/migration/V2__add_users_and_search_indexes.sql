-- V2: 真實用戶認證與角色權限表 + 演出城市檢索索引
CREATE TABLE IF NOT EXISTS users (
    id             BIGSERIAL PRIMARY KEY,
    username       VARCHAR(64) NOT NULL UNIQUE,
    password_hash  VARCHAR(128) NOT NULL,
    display_name   VARCHAR(80) NOT NULL,
    role           VARCHAR(20) NOT NULL DEFAULT 'USER',  -- USER / ADMIN
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_events_city_time
    ON events (city, event_time ASC);

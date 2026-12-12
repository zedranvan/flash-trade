-- V11: 多租戶主辦方組織（Organization）、場館庫（Venue）、分類字典（Category）與活動生命週期狀態機（REQ-02 / REQ-04 / REQ-05 / REQ-06）

CREATE TABLE IF NOT EXISTS organizations (
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(120) NOT NULL,
    slug          VARCHAR(80)  NOT NULL UNIQUE,
    description   TEXT,
    owner_user_id BIGINT       NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS organization_members (
    organization_id BIGINT      NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    user_id         BIGINT      NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    role            VARCHAR(20) NOT NULL DEFAULT 'OWNER',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (organization_id, user_id),
    CONSTRAINT chk_org_member_role CHECK (role IN ('OWNER', 'ADMIN', 'FINANCE', 'CHECKIN'))
);

CREATE INDEX IF NOT EXISTS idx_org_members_user
    ON organization_members (user_id, organization_id);

CREATE TABLE IF NOT EXISTS categories (
    id         SERIAL PRIMARY KEY,
    code       VARCHAR(32) NOT NULL UNIQUE,
    name_en    VARCHAR(64) NOT NULL,
    name_zh    VARCHAR(64) NOT NULL,
    sort_order INT         NOT NULL DEFAULT 0
);

INSERT INTO categories (code, name_en, name_zh, sort_order)
VALUES
    ('concert',    'Music & Concerts',   '音乐演出', 1),
    ('festival',   'Festivals',          '音乐节',   2),
    ('livehouse',  'Livehouse',          'Livehouse', 3),
    ('theater',    'Theater & Arts',     '戏剧艺术', 4),
    ('comedy',     'Comedy & Standup',   '脱口秀喜剧', 5),
    ('exhibition', 'Exhibitions',        '艺术展览', 6),
    ('nightlife',  'Nightlife',          '夜生活派对', 7),
    ('conference', 'Tech & Conferences', '科技峰会', 8)
ON CONFLICT (code) DO NOTHING;

CREATE TABLE IF NOT EXISTS venues (
    id              BIGSERIAL PRIMARY KEY,
    organization_id BIGINT       NOT NULL REFERENCES organizations(id) ON DELETE RESTRICT,
    name            VARCHAR(150) NOT NULL,
    city            VARCHAR(100) NOT NULL,
    address         VARCHAR(255),
    capacity        INT          CHECK (capacity IS NULL OR capacity > 0),
    timezone        VARCHAR(64)  NOT NULL DEFAULT 'Asia/Shanghai',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (organization_id, name, city)
);

ALTER TABLE events
    ADD COLUMN IF NOT EXISTS organization_id BIGINT REFERENCES organizations(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS venue_id        BIGINT REFERENCES venues(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS category_id     INT    REFERENCES categories(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS status          VARCHAR(16) NOT NULL DEFAULT 'LIVE',
    ADD COLUMN IF NOT EXISTS published_at    TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS listed          BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE events
    ADD CONSTRAINT chk_events_status
        CHECK (status IN ('DRAFT', 'LIVE', 'UNPUBLISHED', 'ENDED', 'CANCELED'));

CREATE INDEX IF NOT EXISTS idx_events_org_status
    ON events (organization_id, status, event_time ASC);

CREATE INDEX IF NOT EXISTS idx_events_live_listed_time
    ON events (event_time ASC)
    WHERE status = 'LIVE' AND listed = TRUE;

-- 安全回填既有資料：建立平台官方組織、去重生成場館、掛接分類與發布時間
DO $$
DECLARE
    v_owner_id BIGINT;
    v_org_id   BIGINT;
BEGIN
    SELECT id INTO v_owner_id FROM users WHERE role = 'ADMIN' ORDER BY id ASC LIMIT 1;
    IF v_owner_id IS NULL THEN
        SELECT id INTO v_owner_id FROM users ORDER BY id ASC LIMIT 1;
    END IF;

    IF v_owner_id IS NOT NULL THEN
        INSERT INTO organizations (name, slug, description, owner_user_id)
        VALUES ('FlashTrade Official', 'flashtrade-official', 'Platform default organizer workspace', v_owner_id)
        ON CONFLICT (slug) DO NOTHING;

        SELECT id INTO v_org_id FROM organizations WHERE slug = 'flashtrade-official';

        INSERT INTO organization_members (organization_id, user_id, role)
        VALUES (v_org_id, v_owner_id, 'OWNER')
        ON CONFLICT (organization_id, user_id) DO NOTHING;

        UPDATE events
        SET organization_id = v_org_id
        WHERE organization_id IS NULL;

        INSERT INTO venues (organization_id, name, city)
        SELECT DISTINCT v_org_id, venue_name, city
        FROM events
        WHERE venue_name IS NOT NULL AND city IS NOT NULL
        ON CONFLICT (organization_id, name, city) DO NOTHING;

        UPDATE events e
        SET venue_id = v.id
        FROM venues v
        WHERE e.venue_id IS NULL
          AND v.organization_id = e.organization_id
          AND v.name = e.venue_name
          AND v.city = e.city;
    END IF;

    UPDATE events e
    SET category_id = c.id
    FROM categories c
    WHERE e.category_id IS NULL
      AND LOWER(e.event_type) = c.code;

    UPDATE events
    SET published_at = created_at
    WHERE status = 'LIVE' AND published_at IS NULL;
END $$;

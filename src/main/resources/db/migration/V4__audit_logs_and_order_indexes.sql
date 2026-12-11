-- V4: 管理員非同步操作審計日誌表 + 管理端分頁查詢複合索引
CREATE TABLE IF NOT EXISTS admin_audit_logs (
    id             BIGSERIAL PRIMARY KEY,
    operator_id    BIGINT NOT NULL,
    operator_name  VARCHAR(64) NOT NULL,
    action         VARCHAR(64) NOT NULL,
    target_type    VARCHAR(64) NOT NULL,
    target_id      VARCHAR(64),
    detail         TEXT,
    duration_ms    BIGINT NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_audit_logs_created
    ON admin_audit_logs (created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_orders_status_created_id
    ON orders (status, created_at DESC, id DESC);

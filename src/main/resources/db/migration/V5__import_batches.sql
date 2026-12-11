 CREATE TABLE IF NOT EXISTS import_batches (
        id           BIGSERIAL PRIMARY KEY,
        file_name       VARCHAR(255) NOT NULL,
        uploader_id     BIGINT NOT NULL,
        total_rows      INT NOT NULL DEFAULT 0,
        success_rows    INT NOT NULL DEFAULT 0,
        duplicate_rows  INT NOT NULL DEFAULT 0,
        error_rows      INT NOT NULL DEFAULT 0,
    status          VARCHAR(32) NOT NULL DEFAULT 'PROCESSING', -- PROCESSING / COMPLETED / COMPLETED_WITH_ERRORS
        created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );

    CREATE TABLE IF NOT EXISTS import_row_errors (
        id             BIGSERIAL PRIMARY KEY,
        batch_id       BIGINT NOT NULL REFERENCES import_batches(id) ON
        DELETE CASCADE,
        row_num        INT NOT NULL,
        external_id    VARCHAR(64),
        raw_line       TEXT NOT NULL,
        error_message  VARCHAR(500) NOT NULL,
    status         VARCHAR(20) NOT NULL DEFAULT 'PENDING', -- PENDING / RESOLVED
        resolved_at    TIMESTAMPTZ,
        created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );

    CREATE INDEX IF NOT EXISTS idx_import_errors_batch_status
        ON import_row_errors (batch_id, status, row_num ASC);
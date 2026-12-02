-- SecurePDF initial schema.
--
-- pdf_blob   : one row per distinct uploaded content (SHA-256 of the original
--              bytes). Holds the sanitized file location and the analysis so a
--              re-upload of the same file skips all processing.
-- document   : one row per upload / share link. Rows are never deleted, only
--              moved out of ACTIVE, so a UUID can never be issued twice.

CREATE TABLE pdf_blob
(
    original_sha256   VARCHAR(64) PRIMARY KEY,
    sanitized_sha256  VARCHAR(64)    NOT NULL,
    storage_key       VARCHAR(200) NOT NULL,
    original_size     BIGINT      NOT NULL,
    sanitized_size    BIGINT      NOT NULL,
    page_count        INTEGER     NOT NULL,
    pdf_version       VARCHAR(10) NOT NULL,
    risk_level        VARCHAR(20) NOT NULL,
    risk_score        INTEGER     NOT NULL,
    removed_count     INTEGER     NOT NULL,
    threat_report     JSONB       NOT NULL,
    metadata          JSONB       NOT NULL,
    scan_engine       VARCHAR(50),
    processing_millis BIGINT      NOT NULL,
    file_present      BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMPTZ NOT NULL,
    last_used_at      TIMESTAMPTZ NOT NULL,
    purged_at         TIMESTAMPTZ
);

CREATE INDEX idx_pdf_blob_present ON pdf_blob (file_present) WHERE file_present;

CREATE TABLE document
(
    id                UUID PRIMARY KEY,
    blob_sha256       VARCHAR(64)     NOT NULL REFERENCES pdf_blob (original_sha256),
    original_filename VARCHAR(255) NOT NULL,
    status            VARCHAR(20)  NOT NULL,
    password_hash     VARCHAR(255),
    one_time          BOOLEAN      NOT NULL DEFAULT FALSE,
    delete_token_hash VARCHAR(64)     NOT NULL,
    uploader_hash     VARCHAR(64),
    view_count        BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ  NOT NULL,
    expires_at        TIMESTAMPTZ  NOT NULL,
    last_viewed_at    TIMESTAMPTZ,
    closed_at         TIMESTAMPTZ,
    version           BIGINT       NOT NULL DEFAULT 0
);

CREATE INDEX idx_document_expiry ON document (expires_at) WHERE status IN ('ACTIVE', 'CONSUMED');
CREATE INDEX idx_document_blob ON document (blob_sha256);
CREATE INDEX idx_document_created ON document (created_at DESC);
CREATE INDEX idx_document_status ON document (status);

CREATE TABLE blocked_hash
(
    sha256     VARCHAR(64) PRIMARY KEY,
    reason     VARCHAR(500) NOT NULL,
    created_by VARCHAR(64)  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL
);

CREATE TABLE abuse_report
(
    id            UUID PRIMARY KEY,
    document_id   UUID         NOT NULL REFERENCES document (id),
    reason        VARCHAR(30)  NOT NULL,
    details       VARCHAR(2000),
    status        VARCHAR(20)  NOT NULL,
    reporter_hash VARCHAR(64),
    created_at    TIMESTAMPTZ  NOT NULL,
    resolved_by   VARCHAR(64),
    resolved_at   TIMESTAMPTZ,
    resolution    VARCHAR(20)
);

CREATE INDEX idx_abuse_report_status ON abuse_report (status, created_at DESC);

CREATE TABLE admin_user
(
    id                  UUID PRIMARY KEY,
    username            VARCHAR(64)  NOT NULL,
    display_name        VARCHAR(100) NOT NULL,
    password_hash       VARCHAR(255) NOT NULL,
    role                VARCHAR(20)  NOT NULL,
    enabled             BOOLEAN      NOT NULL DEFAULT TRUE,
    totp_secret         VARCHAR(64),
    totp_enabled        BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_attempts     INTEGER      NOT NULL DEFAULT 0,
    locked_until        TIMESTAMPTZ,
    must_change_password BOOLEAN     NOT NULL DEFAULT FALSE,
    last_login_at       TIMESTAMPTZ,
    created_at          TIMESTAMPTZ  NOT NULL,
    version             BIGINT       NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX uq_admin_user_username ON admin_user (LOWER(username));

CREATE TABLE audit_log
(
    id         BIGSERIAL PRIMARY KEY,
    actor      VARCHAR(64)  NOT NULL,
    action     VARCHAR(50)  NOT NULL,
    target     VARCHAR(200),
    details    VARCHAR(1000),
    ip_hash    VARCHAR(64),
    created_at TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_audit_log_created ON audit_log (created_at DESC);

CREATE TABLE app_setting
(
    key        VARCHAR(64) PRIMARY KEY,
    value      VARCHAR(500) NOT NULL,
    updated_by VARCHAR(64),
    updated_at TIMESTAMPTZ  NOT NULL
);

INSERT INTO app_setting (key, value, updated_by, updated_at)
VALUES ('uploads-enabled', 'true', 'system', NOW()),
       ('max-file-size-mb', '50', 'system', NOW()),
       ('max-pages', '2000', 'system', NOW()),
       ('default-retention-days', '7', 'system', NOW()),
       ('max-retention-days', '30', 'system', NOW());

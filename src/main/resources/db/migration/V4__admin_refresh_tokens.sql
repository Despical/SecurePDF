-- Refresh tokens move from Redis to the database so admins stay signed in across restarts.
CREATE TABLE admin_refresh_token
(
    token_hash VARCHAR(64) PRIMARY KEY,
    admin_id   UUID        NOT NULL REFERENCES admin_user (id) ON DELETE CASCADE,
    remember   BOOLEAN     NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_admin_refresh_token_admin ON admin_refresh_token (admin_id);
CREATE INDEX idx_admin_refresh_token_expires ON admin_refresh_token (expires_at);

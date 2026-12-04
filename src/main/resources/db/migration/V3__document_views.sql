-- One row per opened link, for the uploader's view history. Only the time and a rough
-- device type are kept: no IP address, no user agent.

CREATE TABLE document_view
(
    id          BIGSERIAL PRIMARY KEY,
    document_id UUID        NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    viewed_at   TIMESTAMPTZ NOT NULL,
    device      VARCHAR(10) NOT NULL
);

CREATE INDEX idx_document_view_document ON document_view (document_id, viewed_at DESC);

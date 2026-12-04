-- The uploader can remove and reorder pages for everyone with the link. The
-- blob stays untouched (other links may share it); the edited copy is a file
-- of its own, named after the document and its content hash.

ALTER TABLE document
    ADD COLUMN page_order       TEXT,
    ADD COLUMN page_file_sha256 VARCHAR(64),
    ADD COLUMN page_file_size   BIGINT;

CREATE INDEX idx_document_page_file ON document (status) WHERE page_file_sha256 IS NOT NULL;

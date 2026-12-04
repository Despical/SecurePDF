-- A link is view only unless the uploader lets visitors change its pages. A visitor who changes
-- the pages of a view only link gets their own copy, which remembers the link it came from.
ALTER TABLE document ADD COLUMN editable BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE document ADD COLUMN forked_from UUID REFERENCES document (id) ON DELETE SET NULL;
-- The pages a copy started with (comma separated): its owner can drop and move them, never get back
-- pages the original uploader had removed.
ALTER TABLE document ADD COLUMN base_pages TEXT;

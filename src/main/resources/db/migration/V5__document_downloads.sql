-- How often the file was downloaded, for the Statistics block in the viewer.
ALTER TABLE document ADD COLUMN download_count BIGINT NOT NULL DEFAULT 0;

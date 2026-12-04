-- A copy's marks (highlights, underlines...) as JSON, so everyone who opens the copy sees them.
-- Links that are not copies keep marks in each visitor's browser and leave this empty.
ALTER TABLE document ADD COLUMN marks TEXT;

-- Seconds held at the top of each rep (back extensions) or for the whole set (planks).
ALTER TABLE session_sets ADD COLUMN hold_seconds INTEGER;
ALTER TABLE session_sets ADD CONSTRAINT session_sets_hold_seconds_check CHECK (hold_seconds IS NULL OR hold_seconds BETWEEN 0 AND 3600);

-- How a set was done: the cable attachment and grip width, and whether one side worked at a time.
-- Each combination has its own progress chain, so a MAG set is never judged against a bar set.
ALTER TABLE session_sets ADD COLUMN grip VARCHAR(16);
ALTER TABLE session_sets ADD CONSTRAINT session_sets_grip_check
    CHECK (grip IN ('BAR_CLOSE', 'BAR_REGULAR', 'BAR_WIDE', 'MAG_CLOSE', 'MAG_REGULAR', 'MAG_WIDE'));
ALTER TABLE session_sets ADD COLUMN unilateral BOOLEAN NOT NULL DEFAULT FALSE;
-- Times the logged weight was moved per rep: 2 for one-side-at-a-time cable and machine sets (left, then right).
ALTER TABLE session_sets ADD COLUMN sides INTEGER NOT NULL DEFAULT 1;

ALTER TABLE exercise_history ADD COLUMN grip VARCHAR(16);
ALTER TABLE exercise_history ADD COLUMN unilateral BOOLEAN NOT NULL DEFAULT FALSE;

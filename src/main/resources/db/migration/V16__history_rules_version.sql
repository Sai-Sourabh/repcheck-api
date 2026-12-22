-- Which version of the green / yellow / red rules a row was judged with. Rows behind the current
-- version are recalculated when the server starts (see RejudgeOnStart).
ALTER TABLE exercise_history ADD COLUMN rules_version INTEGER NOT NULL DEFAULT 1;
-- The judged top set: heaviest weight with clean reps, and the clean reps at it. Null for bodyweight.
ALTER TABLE exercise_history ADD COLUMN top_set_weight_kg DOUBLE PRECISION;
ALTER TABLE exercise_history ADD COLUMN top_set_reps INTEGER;

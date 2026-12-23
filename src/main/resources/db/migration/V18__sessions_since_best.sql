-- How many sessions ago this lift's best was: 0 on a new best, null on the first log and just after a break.
ALTER TABLE exercise_history ADD COLUMN sessions_since_best INTEGER;

-- Accounts let in without a code because emails were down when they signed up. The app asks them to confirm later.
ALTER TABLE users ADD COLUMN email_to_confirm BOOLEAN NOT NULL DEFAULT FALSE;

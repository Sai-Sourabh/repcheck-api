-- Sleep comes only from a watch sync (Health Connect on Android, Apple Health via a Shortcut).
CREATE TABLE sleep_logs (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    sleep_date     DATE        NOT NULL,
    asleep_minutes INTEGER     NOT NULL CHECK (asleep_minutes BETWEEN 0 AND 1440),
    awake_minutes  INTEGER     NOT NULL DEFAULT 0,
    light_minutes  INTEGER,
    deep_minutes   INTEGER,
    rem_minutes    INTEGER,
    bed_time       TIMESTAMPTZ NOT NULL,
    wake_time      TIMESTAMPTZ NOT NULL,
    score          INTEGER     NOT NULL CHECK (score BETWEEN 0 AND 100),
    source         VARCHAR(20) NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, sleep_date)
);

-- One personal key per user, for sync clients that cannot hold a login (an iPhone Shortcut).
-- Only its SHA-256 is stored.
CREATE TABLE sync_keys (
    user_id      UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    key_hash     VARCHAR(64) NOT NULL UNIQUE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at TIMESTAMPTZ
);

-- Synced step totals replace that source's row for the day instead of adding up.
ALTER TABLE cardio_sessions ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'MANUAL';

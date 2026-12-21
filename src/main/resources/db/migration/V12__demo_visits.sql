-- Who opened the demo from the login page: the first name they typed, and when.
CREATE TABLE demo_visits (
    id         BIGSERIAL   PRIMARY KEY,
    name       VARCHAR(40) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX demo_visits_created_at ON demo_visits (created_at DESC);

-- Emails are proven with a 6-digit code: before an account exists, and to set a new password.
ALTER TABLE users ADD COLUMN email_verified_at TIMESTAMPTZ;
-- Sign-ins from before this moment no longer work. Set when the password is reset.
ALTER TABLE users ADD COLUMN sessions_valid_from TIMESTAMPTZ;

CREATE TABLE email_codes (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email      VARCHAR(255) NOT NULL,
    purpose    VARCHAR(20)  NOT NULL,
    code_hash  VARCHAR(64)  NOT NULL,
    attempts   INTEGER      NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ  NOT NULL,
    expires_at TIMESTAMPTZ  NOT NULL,
    used_at    TIMESTAMPTZ
);
CREATE INDEX idx_email_codes_email ON email_codes (email, purpose, created_at DESC);
CREATE INDEX idx_email_codes_created ON email_codes (created_at);

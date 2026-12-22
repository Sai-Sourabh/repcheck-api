-- Asked at sign-up; accounts from before this stay NULL and are asked once in the app.
ALTER TABLE users ADD COLUMN gender VARCHAR(16)
    CONSTRAINT users_gender_check CHECK (gender IN ('MALE', 'FEMALE', 'NON_BINARY'));

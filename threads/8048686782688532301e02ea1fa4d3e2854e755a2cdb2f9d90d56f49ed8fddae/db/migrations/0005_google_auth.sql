-- "Continue with Google" identities.
--
-- One Google account (the token's `sub`) maps to exactly one users row. The column
-- stays NULL for password accounts that never linked Google, so existing rows are
-- untouched and a NULL never collides.
ALTER TABLE users ADD COLUMN google_sub TEXT;

-- The database-level guard against duplicate accounts: two racing sign-ins with the
-- same Google identity cannot both create/link a user, even if the application check
-- and the write are interleaved.
CREATE UNIQUE INDEX idx_users_google_sub ON users (google_sub) WHERE google_sub IS NOT NULL;

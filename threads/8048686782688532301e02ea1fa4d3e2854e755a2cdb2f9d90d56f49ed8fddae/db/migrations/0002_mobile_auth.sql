-- Native app sessions reuse auth_sessions so that password resets and account
-- deletion revoke web and mobile sessions in one place.
--
-- Web rows keep using token_hash (the HTTP-only cookie session) and leave the
-- mobile columns NULL. Mobile rows store the rotating refresh token hash in
-- token_hash (expires_at is the refresh expiry) and a separate short-lived
-- access token in access_token_hash.
ALTER TABLE auth_sessions ADD COLUMN kind TEXT NOT NULL DEFAULT 'web';
ALTER TABLE auth_sessions ADD COLUMN access_token_hash TEXT;
ALTER TABLE auth_sessions ADD COLUMN access_expires_at TEXT;
ALTER TABLE auth_sessions ADD COLUMN previous_refresh_hash TEXT;
ALTER TABLE auth_sessions ADD COLUMN last_used_at TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS idx_auth_sessions_access_token
  ON auth_sessions(access_token_hash) WHERE access_token_hash IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_auth_sessions_previous_refresh
  ON auth_sessions(previous_refresh_hash) WHERE previous_refresh_hash IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_auth_sessions_kind ON auth_sessions(kind, user_id);

-- Local development reset.
--
-- Dropping tables works even while `wrangler dev` holds the local SQLite files open,
-- which is why this exists instead of deleting .wrangler/state on Windows.
-- Never run this against the remote (production) database.
--
--   npm run db:reset
--
-- Order does not matter because foreign keys are disabled for the duration of the script.

PRAGMA foreign_keys = OFF;

DROP TABLE IF EXISTS payment_events;
DROP TABLE IF EXISTS subscriptions;
DROP TABLE IF EXISTS plans;
DROP TABLE IF EXISTS user_achievements;
DROP TABLE IF EXISTS achievements;
DROP TABLE IF EXISTS user_quests;
DROP TABLE IF EXISTS quests;
DROP TABLE IF EXISTS user_streaks;
DROP TABLE IF EXISTS xp_ledger;
DROP TABLE IF EXISTS question_attempts;
DROP TABLE IF EXISTS question_reports;
DROP TABLE IF EXISTS practice_sessions;
DROP TABLE IF EXISTS questions;
DROP TABLE IF EXISTS categories;
DROP TABLE IF EXISTS support_requests;
DROP TABLE IF EXISTS announcements;
DROP TABLE IF EXISTS audit_logs;
DROP TABLE IF EXISTS app_config;
DROP TABLE IF EXISTS rate_limits;
DROP TABLE IF EXISTS email_tokens;
DROP TABLE IF EXISTS auth_sessions;
DROP TABLE IF EXISTS profiles;
DROP TABLE IF EXISTS users;
DROP TABLE IF EXISTS d1_migrations;

PRAGMA foreign_keys = ON;

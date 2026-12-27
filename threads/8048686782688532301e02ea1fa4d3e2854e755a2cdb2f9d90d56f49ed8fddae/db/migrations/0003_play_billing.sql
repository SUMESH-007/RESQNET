-- Google Play subscriptions.
--
-- One premium entitlement ("pro") per account, sold as two Play products
-- (interview_arena_monthly / interview_arena_yearly). The Play purchase token is
-- a bearer credential for the Google Play Developer API, so only its SHA-256 hash
-- and a short tail (for support) are stored. Renewals and cancellations arrive as
-- Real-time Developer Notifications and update the same row.
ALTER TABLE subscriptions ADD COLUMN product_id TEXT;
ALTER TABLE subscriptions ADD COLUMN purchase_token_hash TEXT;
ALTER TABLE subscriptions ADD COLUMN purchase_token_tail TEXT;
ALTER TABLE subscriptions ADD COLUMN order_id TEXT;
ALTER TABLE subscriptions ADD COLUMN platform TEXT NOT NULL DEFAULT 'none';
ALTER TABLE subscriptions ADD COLUMN auto_renewing INTEGER NOT NULL DEFAULT 0;
ALTER TABLE subscriptions ADD COLUMN cancel_at_period_end INTEGER NOT NULL DEFAULT 0;
ALTER TABLE subscriptions ADD COLUMN intro_offer_applied INTEGER NOT NULL DEFAULT 0;
ALTER TABLE subscriptions ADD COLUMN last_verified_at TEXT;

-- A Play purchase token may back exactly one account, and one account may hold
-- only one live entitlement. Both are enforced in the database, not just in code.
CREATE UNIQUE INDEX IF NOT EXISTS idx_subscriptions_token
  ON subscriptions(purchase_token_hash) WHERE purchase_token_hash IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_subscriptions_status_end
  ON subscriptions(status, current_period_end);

-- Product ids the Play Billing client asks for.
ALTER TABLE plans ADD COLUMN play_product_id TEXT;

-- The 'pro' plan already exists from 0001: update it rather than inserting a
-- duplicate primary key, then add the yearly catalog row.
UPDATE plans SET
  name = 'Arena Pro monthly',
  price_inr = 500,
  billing_interval = 'month',
  is_active = 1,
  play_product_id = 'interview_arena_monthly',
  features = '["Full practice library including premium questions","Mock interviews, aptitude, coding reasoning and communication practice","Progress analytics, quests, achievements and leaderboards","Cancel any time in Google Play"]'
 WHERE id = 'pro';

INSERT OR IGNORE INTO plans (id, name, price_inr, billing_interval, features, is_active, play_product_id) VALUES
  ('pro_yearly', 'Arena Pro yearly', 1999, 'year',
   '["Everything in the monthly plan","Billed once a year (about 167 per month)","Full practice library including premium questions","Progress analytics, quests, achievements and leaderboards"]',
   1, 'interview_arena_yearly');

UPDATE plans SET play_product_id = 'interview_arena_yearly', price_inr = 1999, is_active = 1
 WHERE id = 'pro_yearly';

UPDATE app_config SET value = '500', description = 'Arena Pro monthly price in INR'
 WHERE key = 'plan.pro_price_inr';

INSERT INTO app_config (key, value, description, updated_at) VALUES
  ('plan.pro_intro_price_inr', '250', 'First-month introductory price for eligible new subscribers', datetime('now')),
  ('plan.pro_yearly_price_inr', '1999', 'Arena Pro yearly price in INR', datetime('now')),
  ('play.monthly_product_id', 'interview_arena_monthly', 'Google Play subscription product id (monthly)', datetime('now')),
  ('play.yearly_product_id', 'interview_arena_yearly', 'Google Play subscription product id (yearly)', datetime('now')),
  ('play.package_name', 'com.interviewarena.app', 'Android application id expected on verified purchases', datetime('now')),
  ('play.intro_offer_months', '1', 'Months covered by the introductory offer', datetime('now'));

-- Interview Arena schema (Cloudflare D1 / SQLite)
-- Timestamps are ISO-8601 UTC strings. Aggregation dates use IST (UTC+05:30).
PRAGMA foreign_keys = ON;

CREATE TABLE users (
  id TEXT PRIMARY KEY,
  email TEXT NOT NULL UNIQUE COLLATE NOCASE,
  password_hash TEXT NOT NULL,
  email_verified INTEGER NOT NULL DEFAULT 0 CHECK (email_verified IN (0,1)),
  is_suspended INTEGER NOT NULL DEFAULT 0 CHECK (is_suspended IN (0,1)),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  last_login_at TEXT
);

CREATE TABLE auth_sessions (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  expires_at TEXT NOT NULL,
  created_at TEXT NOT NULL,
  ip_hash TEXT,
  user_agent TEXT
);
CREATE INDEX idx_auth_sessions_user ON auth_sessions(user_id);

CREATE TABLE email_tokens (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK (kind IN ('verify','reset')),
  token_hash TEXT NOT NULL UNIQUE,
  expires_at TEXT NOT NULL,
  used_at TEXT,
  created_at TEXT NOT NULL
);
CREATE INDEX idx_email_tokens_user_kind ON email_tokens(user_id, kind);

CREATE TABLE profiles (
  id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  display_name TEXT NOT NULL,
  avatar_url TEXT,
  education_level TEXT,
  degree TEXT,
  graduation_year INTEGER,
  target_role TEXT,
  experience_level TEXT,
  preparation_goal TEXT,
  preferred_categories TEXT NOT NULL DEFAULT '[]',
  theme TEXT NOT NULL DEFAULT 'dark' CHECK (theme IN ('dark','light','system')),
  notify_email INTEGER NOT NULL DEFAULT 1 CHECK (notify_email IN (0,1)),
  notify_quests INTEGER NOT NULL DEFAULT 1 CHECK (notify_quests IN (0,1)),
  leaderboard_visibility TEXT NOT NULL DEFAULT 'public' CHECK (leaderboard_visibility IN ('public','private')),
  onboarding_completed INTEGER NOT NULL DEFAULT 0 CHECK (onboarding_completed IN (0,1)),
  role TEXT NOT NULL DEFAULT 'user' CHECK (role IN ('user','admin')),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
CREATE INDEX idx_profiles_leaderboard ON profiles(leaderboard_visibility, display_name);

CREATE TABLE categories (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  slug TEXT NOT NULL UNIQUE,
  description TEXT NOT NULL,
  icon_key TEXT NOT NULL DEFAULT 'target',
  sort_order INTEGER NOT NULL DEFAULT 0,
  is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0,1))
);

CREATE TABLE questions (
  id TEXT PRIMARY KEY,
  category_id TEXT NOT NULL REFERENCES categories(id),
  topic TEXT NOT NULL,
  question_text TEXT NOT NULL,
  question_type TEXT NOT NULL CHECK (question_type IN ('mcq','short_text','long_text','coding','scenario')),
  difficulty TEXT NOT NULL CHECK (difficulty IN ('beginner','intermediate','advanced')),
  options TEXT,
  correct_answer TEXT,
  explanation TEXT,
  sample_answer TEXT,
  rubric TEXT,
  starter_code TEXT,
  is_premium INTEGER NOT NULL DEFAULT 0 CHECK (is_premium IN (0,1)),
  is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0,1)),
  created_by TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
CREATE INDEX idx_questions_category ON questions(category_id, is_active, difficulty);
CREATE INDEX idx_questions_premium ON questions(is_premium, is_active);
CREATE INDEX idx_questions_type ON questions(question_type, is_active);

CREATE TABLE practice_sessions (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  category_id TEXT REFERENCES categories(id),
  session_type TEXT NOT NULL CHECK (session_type IN ('practice','mock_interview','aptitude_test','coding','communication')),
  difficulty TEXT NOT NULL CHECK (difficulty IN ('beginner','intermediate','advanced','mixed')),
  question_ids TEXT NOT NULL,
  flagged_questions TEXT NOT NULL DEFAULT '[]',
  started_at TEXT NOT NULL,
  completed_at TEXT,
  status TEXT NOT NULL DEFAULT 'in_progress' CHECK (status IN ('in_progress','completed','abandoned')),
  score REAL,
  correct_count INTEGER NOT NULL DEFAULT 0,
  question_count INTEGER NOT NULL DEFAULT 0,
  duration_seconds INTEGER NOT NULL DEFAULT 0,
  report TEXT,
  created_at TEXT NOT NULL
);
CREATE INDEX idx_sessions_user ON practice_sessions(user_id, created_at DESC);
CREATE INDEX idx_sessions_status ON practice_sessions(user_id, status);

CREATE TABLE question_attempts (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  session_id TEXT NOT NULL REFERENCES practice_sessions(id) ON DELETE CASCADE,
  question_id TEXT NOT NULL REFERENCES questions(id),
  submitted_answer TEXT NOT NULL,
  score REAL NOT NULL,
  is_correct INTEGER CHECK (is_correct IN (0,1)),
  feedback TEXT,
  time_spent_seconds INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL,
  UNIQUE (session_id, question_id)
);
CREATE INDEX idx_attempts_user ON question_attempts(user_id, created_at DESC);
CREATE INDEX idx_attempts_question ON question_attempts(user_id, question_id);

CREATE TABLE xp_ledger (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  event_type TEXT NOT NULL,
  reference_id TEXT,
  amount INTEGER NOT NULL CHECK (amount > 0 AND amount <= 5000),
  idempotency_key TEXT NOT NULL UNIQUE,
  is_valid INTEGER NOT NULL DEFAULT 1 CHECK (is_valid IN (0,1)),
  metadata TEXT,
  created_at TEXT NOT NULL
);
CREATE INDEX idx_xp_user_time ON xp_ledger(user_id, is_valid, created_at DESC);
CREATE INDEX idx_xp_event ON xp_ledger(event_type, is_valid);

CREATE TABLE achievements (
  id TEXT PRIMARY KEY,
  slug TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  description TEXT NOT NULL,
  icon_key TEXT NOT NULL DEFAULT 'award',
  requirement_config TEXT NOT NULL,
  xp_reward INTEGER NOT NULL DEFAULT 0 CHECK (xp_reward >= 0),
  sort_order INTEGER NOT NULL DEFAULT 0,
  is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0,1))
);

CREATE TABLE user_achievements (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  achievement_id TEXT NOT NULL REFERENCES achievements(id) ON DELETE CASCADE,
  unlocked_at TEXT NOT NULL,
  UNIQUE (user_id, achievement_id)
);
CREATE INDEX idx_user_achievements_user ON user_achievements(user_id);

CREATE TABLE quests (
  id TEXT PRIMARY KEY,
  slug TEXT NOT NULL UNIQUE,
  title TEXT NOT NULL,
  description TEXT NOT NULL,
  quest_type TEXT NOT NULL CHECK (quest_type IN ('daily','weekly')),
  requirement_config TEXT NOT NULL,
  xp_reward INTEGER NOT NULL CHECK (xp_reward > 0),
  sort_order INTEGER NOT NULL DEFAULT 0,
  is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0,1))
);

CREATE TABLE user_quests (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  quest_id TEXT NOT NULL REFERENCES quests(id) ON DELETE CASCADE,
  period_start TEXT NOT NULL,
  progress INTEGER NOT NULL DEFAULT 0,
  target INTEGER NOT NULL,
  completed_at TEXT,
  reward_claimed_at TEXT,
  UNIQUE (user_id, quest_id, period_start)
);
CREATE INDEX idx_user_quests_period ON user_quests(user_id, period_start);

CREATE TABLE user_streaks (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  current_streak INTEGER NOT NULL DEFAULT 0,
  longest_streak INTEGER NOT NULL DEFAULT 0,
  last_qualifying_activity_date TEXT,
  updated_at TEXT NOT NULL
);

CREATE TABLE plans (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  price_inr INTEGER NOT NULL CHECK (price_inr >= 0),
  billing_interval TEXT NOT NULL CHECK (billing_interval IN ('month','year','none')),
  features TEXT NOT NULL,
  is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0,1))
);

CREATE TABLE subscriptions (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  plan_id TEXT NOT NULL REFERENCES plans(id),
  provider TEXT NOT NULL DEFAULT 'none',
  provider_subscription_id TEXT,
  status TEXT NOT NULL CHECK (status IN ('inactive','pending','active','past_due','cancelled','expired')),
  current_period_start TEXT,
  current_period_end TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (user_id, plan_id)
);
CREATE INDEX idx_subscriptions_user ON subscriptions(user_id, status);

CREATE TABLE payment_events (
  id TEXT PRIMARY KEY,
  provider TEXT NOT NULL,
  provider_event_id TEXT NOT NULL UNIQUE,
  event_type TEXT NOT NULL,
  processing_status TEXT NOT NULL CHECK (processing_status IN ('received','processed','failed','ignored')),
  amount_inr INTEGER,
  payload_summary TEXT,
  received_at TEXT NOT NULL
);

CREATE TABLE support_requests (
  id TEXT PRIMARY KEY,
  user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
  email TEXT NOT NULL,
  subject TEXT NOT NULL,
  message TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open','in_review','resolved')),
  created_at TEXT NOT NULL
);
CREATE INDEX idx_support_status ON support_requests(status, created_at DESC);

CREATE TABLE question_reports (
  id TEXT PRIMARY KEY,
  question_id TEXT NOT NULL REFERENCES questions(id) ON DELETE CASCADE,
  user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
  reason TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open','reviewed','dismissed')),
  created_at TEXT NOT NULL
);
CREATE INDEX idx_question_reports_status ON question_reports(status);

CREATE TABLE announcements (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  is_published INTEGER NOT NULL DEFAULT 0 CHECK (is_published IN (0,1)),
  published_at TEXT,
  created_by TEXT REFERENCES users(id) ON DELETE SET NULL,
  created_at TEXT NOT NULL
);

CREATE TABLE audit_logs (
  id TEXT PRIMARY KEY,
  actor_id TEXT,
  action TEXT NOT NULL,
  entity_type TEXT,
  entity_id TEXT,
  metadata TEXT,
  created_at TEXT NOT NULL
);
CREATE INDEX idx_audit_created ON audit_logs(created_at DESC);

CREATE TABLE rate_limits (
  key TEXT PRIMARY KEY,
  count INTEGER NOT NULL DEFAULT 0,
  window_start INTEGER NOT NULL
);

CREATE TABLE app_config (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL,
  description TEXT,
  updated_at TEXT NOT NULL
);

INSERT INTO app_config (key, value, description, updated_at) VALUES
  ('xp.mcq_correct', '10', 'XP per correct auto-scored answer', datetime('now')),
  ('xp.session_completed', '20', 'XP for completing a practice session', datetime('now')),
  ('xp.first_session_bonus', '25', 'One-time bonus for the first completed session', datetime('now')),
  ('plan.pro_price_inr', '199', 'Arena Pro monthly price in INR', datetime('now')),
  ('payments.enabled', 'false', 'Live payments remain disabled until configured', datetime('now'));

INSERT INTO plans (id, name, price_inr, billing_interval, features, is_active) VALUES
  ('free', 'Arena Free', 0, 'none', '["Selected free practice questions","Daily quests and weekly challenge","XP, levels and streaks","Basic readiness analytics","Weekly leaderboard"]', 1),
  ('pro', 'Arena Pro', 199, 'month', '["Full practice library including premium questions","More mock interview sessions","Advanced analytics and history","Custom practice plans","Premium challenge packs"]', 1);


/** Shared API types. Mirrors the Worker's response shapes (see worker/*.ts). */

export interface QuestionOption { key: string; text: string }

export interface Question {
  id: string;
  categoryId: string;
  categoryName: string;
  topic: string;
  questionText: string;
  questionType: "mcq" | "short_text" | "long_text" | "coding" | "scenario";
  difficulty: "beginner" | "intermediate" | "advanced";
  options: QuestionOption[];
  starterCode: string | null;
  isPremium: boolean;
}

export interface Feedback {
  mode?: string;
  correct_key?: string;
  correct_option_text?: string | null;
  explanation?: string | null;
  sample_answer?: string | null;
  score?: number;
  covered_points?: string[];
  missing_points?: string[];
  clarity?: string;
  structure?: string;
  disclaimer?: string;
  matched_keywords?: string[];
  rubric_hint?: string | null;
}

export interface Attempt {
  id: string;
  questionId: string;
  submittedAnswer: string;
  score: number;
  isCorrect: boolean | null;
  feedback: Feedback | null;
  timeSpentSeconds: number;
  createdAt: string;
}

export interface SessionReport {
  generatedAt: string;
  overallScore: number;
  categoryScores: Array<{ category: string; averageScore: number; answered: number }>;
  completeness: { answered: number; total: number };
  strongAnswers: Array<{ topic: string; question: string; score: number }>;
  areasToImprove: Array<{ topic: string; question: string; score: number }>;
  modelAnswers: Array<{ topic: string; question: string; modelAnswer: string; yourScore: number }>;
  nextSteps: string[];
  disclaimer: string;
}

export interface Session {
  id: string;
  sessionType: "practice" | "mock_interview" | "aptitude_test" | "coding" | "communication";
  difficulty: string;
  categoryId: string | null;
  status: "in_progress" | "completed" | "abandoned";
  startedAt: string;
  completedAt: string | null;
  questionCount: number;
  score: number | null;
  correctCount: number;
  durationSeconds: number;
  flagged: string[];
  report: SessionReport | null;
  questions: Question[];
  attempts: Attempt[];
}

export interface SessionSummary {
  id: string;
  sessionType: string;
  difficulty: string;
  status: string;
  score: number | null;
  correctCount: number;
  questionCount: number;
  startedAt: string;
  completedAt: string | null;
  durationSeconds: number;
  categoryName: string;
}

export interface Completion {
  alreadyCompleted?: boolean;
  sessionId: string;
  sessionType: string;
  score: number;
  correctCount: number;
  answeredCount: number;
  questionCount: number;
  durationSeconds: number;
  xpAwarded: number;
  rewards: Array<{ type: string; amount: number }>;
  totalXp: number;
  level: number;
  levelUp: boolean;
  levelProgress: { level: number; into: number; needed: number; remaining: number; percent: number };
  // Optional: an older Worker build returns a shorter summary for an already
  // scored session, and the results screen must still render it.
  streak?: { current: number; longest: number; alreadyCounted: boolean };
  newAchievements?: Array<{ slug: string; name: string; description: string; iconKey: string; xpReward: number }>;
  report: SessionReport | null;
}

/** POST /sessions/:id/complete wraps the completion summary. */
export interface CompleteResponse {
  alreadyCompleted: boolean;
  summary: Completion;
}

export interface Category {
  id: string;
  name: string;
  slug: string;
  description: string;
  iconKey: string;
  freeCount: number;
  premiumCount: number;
  premiumLockedCount: number;
  attempted: number;
  topics: Array<{ topic: string; count: number }>;
}

export interface QuestItem {
  id: string; title: string; type: "daily" | "weekly"; xpReward: number; progress: number;
  target: number; completed: boolean; claimed: boolean; period: string; description?: string; slug?: string;
}

export interface LeaderboardEntry {
  rank: number; displayName: string; level: number; xp: number; achievements: number; isYou: boolean;
}

export interface AchievementItem {
  id: string; slug: string; name: string; description: string; iconKey: string; xpReward: number;
  current: number; target: number; progressLabel: string; unlockedAt: string | null;
}

export interface DashboardData {
  greetingName: string;
  onboardingCompleted: boolean;
  totals: {
    xp: number; level: number; levelInto: number; levelNeeded: number; levelPercent: number; nextLevelXp: number;
    streak: number; bestStreak: number; practisedToday: boolean; questionsAnswered: number;
    accuracy: number | null; sessionsCompleted: number; readiness: number | null; readinessExplanation: string;
  };
  readiness: {
    score: number | null;
    components: { accuracy: number | null; coverage: number; consistency: number; recent: number | null };
    explanation: string;
    insufficient: boolean;
  };
  categories: Array<{ id: string; slug: string; name: string; attempts: number; correct: number; avgScore: number | null }>;
  recommendation: { categoryId: string; categoryName: string; reason: string; suggestedCount: number } | null;
  inProgress: { id: string; sessionType: string; questionCount: number; startedAt: string; categoryName: string } | null;
  recentSessions: Array<{
    id: string; sessionType: string; score: number | null; correctCount: number; questionCount: number;
    completedAt: string; durationSeconds: number; categoryName: string;
  }>;
  recentAchievements: Array<{ slug: string; name: string; description: string; iconKey: string; unlockedAt: string }>;
  quests: QuestItem[];
  weeklyChallenge: QuestItem | null;
  announcements: Array<{ title: string; body: string; publishedAt: string }>;
  trend: Array<{ date: string; label: string; attempts: number; correct: number; accuracy: number | null; avgScore: number | null }>;
  leaderboard: { entries: LeaderboardEntry[]; you: { rank: number; xp: number } | null; visibility: "public" | "private" };
  isNewUser: boolean;
  premium: boolean;
}

export interface AnalyticsData {
  totals: {
    xp: number; level: number; questionsAnswered: number; accuracy: number | null;
    sessionsCompleted: number; durationSeconds: number; avgScore: number | null;
    currentStreak: number; longestStreak: number;
    categoriesPractised: number; categoriesAvailable: number;
  };
  readiness: { score: number | null; components: { accuracy: number | null; coverage: number; consistency: number; recent: number | null }; explanation: string; insufficient: boolean };
  readinessWeights: Record<string, number>;
  categories: Array<{ id: string; name: string; attempts: number; correct: number; avgScore: number | null; accuracy: number | null; covered: boolean }>;
  trend: Array<{ date: string; label: string; attempts: number; correct: number; accuracy: number | null; avgScore: number | null }>;
  streakHistory: Array<{ date: string; active: boolean }>;
  strongest: { id: string; name: string } | null;
  weakest: { id: string; name: string } | null;
  improvement: {
    recentAccuracy: number | null; previousAccuracy: number | null; recentAttempts: number;
    previousAttempts: number; delta: number | null; insufficient: boolean;
  };
  xpHistory: Array<{ eventType: string; amount: number; createdAt: string }>;
  note: string;
}

export interface Profile {
  id: string; email: string; emailVerified: boolean; createdAt: string; displayName: string;
  avatarUrl: string | null; educationLevel: string | null; degree: string | null;
  graduationYear: number | null; targetRole: string | null; experienceLevel: string | null;
  preparationGoal: string | null; preferredCategories: string[];
  notifyEmail: boolean; notifyQuests: boolean; leaderboardVisibility: "public" | "private";
  onboardingCompleted: boolean; role: "user" | "admin";
  streak: { current: number; longest: number; lastDate: string | null };
  xp: number; level: number;
  levelProgress: { level: number; into: number; needed: number; remaining: number; percent: number };
  premium: boolean;
  subscription: {
    plan_id?: string; status?: string; name?: string; price_inr?: number;
    current_period_end?: string | null; product_id?: string | null;
  };
}

export interface AuthUser {
  id: string;
  email: string;
  emailVerified: boolean;
  displayName: string;
  role: "user" | "admin";
  onboardingCompleted: boolean;
  leaderboardVisibility: "public" | "private";
}

/** Server-side entitlement. The app only ever mirrors this; it never sets it. */
export interface BillingEntitlement {
  premium: boolean;
  plan: string;
  status: string;
  productId: string | null;
  currentPeriodEnd: string | null;
  autoRenewing: boolean;
  cancelAtPeriodEnd: boolean;
  lastVerifiedAt: string | null;
}

export interface BillingPlanOffer {
  id: "monthly" | "yearly";
  productId: string;
  name: string;
  priceInr: number;
  interval: "month" | "year";
  introPriceInr: number | null;
  introMonths: number;
  introEligible: boolean;
  pricePerMonthInr?: number;
  note: string;
}

export interface BillingState {
  plans: BillingPlanOffer[];
  packageName: string;
  entitlement: BillingEntitlement;
  verificationConfigured: boolean;
  storePricing: { note: string };
  paymentsLive: boolean;
}

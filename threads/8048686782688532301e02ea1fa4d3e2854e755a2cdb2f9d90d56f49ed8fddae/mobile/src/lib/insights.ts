import type { AnalyticsData, DashboardData, SessionReport, SessionSummary } from "./types.ts";

/**
 * Deterministic coaching logic over data the server already returns.
 *
 * Every function here is pure: it takes API payloads and returns a structure the
 * UI renders. Nothing is invented — when the data is too thin to say something
 * true, the functions return an explicit `insufficient` verdict so screens show
 * "Not enough data" instead of a fabricated score.
 */
export type Verdict = "strong" | "developing" | "needs-work" | "not-enough-data";

export interface ReadinessEntry {
  id: string;
  name: string;
  attempts: number;
  accuracy: number | null;
  averageScore: number | null;
  verdict: Verdict;
  /** True when the user has never practised this category. */
  untouched: boolean;
}

/** Below this many answered questions a category is not judged at all. */
const MIN_ATTEMPTS = 5;

/** Category-level strengths and weaknesses from /analytics. */
export function readinessEntries(analytics: AnalyticsData | null): ReadinessEntry[] {
  if (!analytics) return [];
  return analytics.categories
    .filter((category) => category.attempts > 0 || category.covered)
    .map((category) => {
      const basis = category.avgScore ?? category.accuracy;
      let verdict: Verdict = "not-enough-data";
      if (category.attempts >= MIN_ATTEMPTS && basis !== null) {
        verdict = basis >= 70 ? "strong" : basis >= 50 ? "developing" : "needs-work";
      }
      return {
        id: category.id,
        name: category.name,
        attempts: category.attempts,
        accuracy: category.accuracy,
        averageScore: category.avgScore,
        verdict,
        untouched: category.attempts === 0,
      };
    })
    .sort((a, b) => {
      const rank: Record<Verdict, number> = { "needs-work": 0, "not-enough-data": 1, developing: 2, strong: 3 };
      return rank[a.verdict] - rank[b.verdict] || b.attempts - a.attempts;
    });
}

export const verdictLabels: Record<Verdict, string> = {
  strong: "Strong",
  developing: "Developing",
  "needs-work": "Needs work",
  "not-enough-data": "Not enough data",
};

export interface PlanStep {
  key: string;
  title: string;
  detail: string;
  /** Route the CTA opens, so the plan is never a dead card. */
  route: string;
  done: boolean;
}

export interface TrainingPlan {
  personalised: boolean;
  steps: PlanStep[];
}

/**
 * Today's plan: at most three steps, each backed by real state — the weakest
 * category with evidence, the open daily quests, and the weekly challenge. For
 * a new user (or one with no history) it falls back to a plain starter plan and
 * says so, rather than pretending to be personalised.
 */
export function trainingPlan(dashboard: DashboardData, weakestCategoryId: string | null, weakestName: string | null): TrainingPlan {
  const steps: PlanStep[] = [];
  const openQuests = dashboard.quests.filter((quest) => !quest.claimed && !quest.completed);

  if (weakestCategoryId && weakestName) {
    steps.push({
      key: "weak",
      title: `Five questions in ${weakestName}`,
      detail: "Your lowest-scoring category with real attempts behind it. One short set moves the needle most.",
      route: "/practice?category=" + weakestCategoryId,
      done: false,
    });
  } else {
    steps.push({
      key: "starter",
      title: "Take your first five questions",
      detail: "A mixed starter set. Your answers decide what the plan recommends tomorrow.",
      route: "/practice",
      done: false,
    });
  }

  for (const quest of openQuests.slice(0, 2)) {
    steps.push({
      key: quest.id,
      title: quest.title,
      detail: quest.description ?? `${quest.progress} of ${quest.target} done · +${quest.xpReward} XP`,
      route: "/quests",
      done: false,
    });
  }

  if (steps.length < 3 && dashboard.weeklyChallenge) {
    const challenge = dashboard.weeklyChallenge;
    steps.push({
      key: challenge.id,
      title: challenge.title,
      detail: `${challenge.progress} of ${challenge.target} this week · +${challenge.xpReward} XP`,
      route: "/quests",
      done: challenge.completed || challenge.claimed,
    });
  }

  return { personalised: Boolean(weakestCategoryId), steps: steps.slice(0, 3) };
}

export interface PersonalBests {
  bestScore: number | null;
  bestScoreCategory: string | null;
  longestStreak: number | null;
  sessionsCompleted: number | null;
  questionsAnswered: number | null;
  improving: boolean | null;
}

/** Real bests from completed sessions and /analytics. Nulls stay null. */
export function personalBests(sessions: SessionSummary[], analytics: AnalyticsData | null): PersonalBests {
  const completed = sessions.filter((session) => session.status === "completed" && session.score !== null);
  const best = completed.reduce<{ score: number; category: string } | null>((top, session) => {
    const score = session.score ?? 0;
    return !top || score > top.score ? { score, category: session.categoryName } : top;
  }, null);

  const delta = analytics?.improvement.delta ?? null;
  const comparable = Boolean(analytics) && !analytics?.improvement.insufficient && delta !== null;

  return {
    bestScore: best ? best.score : null,
    bestScoreCategory: best ? best.category : null,
    longestStreak: analytics?.totals.longestStreak ?? null,
    sessionsCompleted: analytics?.totals.sessionsCompleted ?? completed.length,
    questionsAnswered: analytics?.totals.questionsAnswered ?? null,
    improving: comparable ? delta > 0 : null,
  };
}

export interface ActionPlan {
  headline: string;
  strengths: string[];
  focus: string[];
  nextStep: string | null;
}

/** Turns a finished session's server-side report into the next thing to do. */
export function actionPlan(score: number, report: SessionReport | null): ActionPlan {
  const strengths = (report?.strongAnswers ?? []).slice(0, 3).map((item) => `${item.topic} · ${Math.round(item.score)}%`);
  const focus = (report?.areasToImprove ?? []).slice(0, 3).map((item) => `${item.topic} · ${Math.round(item.score)}%`);
  const next = report?.nextSteps?.[0] ?? null;
  const headline = score >= 70
    ? "Strong session — hold this level and widen your range."
    : score >= 40
      ? "Solid base. One focused repeat will lock this in."
      : "Roughly where everyone starts. Review the model answers and repeat this set.";
  return { headline, strengths, focus, nextStep: next };
}

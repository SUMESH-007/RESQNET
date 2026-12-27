import assert from "node:assert/strict";
import test from "node:test";

import {
  actionPlan, personalBests, readinessEntries, trainingPlan, verdictLabels,
} from "../insights.ts";
import type { AnalyticsData, DashboardData, SessionReport, SessionSummary } from "../types.ts";

/**
 * The coaching layer may only say what the data supports. These tests pin the
 * rules that keep it honest: a category with too few answers gets "Not enough
 * data" instead of a score, an un-personalised plan admits it, and null inputs
 * stay null instead of turning into a fabricated best or trend.
 */

function analyticsWith(categories: AnalyticsData["categories"]): AnalyticsData {
  return {
    totals: {
      xp: 0, level: 1, questionsAnswered: 0, accuracy: null, sessionsCompleted: 0,
      durationSeconds: 0, avgScore: null, currentStreak: 0, longestStreak: 0,
      categoriesPractised: 0, categoriesAvailable: 3,
    },
    readiness: {
      score: null,
      components: { accuracy: null, coverage: 0, consistency: 0, recent: null },
      explanation: "not enough answers",
      insufficient: true,
    },
    readinessWeights: {},
    categories,
    trend: [],
    streakHistory: [],
    strongest: null,
    weakest: null,
    improvement: {
      recentAccuracy: null, previousAccuracy: null, recentAttempts: 0,
      previousAttempts: 0, delta: null, insufficient: true,
    },
    xpHistory: [],
    note: "test",
  } as AnalyticsData;
}

function category(overrides: Partial<AnalyticsData["categories"][number]>): AnalyticsData["categories"][number] {
  return {
    id: "technical-interview",
    name: "Technical interviews",
    attempts: 0,
    correct: 0,
    avgScore: null,
    accuracy: null,
    covered: false,
    ...overrides,
  };
}

function summary(overrides: Partial<SessionSummary>): SessionSummary {
  return {
    id: "s1",
    sessionType: "practice",
    difficulty: "mixed",
    status: "completed",
    score: 50,
    correctCount: 3,
    questionCount: 5,
    startedAt: "2026-10-26T10:00:00.000Z",
    completedAt: "2026-10-26T10:05:00.000Z",
    durationSeconds: 300,
    categoryName: "Aptitude",
    ...overrides,
  };
}

function dashboard(overrides: Partial<DashboardData>): DashboardData {
  return {
    greetingName: "Test",
    onboardingCompleted: true,
    totals: {
      xp: 0, level: 1, levelInto: 0, levelNeeded: 100, levelPercent: 0, nextLevelXp: 100,
      streak: 0, bestStreak: 0, practisedToday: false, questionsAnswered: 0,
      accuracy: null, sessionsCompleted: 0, readiness: null, readinessExplanation: "",
    },
    readiness: {
      score: null,
      components: { accuracy: null, coverage: 0, consistency: 0, recent: null },
      explanation: "",
      insufficient: true,
    },
    categories: [],
    recommendation: null,
    inProgress: null,
    recentSessions: [],
    recentAchievements: [],
    quests: [],
    weeklyChallenge: null,
    announcements: [],
    trend: [],
    leaderboard: { entries: [], you: null, visibility: "public" },
    isNewUser: true,
    premium: false,
    ...overrides,
  } as DashboardData;
}

test("a category with too few answers is never given a verdict", () => {
  const rows = readinessEntries(analyticsWith([
    category({ id: "thin", name: "Thin", attempts: 4, avgScore: 90, accuracy: 90, covered: true }),
  ]));
  assert.equal(rows.length, 1);
  assert.equal(rows[0].verdict, "not-enough-data");
  assert.equal(verdictLabels[rows[0].verdict], "Not enough data");
});

test("verdict thresholds follow the documented accuracy bands", () => {
  const rows = readinessEntries(analyticsWith([
    category({ id: "a", name: "A", attempts: 6, avgScore: 82, accuracy: 82, covered: true }),
    category({ id: "b", name: "B", attempts: 6, avgScore: 60, accuracy: 60, covered: true }),
    category({ id: "c", name: "C", attempts: 6, avgScore: 20, accuracy: 20, covered: true }),
  ]));
  const byId = Object.fromEntries(rows.map((row) => [row.id, row.verdict]));
  assert.equal(byId.a, "strong");
  assert.equal(byId.b, "developing");
  assert.equal(byId.c, "needs-work");
});

test("categories the user has never practised are flagged, not scored", () => {
  const rows = readinessEntries(analyticsWith([
    category({ id: "fresh", name: "Fresh", attempts: 0, covered: true }),
  ]));
  assert.equal(rows[0].untouched, true);
  assert.equal(rows[0].verdict, "not-enough-data");
});

test("the readiness map surfaces gaps first", () => {
  const rows = readinessEntries(analyticsWith([
    category({ id: "strong", name: "Strong", attempts: 9, avgScore: 95, accuracy: 95, covered: true }),
    category({ id: "gap", name: "Gap", attempts: 9, avgScore: 25, accuracy: 25, covered: true }),
  ]));
  assert.equal(rows[0].id, "gap");
  assert.equal(readinessEntries(null).length, 0);
});

test("a plan with no history is a starter plan and says so", () => {
  const plan = trainingPlan(dashboard({}), null, null);
  assert.equal(plan.personalised, false);
  assert.ok(plan.steps.length >= 1 && plan.steps.length <= 3);
  for (const step of plan.steps) {
    assert.ok(step.route.startsWith("/") && step.route.length > 1, `route must be a real destination: ${step.route}`);
    assert.ok(step.title.length > 0 && step.detail.length > 0);
  }
  assert.match(plan.steps[0].title, /first five questions/i);
});

test("a personalised plan targets the weakest category with a working route", () => {
  const plan = trainingPlan(
    dashboard({ quests: [{ id: "q1", title: "Answer 10", type: "daily", xpReward: 20, progress: 3, target: 10, completed: false, claimed: false, period: "2026-10-26" }] }),
    "sql-databases",
    "SQL & Databases",
  );
  assert.equal(plan.personalised, true);
  assert.match(plan.steps[0].title, /SQL & Databases/);
  assert.equal(plan.steps[0].route, "/practice?category=sql-databases");
  assert.equal(plan.steps[1].route, "/quests");
  assert.ok(plan.steps.length <= 3);
});

test("personal bests stay null when there is nothing to measure", () => {
  const bests = personalBests([], null);
  assert.equal(bests.bestScore, null);
  assert.equal(bests.bestScoreCategory, null);
  assert.equal(bests.improving, null, "a trend must not be invented without analytics");
});

test("personal bests use real completed sessions only", () => {
  const bests = personalBests([
    summary({ id: "1", score: 40 }),
    summary({ id: "2", score: 88, categoryName: "Coding" }),
    summary({ id: "3", score: null, status: "in_progress" }),
    summary({ id: "4", score: 99, status: "abandoned" }),
  ], analyticsWith([]));
  assert.equal(bests.bestScore, 88, "an unfinished or abandoned session is not a best score");
  assert.equal(bests.bestScoreCategory, "Coding");
  assert.equal(bests.improving, null);
});

test("the action plan turns a report into an honest verdict", () => {
  const report = {
    generatedAt: "2026-10-26T10:05:00.000Z",
    overallScore: 80,
    categoryScores: [],
    completeness: { answered: 4, total: 5 },
    strongAnswers: [{ topic: "Puzzles", question: "q", score: 90 }],
    areasToImprove: [{ topic: "Numbers", question: "q", score: 20 }],
    modelAnswers: [],
    nextSteps: ["Review the Numbers explanations, then repeat."],
    disclaimer: "",
  } as SessionReport;

  const strong = actionPlan(80, report);
  const weak = actionPlan(20, report);
  assert.notEqual(strong.headline, weak.headline, "a 20% session must not read like an 80% session");
  assert.deepEqual(strong.strengths, ["Puzzles · 90%"]);
  assert.deepEqual(strong.focus, ["Numbers · 20%"]);
  assert.equal(strong.nextStep, "Review the Numbers explanations, then repeat.");

  const empty = actionPlan(50, null);
  assert.deepEqual(empty.strengths, []);
  assert.deepEqual(empty.focus, []);
  assert.equal(empty.nextStep, null, "no report means no invented next step");
});

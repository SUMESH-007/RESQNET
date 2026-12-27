import { describe, expect, it } from "vitest";
import {
  accuracy, addDays, istDateKey, istWeekStart, levelForXp, levelProgress, readiness, scoreTextAnswer,
} from "../../shared/scoring";

describe("levels", () => {
  it("uses level = 1 + floor(xp / 250)", () => {
    expect(levelForXp(0)).toBe(1);
    expect(levelForXp(249)).toBe(1);
    expect(levelForXp(250)).toBe(2);
    expect(levelForXp(1000)).toBe(5);
  });
  it("reports progress within the current level", () => {
    const p = levelProgress(300);
    expect(p.level).toBe(2);
    expect(p.into).toBe(50);
    expect(p.remaining).toBe(200);
    expect(p.percent).toBe(20);
  });
  it("never returns a negative level", () => {
    expect(levelForXp(-50)).toBe(1);
  });
});

describe("Indian Standard Time date policy", () => {
  it("rolls to the next IST day after 18:30 UTC", () => {
    expect(istDateKey(new Date("2026-10-18T18:29:00.000Z"))).toBe("2026-10-18");
    expect(istDateKey(new Date("2026-10-18T18:31:00.000Z"))).toBe("2026-10-19");
  });
  it("starts the week on Monday", () => {
    expect(istWeekStart(new Date("2026-10-18T06:00:00.000Z"))).toBe("2026-10-12");
    expect(istWeekStart(new Date("2026-10-19T06:00:00.000Z"))).toBe("2026-10-19");
  });
  it("adds days safely across month boundaries", () => {
    expect(addDays("2026-10-31", 1)).toBe("2026-11-01");
    expect(addDays("2026-01-01", -1)).toBe("2025-12-31");
  });
});

describe("accuracy", () => {
  it("returns null with no attempts", () => {
    expect(accuracy(0, 0)).toBeNull();
  });
  it("rounds to whole percent", () => {
    expect(accuracy(1, 3)).toBe(33);
    expect(accuracy(9, 10)).toBe(90);
  });
});

describe("rubric text scoring", () => {
  const rubric = {
    key_points: [
      { point: "Covers the STAR structure", keywords: ["situation", "task", "action", "result"] },
      { point: "Gives a concrete example", keywords: ["project", "deadline"] },
    ],
    min_words: 20,
  };

  it("scores a strong answer highly and lists covered points", () => {
    const answer = "In my project the situation was a delayed release. My task was to recover the deadline. The action I took was splitting the work into smaller milestones, and the result was shipping two days early.";
    const feedback = scoreTextAnswer(answer, rubric);
    expect(feedback.score).toBeGreaterThanOrEqual(80);
    expect(feedback.covered_points).toHaveLength(2);
    expect(feedback.missing_points).toHaveLength(0);
    expect(feedback.disclaimer).toMatch(/not a professional/i);
  });

  it("scores an empty answer zero", () => {
    const feedback = scoreTextAnswer("", rubric);
    expect(feedback.score).toBe(0);
    expect(feedback.covered_points).toHaveLength(0);
    expect(feedback.missing_points).toHaveLength(2);
  });

  it("is deterministic for the same input", () => {
    const answer = "The situation was a tight deadline in my project.";
    expect(scoreTextAnswer(answer, rubric).score).toBe(scoreTextAnswer(answer, rubric).score);
  });

  it("never exceeds 100", () => {
    const longAnswer = `${"situation task action result project deadline ".repeat(40)}`;
    expect(scoreTextAnswer(longAnswer, rubric).score).toBeLessThanOrEqual(100);
  });

  it("handles a missing rubric without crashing", () => {
    expect(scoreTextAnswer("Some answer text here", null).score).toBeGreaterThanOrEqual(0);
  });
});

describe("readiness indicator", () => {
  const base = {
    attempts: 20, correct: 16, categoriesPractised: 4, categoriesAvailable: 9,
    activeDaysLast14: 7, recentAccuracy: 80, recentAttempts: 8,
  };
  it("returns not enough data below the threshold", () => {
    const result = readiness({ ...base, attempts: 4, categoriesPractised: 1 });
    expect(result.insufficient).toBe(true);
    expect(result.score).toBeNull();
    expect(result.explanation).toMatch(/Not enough data/i);
  });
  it("applies the documented weights", () => {
    const result = readiness(base);
    expect(result.insufficient).toBe(false);
    expect(result.score).toBe(Math.round(80 * 0.4 + 67 * 0.25 + 100 * 0.2 + 80 * 0.15));
    expect(result.score).toBeGreaterThan(0);
    expect(result.score).toBeLessThanOrEqual(100);
  });
  it("redistributes the recent component when recent data is missing", () => {
    const result = readiness({ ...base, recentAccuracy: null, recentAttempts: 0 });
    expect(result.score).toBe(Math.round(80 * 0.55 + 67 * 0.25 + 100 * 0.2));
  });
});

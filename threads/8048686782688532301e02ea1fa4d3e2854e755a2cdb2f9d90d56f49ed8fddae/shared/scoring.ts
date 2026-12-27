/**
 * Deterministic practice logic shared by the Worker and tests.
 * No AI service is used. Text feedback is keyword/rubric based and is
 * explicitly presented as automated practice feedback.
 */

export const IST_OFFSET_MINUTES = 330;

export function istDateKey(date: Date = new Date()): string {
  return new Date(date.getTime() + IST_OFFSET_MINUTES * 60_000).toISOString().slice(0, 10);
}

export function istDayOfWeek(date: Date = new Date()): number {
  // 0 = Monday ... 6 = Sunday (IST)
  const d = new Date(date.getTime() + IST_OFFSET_MINUTES * 60_000);
  return (d.getUTCDay() + 6) % 7;
}

export function istWeekStart(date: Date = new Date()): string {
  const d = new Date(date.getTime() + IST_OFFSET_MINUTES * 60_000);
  d.setUTCDate(d.getUTCDate() - ((d.getUTCDay() + 6) % 7));
  return d.toISOString().slice(0, 10);
}

export function addDays(dateKey: string, days: number): string {
  const d = new Date(`${dateKey}T00:00:00.000Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

/** Level = 1 + floor(totalXp / 250). XP is derived only from the server ledger. */
export const XP_PER_LEVEL = 250;
export function levelForXp(totalXp: number): number {
  return 1 + Math.floor(Math.max(0, totalXp) / XP_PER_LEVEL);
}
export function levelProgress(totalXp: number) {
  const safe = Math.max(0, Math.floor(totalXp));
  const level = levelForXp(safe);
  const into = safe % XP_PER_LEVEL;
  return { level, into, needed: XP_PER_LEVEL, remaining: XP_PER_LEVEL - into, percent: Math.round((into / XP_PER_LEVEL) * 100) };
}

export interface RubricKeyPoint {
  point: string;
  keywords: string[];
}
export interface Rubric {
  key_points?: RubricKeyPoint[];
  min_words?: number;
  structure_hint?: string;
}

export interface TextFeedback {
  score: number;
  covered_points: string[];
  missing_points: string[];
  clarity: string;
  structure: string;
  disclaimer: string;
  matched_keywords: string[];
}

const CONNECTORS = [
  "because", "therefore", "however", "first", "second", "finally", "for example",
  "as a result", "in addition", "meanwhile", "although", "which", "so that",
];

function normalize(text: string): string {
  return text.toLowerCase().replace(/[^a-z0-9\s+#.-]/g, " ").replace(/\s+/g, " ").trim();
}

function containsKeyword(haystack: string, keyword: string): boolean {
  const k = normalize(keyword);
  if (!k) return false;
  // Word-ish match, tolerating simple plural/ing variants of the keyword root.
  if (k.includes(" ")) return haystack.includes(k);
  const escaped = k.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  return new RegExp(`(^|[^a-z0-9])${escaped}[a-z]{0,3}([^a-z0-9]|$)`).test(haystack);
}

/**
 * Rubric-based text scoring, normalized to 0-100.
 * 60% coverage of expected points, 20% depth (word count), 20% clarity/structure.
 * This is transparent keyword matching, not human or AI judgement.
 */
export function scoreTextAnswer(answer: string, rubric: Rubric | null | undefined): TextFeedback {
  const clean = normalize(answer);
  const words = clean ? clean.split(" ").filter(Boolean) : [];
  const keyPoints = rubric?.key_points ?? [];
  const minWords = rubric?.min_words ?? 25;
  const covered: string[] = [];
  const missing: string[] = [];
  const matched: string[] = [];

  for (const kp of keyPoints) {
    const hit = (kp.keywords ?? []).some((kw) => containsKeyword(clean, kw));
    if (hit) {
      covered.push(kp.point);
      matched.push(...(kp.keywords ?? []).filter((kw) => containsKeyword(clean, kw)).slice(0, 2));
    } else {
      missing.push(kp.point);
    }
  }

  const coverageRatio = keyPoints.length ? covered.length / keyPoints.length : 0;
  const coverage = Math.round(coverageRatio * 60);
  const depthRatio = Math.min(1, words.length / Math.max(1, minWords));
  const depth = Math.round(depthRatio * 20);
  const sentences = answer.split(/[.!?]+/).filter((s) => s.trim().length > 2);
  const connectorHits = CONNECTORS.filter((c) => clean.includes(c)).length;
  // An empty answer scores zero: there is nothing to credit for structure or depth.
  const structureScore = words.length === 0
    ? 0
    : Math.min(20, (sentences.length >= 2 ? 8 : 3) + Math.min(6, connectorHits * 2) + (words.length >= minWords ? 6 : 2));
  const score = Math.max(0, Math.min(100, coverage + depth + structureScore));

  const clarity = words.length === 0
    ? "No answer was provided."
    : words.length < minWords / 2
      ? `Very brief (${words.length} words). Add specific detail to reach roughly ${minWords}+ words.`
      : connectorHits > 0
        ? `Readable length (${words.length} words) with some linking ideas.`
        : `Readable length (${words.length} words); link your points explicitly (because, therefore, for example).`;

  const structure = sentences.length >= 2
    ? `Detected ${sentences.length} sentence(s)${connectorHits ? ` and ${connectorHits} linking phrase(s)` : ""}.`
    : "Try answering in 2–4 sentences or use short bullet-style points.";

  return {
    score,
    covered_points: covered,
    missing_points: missing,
    clarity,
    structure,
    matched_keywords: [...new Set(matched)].slice(0, 12),
    disclaimer:
      "Automated practice feedback based on rubric keywords and answer length. It is not a professional, human or AI-certified evaluation.",
  };
}

export const MCQ_XP = 10;
export const SESSION_XP = 20;
export const FIRST_SESSION_XP = 25;
export const DEFAULT_QUEST_XP = 25;
export const WEEKLY_QUEST_XP = 100;

/** Accuracy 0-100 from counts; null when there are no attempts. */
export function accuracy(correct: number, total: number): number | null {
  if (!total) return null;
  return Math.round((correct / total) * 100);
}

export interface ReadinessInput {
  attempts: number;
  correct: number;
  categoriesPractised: number;
  categoriesAvailable: number;
  activeDaysLast14: number;
  recentAccuracy: number | null;
  recentAttempts: number;
}

export interface ReadinessResult {
  score: number | null;
  components: {
    accuracy: number | null;
    coverage: number;
    consistency: number;
    recent: number | null;
  };
  explanation: string;
  insufficient: boolean;
}

/**
 * Documented readiness indicator:
 * accuracy 40%, category coverage 25%, consistency 20%, recent performance 15%.
 * Requires at least 10 attempts and 2 categories; otherwise "not enough data".
 */
export function readiness(input: ReadinessInput): ReadinessResult {
  const insufficient = input.attempts < 10 || input.categoriesPractised < 2;
  const acc = accuracy(input.correct, input.attempts);
  const coverage = input.categoriesAvailable > 0
    ? Math.round(Math.min(1, input.categoriesPractised / Math.min(6, input.categoriesAvailable)) * 100)
    : 0;
  const consistency = Math.round(Math.min(1, input.activeDaysLast14 / 7) * 100);
  const recent = input.recentAttempts >= 5 ? input.recentAccuracy : null;
  if (insufficient) {
    return {
      score: null,
      components: { accuracy: acc, coverage, consistency, recent },
      explanation: "Not enough data yet. Answer at least 10 questions across 2 categories to generate a readiness indicator.",
      insufficient: true,
    };
  }
  // When there is insufficient recent data, redistribute the 15% recent weight to accuracy.
  const score = recent === null
    ? Math.round((acc ?? 0) * 0.55 + coverage * 0.25 + consistency * 0.2)
    : Math.round((acc ?? 0) * 0.4 + coverage * 0.25 + consistency * 0.2 + recent * 0.15);
  return {
    score: Math.max(0, Math.min(100, score)),
    components: { accuracy: acc, coverage, consistency, recent },
    explanation:
      "Preparation indicator only — not a prediction or guarantee of placement. Accuracy 40%, category coverage 25%, consistency 20%, recent performance 15%.",
    insufficient: false,
  };
}

export const READINESS_WEIGHTS = [
  { key: "accuracy", label: "Accuracy", weight: 40 },
  { key: "coverage", label: "Category coverage", weight: 25 },
  { key: "consistency", label: "Consistency", weight: 20 },
  { key: "recent", label: "Recent performance", weight: 15 },
] as const;

export function formatXp(n: number): string {
  return new Intl.NumberFormat("en-IN").format(n);
}

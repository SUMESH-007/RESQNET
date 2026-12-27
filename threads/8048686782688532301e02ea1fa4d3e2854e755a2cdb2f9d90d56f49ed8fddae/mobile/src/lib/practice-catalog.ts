import type { Accent } from "./theme.ts";
import type { Category } from "./types.ts";

/**
 * The six practice entry points shown on Home.
 *
 * Each entry is a real, working destination — there are no placeholder cards:
 *
 * - `arena` entries open a long-form drill screen that already exists under
 *   `app/arena/*`, and that screen creates its own session through `POST /sessions`.
 * - `category` entries open the Practice tab with a backend category preselected
 *   (`/practice?category=...`), which starts a normal practice session for it.
 *
 * The category ids below are the ones shipped in `db/seed.sql`; the unit test in
 * `__tests__/practice-catalog.test.ts` asserts both that and that every route
 * resolves to a real screen file, so a renamed route or category fails a test
 * instead of shipping as a dead card.
 */
export type PracticeAccent = "violet" | "cyan" | "mint" | "amber" | "rose";

export interface PracticeEntry {
  key: string;
  title: string;
  blurb: string;
  /** Ionicons glyph name. */
  icon: string;
  accent: PracticeAccent;
  /** Expo Router destination, or the Practice tab for category entries. */
  route: string;
  /** Backend category id, only for `kind: "category"`. */
  categoryId?: string;
  /** Which session the destination creates. */
  kind: "arena" | "category";
}

export const PRACTICE_CATALOG: readonly PracticeEntry[] = [
  {
    key: "mock-interview",
    title: "Mock Interviews",
    blurb: "HR, technical and behavioural rounds",
    icon: "people-outline",
    accent: "violet",
    route: "/arena/mock-interview",
    kind: "arena",
  },
  {
    key: "aptitude",
    title: "Aptitude",
    blurb: "Quant, data interpretation, timed",
    icon: "calculator-outline",
    accent: "cyan",
    route: "/arena/aptitude",
    kind: "arena",
  },
  {
    key: "coding",
    title: "Coding",
    blurb: "Approach, pseudocode and complexity",
    icon: "terminal-outline",
    accent: "mint",
    route: "/arena/coding",
    kind: "arena",
  },
  {
    key: "technical-interview",
    title: "Technical Interviews",
    blurb: "Core CS and interview scenarios",
    icon: "hardware-chip-outline",
    accent: "rose",
    route: "/practice",
    categoryId: "technical-interview",
    kind: "category",
  },
  {
    key: "communication",
    title: "Communication",
    blurb: "STAR answers, email, group discussion",
    icon: "chatbubbles-outline",
    accent: "amber",
    route: "/arena/communication",
    kind: "arena",
  },
  {
    key: "logical-reasoning",
    title: "Reasoning",
    blurb: "Patterns, sequences, syllogisms",
    icon: "shapes-outline",
    accent: "violet",
    route: "/practice",
    categoryId: "logical-reasoning",
    kind: "category",
  },
] as const;

/**
 * Real numbers for a card, taken from `GET /categories` — never invented. Returns
 * `null` when the backend has no active questions for that category, so Home can
 * show an honest empty state instead of a card that opens a dead end.
 */
export function practiceMeta(entry: PracticeEntry, categories: Category[] | null): string | null {
  if (entry.kind === "arena") return entry.blurb;
  const category = categories?.find((item) => item.id === entry.categoryId) ?? null;
  if (!category) return categories ? null : entry.blurb;
  const total = category.freeCount + category.premiumCount;
  if (total === 0) return null;
  const attempted = category.attempted > 0 ? ` · ${category.attempted} attempted` : "";
  return `${total} questions${attempted}`;
}

/** Router target for a card: an object when the Practice tab needs a category. */
export function practiceTarget(entry: PracticeEntry):
  | string
  | { pathname: "/practice"; params: { category: string } } {
  if (entry.kind === "category" && entry.categoryId) {
    return { pathname: "/practice", params: { category: entry.categoryId } };
  }
  return entry.route;
}

/**
 * Stable accent per backend category id, so the same category keeps the same
 * colour on Home, Practice and Analytics. Unknown ids fall back to violet.
 */
const CATEGORY_ACCENTS: Record<string, Accent> = {
  "hr-interview": "coral",
  "technical-interview": "violet",
  aptitude: "amber",
  coding: "mint",
  communication: "coral",
  "logical-reasoning": "blue",
  "sql-databases": "cyan",
  "cs-fundamentals": "violet",
  "resume-based": "amber",
};

export function categoryAccent(id: string): Accent {
  return CATEGORY_ACCENTS[id] ?? "violet";
}

/** Rough reading time for a set; used only as a planning hint, never as data. */
export function estimateMinutes(count: number): number {
  return Math.max(1, Math.round(count * 0.75));
}

export const PRACTICE_ACCENTS: Record<PracticeAccent, { icon: string; background: string; border: string }> = {
  violet: { icon: "#C9BEFF", background: "rgba(139,92,246,0.16)", border: "rgba(139,92,246,0.38)" },
  cyan: { icon: "#38DDF5", background: "rgba(34,211,238,0.14)", border: "rgba(34,211,238,0.34)" },
  mint: { icon: "#34D399", background: "rgba(52,211,153,0.14)", border: "rgba(52,211,153,0.34)" },
  amber: { icon: "#FBBF24", background: "rgba(251,191,36,0.14)", border: "rgba(251,191,36,0.34)" },
  rose: { icon: "#FB7185", background: "rgba(251,113,133,0.14)", border: "rgba(251,113,133,0.34)" },
};

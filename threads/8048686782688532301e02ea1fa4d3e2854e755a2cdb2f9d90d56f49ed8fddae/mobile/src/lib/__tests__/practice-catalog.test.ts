import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";
import {
  PRACTICE_ACCENTS, PRACTICE_CATALOG, practiceMeta, practiceTarget,
} from "../practice-catalog.ts";
import type { Category } from "../types.ts";

/**
 * These are the regression tests for Home's navigation and practice entry points.
 *
 * A card that opens a screen that does not exist, or preselects a category the
 * backend has no questions for, is exactly the "empty app" failure this rebuild
 * is fixing — so every destination is checked against the real Expo Router files
 * and the real seeded categories instead of trusting the catalog by eye.
 */
function mobileRoot(): string {
  let dir = process.cwd();
  for (let i = 0; i < 4; i += 1) {
    if (fs.existsSync(path.join(dir, "src", "app")) && fs.existsSync(path.join(dir, "app.json"))) return dir;
    dir = path.dirname(dir);
  }
  throw new Error("could not locate the mobile project root from " + process.cwd());
}

const MOBILE = mobileRoot();
const REPO = path.dirname(MOBILE);

function category(id: string, freeCount = 3, premiumCount = 2, attempted = 0): Category {
  return {
    id, name: id, slug: id, description: "", iconKey: "layers",
    freeCount, premiumCount, premiumLockedCount: 0, attempted, topics: [],
  };
}

test("home offers the six required practice modes", () => {
  const titles = PRACTICE_CATALOG.map((entry) => entry.title);
  assert.deepEqual(titles, [
    "Mock Interviews", "Aptitude", "Coding", "Technical Interviews", "Communication", "Reasoning",
  ]);
  assert.equal(PRACTICE_CATALOG.length, 6);
  assert.equal(new Set(PRACTICE_CATALOG.map((entry) => entry.key)).size, 6);
});

test("every card points at a screen file that really exists", () => {
  for (const entry of PRACTICE_CATALOG) {
    const file = entry.route === "/practice"
      ? path.join(MOBILE, "src", "app", "(tabs)", "practice.tsx")
      : path.join(MOBILE, "src", "app", `${entry.route.replace(/^\//, "")}.tsx`);
    assert.ok(fs.existsSync(file), `${entry.title} -> route ${entry.route} has no screen at ${file}`);
  }
});

test("arena cards point at routes registered in the root stack", () => {
  const layout = fs.readFileSync(path.join(MOBILE, "src", "app", "_layout.tsx"), "utf8");
  const arenaRoutes = PRACTICE_CATALOG.filter((entry) => entry.kind === "arena");
  assert.ok(arenaRoutes.length >= 4, "expected four arena modes");
  for (const entry of arenaRoutes) {
    const name = entry.route.replace(/^\//, "");
    assert.ok(layout.includes(`name="${name}"`), `${entry.title} route ${entry.route} is not registered in _layout.tsx`);
  }
});

test("category cards use categories that exist in the seed data", () => {
  const seed = fs.readFileSync(path.join(REPO, "db", "seed.sql"), "utf8");
  const categoryBlock = seed.slice(
    seed.indexOf("INSERT OR IGNORE INTO categories"),
    seed.indexOf("INSERT OR IGNORE INTO questions"),
  );
  const seeded = [...categoryBlock.matchAll(/\('([a-z0-9-]+)',/g)].map((match) => match[1]);
  assert.ok(seeded.length >= 6, `expected seeded categories, found ${seeded.length}`);

  const categoryCards = PRACTICE_CATALOG.filter((entry) => entry.kind === "category");
  assert.ok(categoryCards.length >= 2, "technical and reasoning must be category-backed");
  for (const entry of categoryCards) {
    assert.ok(entry.categoryId, `${entry.title} is missing a categoryId`);
    assert.ok(seeded.includes(entry.categoryId!), `${entry.categoryId} is not seeded in db/seed.sql`);
  }
});

test("practiceTarget sends category cards to the Practice tab with a parameter", () => {
  for (const entry of PRACTICE_CATALOG) {
    const target = practiceTarget(entry);
    if (entry.kind === "category") {
      assert.equal(typeof target, "object", `${entry.title} should preselect a category`);
      assert.deepEqual(target, { pathname: "/practice", params: { category: entry.categoryId } });
    } else {
      assert.equal(target, entry.route);
    }
  }
});

test("practiceMeta reports real question counts and refuses to fake them", () => {
  const technical = PRACTICE_CATALOG.find((entry) => entry.categoryId === "technical-interview")!;
  assert.equal(practiceMeta(technical, [category("technical-interview", 3, 2, 4)]), "5 questions · 4 attempted");
  assert.equal(practiceMeta(technical, [category("technical-interview", 2, 0, 0)]), "2 questions");
  // A category with no active questions, or a category the API does not return,
  // must produce null so Home can show an honest "No questions yet" state.
  assert.equal(practiceMeta(technical, [category("technical-interview", 0, 0)]), null);
  assert.equal(practiceMeta(technical, []), null);

  const arena = PRACTICE_CATALOG.find((entry) => entry.kind === "arena")!;
  assert.equal(practiceMeta(arena, []), arena.blurb);
});

test("every accent token has an icon palette", () => {
  for (const entry of PRACTICE_CATALOG) {
    const accent = PRACTICE_ACCENTS[entry.accent];
    assert.ok(accent?.icon && accent.background && accent.border, `missing accent palette for ${entry.title}`);
  }
});

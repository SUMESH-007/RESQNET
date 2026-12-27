import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";

/**
 * Shell-level regression tests: the bottom tabs have to be registered (so every
 * practice mode is one tap from anywhere) and the development banner must not
 * float over them. Both bugs shipped once: Home had no visible practice entry
 * points, and the orange DEV BUILD overlay was painted on top of the tab bar, so
 * the tabs could not be seen or tapped in a development build.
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
const APP = path.join(MOBILE, "src", "app");

test("the five bottom tabs exist and are registered", () => {
  const layout = fs.readFileSync(path.join(APP, "(tabs)", "_layout.tsx"), "utf8");
  const tabs = [
    { name: "index", title: "Home", file: "index.tsx" },
    { name: "practice", title: "Practice", file: "practice.tsx" },
    { name: "arena", title: "Arena", file: "arena.tsx" },
    { name: "leaderboard", title: "Leaderboard", file: "leaderboard.tsx" },
    { name: "profile", title: "Profile", file: "profile.tsx" },
  ];
  for (const tab of tabs) {
    assert.ok(fs.existsSync(path.join(APP, "(tabs)", tab.file)), `tab screen ${tab.file} is missing`);
    assert.ok(layout.includes(`name="${tab.name}"`), `tab ${tab.name} is not registered in (tabs)/_layout.tsx`);
    assert.ok(layout.includes(`title: "${tab.title}"`), `tab ${tab.name} has no "${tab.title}" label`);
  }
  // The Practice tab is the discoverability backstop for every practice mode.
  assert.ok(layout.includes("book-outline"), "the Practice tab lost its icon");
});

test("the development banner never overlays the tab bar", () => {
  const layout = fs.readFileSync(path.join(APP, "_layout.tsx"), "utf8");
  const start = layout.indexOf("devBanner: {");
  assert.ok(start > -1, "devBanner style is missing from _layout.tsx");
  const block = layout.slice(start, layout.indexOf("},", start));
  assert.ok(!/position:\s*"absolute"/.test(block), "devBanner is absolutely positioned again: it will cover the tab bar");
  assert.ok(!/zIndex|elevation/.test(block), "devBanner stacks above the navigator again");
  // It has to sit in normal flow, after the navigator, so it reserves its height.
  const navigator = layout.indexOf("styles.navigator");
  const banner = layout.indexOf("styles.devBanner");
  assert.ok(navigator > -1 && navigator < banner, "the banner must follow the navigator in a flex column");
});

test("screens do not re-apply the top safe-area inset under a header", () => {
  const ui = fs.readFileSync(path.join(MOBILE, "src", "components", "ui.tsx"), "utf8");
  const start = ui.indexOf("export function Screen(");
  const block = ui.slice(start, ui.indexOf("export type Tone", start));
  assert.ok(!/edges=\{\["top"/.test(block), "Screen insets the top edge again, which adds a header-height gap on every screen");
});

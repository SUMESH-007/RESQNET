import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";

/**
 * Runner-level regressions.
 *
 * The focus-mode work shipped with a half-finished edit: the finish button was
 * inside the branch focus mode hides, and three `styles.*` references had no
 * definition, so the screen failed to typecheck. Both failures are cheap to
 * catch statically, so they are checked here instead of only on a device.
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

function sources(dir: string): Array<{ file: string; code: string }> {
  const out: Array<{ file: string; code: string }> = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) out.push(...sources(full));
    else if (entry.name.endsWith(".tsx")) out.push({ file: full, code: fs.readFileSync(full, "utf8") });
  }
  return out;
}

test("every styles.* reference has a definition in the same screen", () => {
  const missing: string[] = [];
  for (const { file, code } of sources(path.join(MOBILE, "src"))) {
    const defined = new Set<string>();
    const styleStart = code.indexOf("StyleSheet.create(");
    if (styleStart > -1) {
      const body = code.slice(styleStart);
      for (const match of body.matchAll(/^\s{2}([A-Za-z0-9_]+):/gm)) defined.add(match[1]);
    }
    const used = new Set<string>();
    for (const match of code.matchAll(/styles\.([A-Za-z0-9_]+)/g)) used.add(match[1]);
    for (const name of used) {
      if (!defined.has(name)) missing.push(`${path.relative(MOBILE, file)} → styles.${name}`);
    }
  }
  assert.deepEqual(missing, [], `undefined style references:\n${missing.join("\n")}`);
});

test("focus mode can still finish and submit the session", () => {
  const file = path.join(MOBILE, "src", "app", "session", "[id].tsx");
  const code = fs.readFileSync(file, "utf8");
  const finishes = code.split("Finish and submit session").length - 1;
  assert.ok(finishes >= 2, "the finish action must exist in both the focus and the navigator branch");
  // The focus branch hides the navigator, so the button cannot live only inside it.
  const focusBranch = code.slice(code.indexOf("{focus ? ("));
  assert.ok(focusBranch.includes("Finish and submit session"), "focus mode has no way to submit the session");
  assert.ok(code.includes("Exit focus mode"), "focus mode cannot be left again");
});

test("a start tap cannot pile up duplicate sessions", () => {
  const arenaSetup = fs.readFileSync(path.join(MOBILE, "src", "components", "arena-setup.tsx"), "utf8");
  assert.ok(arenaSetup.includes("forceNew"), "arena setup lost its unfinished-session guard");
  assert.ok(arenaSetup.includes("Resume the open one"), "arena setup must offer to resume instead of duplicating");

  const home = fs.readFileSync(path.join(MOBILE, "src", "app", "(tabs)", "index.tsx"), "utf8");
  const start = home.slice(home.indexOf("async function startPractice"));
  assert.ok(start.indexOf("inProgress") < start.indexOf("POST") || !start.includes('method: "POST"'),
    "Home must resume an open session before creating another one");

  const practice = fs.readFileSync(path.join(MOBILE, "src", "app", "(tabs)", "practice.tsx"), "utf8");
  assert.ok(practice.includes("loading={starting}"), "the practice start button needs a pending state");
  assert.ok(practice.includes("setStarting(true)"), "the practice start button cannot block duplicate taps");
});

test("no screen sends a difficulty the server rejects", () => {
  // POST /sessions validates `difficulty` with a Zod enum that only defaults on
  // `undefined`, so `null` is a 400 and the session never starts. The library
  // screen shipped exactly that and its "Practise" buttons did nothing.
  const offenders: string[] = [];
  for (const { file, code } of sources(path.join(MOBILE, "src"))) {
    if (/difficulty:\s*null/.test(code)) offenders.push(path.relative(MOBILE, file));
  }
  assert.deepEqual(offenders, [], `difficulty: null breaks POST /sessions in: ${offenders.join(", ")}`);
});

test("the post-session action plan is wired into the results screen", () => {
  const code = fs.readFileSync(path.join(MOBILE, "src", "app", "results", "[id].tsx"), "utf8");
  assert.ok(code.includes("actionPlan("), "results no longer builds an action plan");
  assert.ok(code.includes("Practise now"), "the action plan has no next action");
});

test("the readiness map is shown with its honest empty verdict", () => {
  const code = fs.readFileSync(path.join(MOBILE, "src", "app", "analytics.tsx"), "utf8");
  assert.ok(code.includes("Interview readiness map"), "analytics is missing the readiness map");
  assert.ok(code.includes("Not enough data"), "readiness map must label thin categories instead of scoring them");
});

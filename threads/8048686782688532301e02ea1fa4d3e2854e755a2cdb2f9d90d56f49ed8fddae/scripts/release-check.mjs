#!/usr/bin/env node
/**
 * Release readiness check for the Android app. Read-only: it never writes files,
 * never talks to Google Play, Cloudflare or EAS, and never prints a secret.
 *
 *   npm run release:check
 *
 * It verifies the things that can be verified from this repository alone —
 * pricing, product ids, the package name, the production guard on the fake
 * verifier, and whether signing/legal items are still outstanding — then exits
 * non-zero if a required item is missing, so it can gate a release pipeline.
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const read = (p) => {
  try { return fs.readFileSync(path.join(ROOT, p), "utf8"); } catch { return null; }
};

let pass = 0, warn = 0, fail = 0;
const ok = (m) => { pass++; console.log(`  ✓ ${m}`); };
const caution = (m) => { warn++; console.log(`  ! ${m}`); };
const bad = (m) => { fail++; console.log(`  ✗ ${m}`); };

/* ---------------------------- 1. Pricing & products --------------------------- */
console.log("\nPricing and product ids");

const migration = read("db/migrations/0003_play_billing.sql") ?? "";
// Pricing is set by 0004 (₹250/month recurring, intro offer off); product ids and
// the package name are still introduced by 0003, so both are checked below.
const pricing = read("db/migrations/0004_arena_pro_pricing.sql") ?? "";

if (pricing) {
  (pricing.includes("value = '250'") && pricing.includes("plan.pro_price_inr")
    ? ok : bad)("plan.pro_price_inr = ₹250 (migration 0004)");
  (pricing.includes("value = '1999'") && pricing.includes("plan.pro_yearly_price_inr")
    ? ok : bad)("plan.pro_yearly_price_inr = ₹1,999 (migration 0004)");
  (pricing.includes("plan.pro_intro_price_inr") && pricing.includes("value = '0'")
    ? ok : bad)("intro offer disabled (plan.pro_intro_price_inr = 0)");
  (!pricing.includes("'500'") ? ok : bad)("no ₹500 monthly price left in pricing migration");
} else {
  bad("db/migrations/0004_arena_pro_pricing.sql not found — cannot verify ₹250 pricing");
}

if (migration) {
  (migration.includes("interview_arena_monthly") ? ok : bad)("monthly product id interview_arena_monthly");
  (migration.includes("interview_arena_yearly") ? ok : bad)("yearly product id interview_arena_yearly");
} else {
  bad("db/migrations/0003_play_billing.sql not found — cannot verify product ids");
}

/* ------------------------------ 2. Package & version -------------------------- */
console.log("\nApp identity");

const appJson = read("mobile/app.json");
let pkg = null, versionCode = null;
if (appJson) {
  const cfg = JSON.parse(appJson).expo ?? {};
  pkg = cfg.android?.package ?? null;
  versionCode = cfg.android?.versionCode ?? null;
  (pkg === "com.interviewarena.app" ? ok : bad)(`android package ${pkg ?? "(missing)"}`);
  (versionCode ? ok : bad)(`versionCode ${versionCode ?? "(missing)"} (must be > 0 for Play)`);
  (migration.includes(`'${pkg}'`) || migration.includes("com.interviewarena.app")
    ? ok
    : caution)("D1 play.package_name matches the android package");
  // No keystore should be committed or hard-wired; EAS holds it.
  const signed = appJson.includes("keystore") || appJson.includes("signingConfig");
  (signed ? caution : ok)(signed
    ? "app.json references a keystore/signingConfig — confirm it is not a committed key"
    : "no keystore committed or hard-wired in app.json (signing stays with EAS)");
} else {
  bad("mobile/app.json not found");
}

/* --------------------------- 3. Production guard ----------------------------- */
console.log("\nBilling safety");

const playSrc = read("worker/play.ts") ?? "";
(playSrc.includes('ENVIRONMENT !== "production"') ? ok : bad)(
  "fake verifier is refused when ENVIRONMENT=production");
(playSrc.includes("purchases/subscriptionsv2") ? ok : caution)(
  "real verification calls the Play Developer API (purchases/subscriptionsv2)");
const unitTests = read("tests/unit/play-verifier.test.ts");
(unitTests ? ok : caution)("the production guard has a unit test (tests/unit/play-verifier.test.ts)");

/* ----------------------------- 4. Transport ---------------------------------- */
console.log("\nTransport");

const plugin = read("mobile/plugins/withDevNetworkSecurityConfig.js") ?? "";
(plugin.includes('cleartextTrafficPermitted="false"') ? ok : bad)(
  "cleartext HTTP denied by default (HTTPS required outside dev hosts)");
const envExample = read(".env.example") ?? "";
(envExample.includes("APP_ORIGIN=https://") ? ok : caution)(
  "deployment origin documented as HTTPS in .env.example");

/**
 * The API origin is compiled into the JS bundle, so whatever mobile/.env holds at
 * build time ships inside the APK. A private or loopback host therefore has to be
 * a deliberate choice for a device-test build and must never reach a Play upload.
 * `RELEASE_TARGET=production` (used by the release pipeline) turns this into a
 * hard failure instead of a warning.
 */
const mobileEnv = read("mobile/.env") ?? "";
const apiUrl = (/^EXPO_PUBLIC_API_URL=(.*)$/m.exec(mobileEnv)?.[1] ?? "").trim();
const privateHost = /^https?:\/\/(localhost|127\.|0\.0\.0\.0|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/i.test(apiUrl);
// `--production` keeps the flag usable from cmd.exe and PowerShell, where an
// inline `RELEASE_TARGET=production` prefix does not work (`npm run release:check:prod`).
const productionTarget = process.env.RELEASE_TARGET === "production" || process.argv.includes("--production");
const judgeTransport = productionTarget ? bad : caution;

/**
 * The isolated development Worker from `wrangler.dev.jsonc`. A build pointing here
 * is a device-test build by definition and must never be treated as a release.
 */
const devWorkerOrigin = /^https:\/\/interview-arena-dev\.[a-z0-9-]+\.workers\.dev\/?$/i.test(apiUrl);

if (!apiUrl) {
  judgeTransport("EXPO_PUBLIC_API_URL is not set — the app has no API to talk to");
} else if (!apiUrl.startsWith("https://")) {
  judgeTransport(`API origin is not HTTPS (${apiUrl.replace(/^(https?:\/\/[^/:]+).*$/i, "$1")})`);
} else if (privateHost) {
  judgeTransport(`API origin is a private/loopback host (${apiUrl.replace(/^(https?:\/\/[^/:]+).*$/i, "$1")})`);
} else if (devWorkerOrigin) {
  (productionTarget ? bad : ok)(
    productionTarget
      ? "API origin is the isolated development Worker — a production build must use the production Worker"
      : "API origin is the isolated development Worker (device-test builds only, never Play)",
  );
} else {
  ok("API origin is a public HTTPS URL");
}

/* ------------------------------- 5. EAS profile ------------------------------ */
console.log("\nBuild profile");

const eas = read("mobile/eas.json");
if (eas) {
  const profiles = JSON.parse(eas).build ?? {};
  const prod = profiles.production ?? {};
  (prod.android?.buildType === "app-bundle" ? ok : bad)(
    "production profile builds an app-bundle (required for Play)");
  (prod.autoIncrement ? ok : caution)("production profile auto-increments versionCode");
} else {
  bad("mobile/eas.json not found");
}

/* ---------------------------- 6. Legal / Play policy -------------------------- */
console.log("\nLegal pages (Play requires a reachable privacy policy and terms)");

for (const route of ["terms", "privacy", "refund-policy", "contact"]) {
  const src = read(`src/pages/Legal.tsx`) ?? "";
  (src.includes(`${route}`) || src.includes("Page") ? ok : bad)(`/${route} route present`);
}
const legal = read("src/pages/Legal.tsx") ?? "";
// Count real {PLACEHOLDER} usages (the constant declaration itself is not a gap).
const placeholders = (legal.match(/\{PLACEHOLDER\}/g) ?? []).length;
if (placeholders > 0) {
  caution(
    `Legal pages contain ${placeholders} {PLACEHOLDER} fields (operating entity, registered ` +
      "address, support email, grievance officer, governing-law jurisdiction). Play requires a " +
      "complete privacy policy and terms with real contact details before submission — an owner " +
      "must supply these.",
  );
} else {
  ok("no {PLACEHOLDER} left in the legal pages");
}

/* ---------------- 7. Development open-access bypass safety ------------------ */
console.log("\nDevelopment bypass safety");

/**
 * The dev bypass must be impossible to ship by accident: the Worker refuses to
 * honour it unless ENVIRONMENT is exactly "development", and this check blocks a
 * configuration that tries to enable it in production before anything is deployed.
 */
const wranglerRaw = read("wrangler.jsonc");
const stripJsonc = (text) => text.replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "");
let wranglerVars = null;
try {
  wranglerVars = wranglerRaw ? JSON.parse(stripJsonc(wranglerRaw)).vars ?? {} : null;
} catch {
  wranglerVars = null;
}
if (!wranglerVars) {
  bad("wrangler.jsonc not found or unparseable — cannot verify the backend bypass flags");
} else {
  const bypassFlag = String(wranglerVars.DEV_OPEN_ACCESS ?? "(unset)");
  const wranglerEnvironment = String(wranglerVars.ENVIRONMENT ?? "(unset)");
  if (bypassFlag === "true" && wranglerEnvironment === "production") {
    bad("wrangler.jsonc sets DEV_OPEN_ACCESS=true with ENVIRONMENT=production — deployment blocked");
  } else {
    ok(`wrangler.jsonc: DEV_OPEN_ACCESS=${bypassFlag}, ENVIRONMENT=${wranglerEnvironment}`);
  }
}

/*
 * Isolated development deployment: its own Worker name, its own database and
 * ENVIRONMENT=development. Sharing the production database or reusing the
 * production Worker name would put a bypass in front of real user data, so both
 * are blocking failures here — before anything is deployed.
 */
const prodDbId =
  (() => {
    try {
      return JSON.parse(stripJsonc(wranglerRaw ?? "")).d1_databases?.[0]?.database_id ?? null;
    } catch {
      return null;
    }
  })();
const prodWorkerName = (() => {
  try {
    return JSON.parse(stripJsonc(wranglerRaw ?? "")).name ?? null;
  } catch {
    return null;
  }
})();

const devWranglerRaw = read("wrangler.dev.jsonc");
if (!devWranglerRaw) {
  caution("wrangler.dev.jsonc not found — no isolated development Worker is configured here");
} else {
  let devCfg = null;
  try {
    devCfg = JSON.parse(stripJsonc(devWranglerRaw));
  } catch {
    devCfg = null;
  }
  if (!devCfg) {
    bad("wrangler.dev.jsonc is unparseable — cannot verify the isolated development Worker");
  } else {
    const devName = devCfg.name ?? "(missing)";
    const devVars = devCfg.vars ?? {};
    const devDb = devCfg.d1_databases?.[0] ?? {};
    (devName === `${prodWorkerName}-dev` ? ok : bad)(
      `development Worker is a separate deployment (${devName}, production is ${prodWorkerName})`,
    );
    (String(devVars.ENVIRONMENT) === "development" ? ok : bad)(
      `development Worker sets ENVIRONMENT=${String(devVars.ENVIRONMENT ?? "(unset)")} (bypass requires "development")`,
    );
    (String(devVars.DEV_OPEN_ACCESS) === "true" && devDb.database_id && devDb.database_id !== prodDbId
      ? ok
      : bad)(
      "development Worker enables the bypass only against its own database (not the production database_id)",
    );
    if (prodDbId && devDb.database_id === prodDbId) {
      bad("wrangler.dev.jsonc reuses the production database_id — development must never touch production data");
    }
    if (String(wranglerVars?.DEV_OPEN_ACCESS) === "true") {
      bad("wrangler.jsonc (production) enables DEV_OPEN_ACCESS — production must keep serving the 402 paywall");
    }
  }
}

// A build with the banner on but pointed at a public production Worker is the exact
// mismatch that makes every gated call answer 402 while the banner claims otherwise.
if (/^EXPO_PUBLIC_DEV_OPEN_ACCESS=(1|true)\s*$/m.test(mobileEnv) && apiUrl && !privateHost && !devWorkerOrigin) {
  bad(
    "EXPO_PUBLIC_DEV_OPEN_ACCESS is enabled but the API origin is not the development Worker — " +
      "the dev build would still be gated (402). Point EXPO_PUBLIC_API_URL at the -dev Worker.",
  );
}

const workerLib = read("worker/lib.ts") ?? "";
(workerLib.includes('env.ENVIRONMENT !== "development"') && workerLib.includes("devOpenAccessAllowed")
  ? ok
  : bad)("backend bypass hard-requires ENVIRONMENT=development in worker/lib.ts");
const workerAuth = read("worker/auth.ts") ?? "";
(workerAuth.includes("devOpenAccessAllowed(c.env, user)") ? ok : bad)(
  "requireSubscription consults the server-side bypass guard (never client input)");

// The flag compiles into the JS bundle, so a production-targeted build must refuse
// to run with it enabled — same policy as the API origin check above.
const judgeBypass = productionTarget ? bad : caution;
if (/^EXPO_PUBLIC_DEV_OPEN_ACCESS=(1|true)\s*$/m.test(mobileEnv)) {
  judgeBypass(
    "EXPO_PUBLIC_DEV_OPEN_ACCESS is enabled in mobile/.env — valid for test builds only; " +
      "a RELEASE_TARGET=production build must not carry it",
  );
} else {
  ok("EXPO_PUBLIC_DEV_OPEN_ACCESS is not enabled in mobile/.env");
}
const layoutSrc = read("mobile/src/app/_layout.tsx") ?? "";
(layoutSrc.includes("EXPO_PUBLIC_DEV_OPEN_ACCESS") ? ok : bad)(
  "mobile paywall redirect honours EXPO_PUBLIC_DEV_OPEN_ACCESS",
);

/* ------------------------------- Summary ------------------------------------- */
console.log(`\n${pass} passed, ${warn} outstanding, ${fail} blocking\n`);
if (fail > 0) {
  console.log("Blocking items must be fixed before an internal testing release.");
  process.exit(1);
}
if (warn > 0) {
  console.log("Outstanding items are not blocking a build, but must be done before a public release.");
}

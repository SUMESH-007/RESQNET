import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";

/**
 * The development bypass only deploys to its own Worker bound to its own D1
 * database. These assertions keep that separation true: if someone points
 * `wrangler.dev.jsonc` at the production database (or flips the bypass on in
 * `wrangler.jsonc`), the bypass would sit in front of real user data and real
 * revenue — so this test fails immediately, before any deploy.
 */
const root = path.resolve(__dirname, "../..");
const readConfig = (file: string) => {
  const raw = fs.readFileSync(path.join(root, file), "utf8");
  const withoutComments = raw.replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "");
  return JSON.parse(withoutComments);
};

describe("isolated development Worker", () => {
  const production = readConfig("wrangler.jsonc");
  const development = readConfig("wrangler.dev.jsonc");

  it("uses a distinct Worker name", () => {
    expect(production.name).toBe("interview-arena");
    expect(development.name).toBe(`${production.name}-dev`);
    expect(development.name).not.toBe(production.name);
  });

  it("never reuses the production database", () => {
    const prodId = production.d1_databases[0].database_id;
    const devId = development.d1_databases[0].database_id;
    expect(prodId).toMatch(/^[0-9a-f-]{36}$/);
    expect(devId).toMatch(/^[0-9a-f-]{36}$/);
    expect(devId).not.toBe(prodId);
    expect(development.d1_databases[0].database_name).toBe("interview-arena-dev");
  });

  it("enables the bypass only in the development environment", () => {
    expect(String(production.vars.DEV_OPEN_ACCESS)).not.toBe("true");
    expect(development.vars.ENVIRONMENT).toBe("development");
    expect(development.vars.DEV_OPEN_ACCESS).toBe("true");
  });

  it("keeps billing disabled in both deployments", () => {
    expect(String(production.vars.PAYMENTS_ENABLED)).toBe("false");
    expect(String(development.vars.PAYMENTS_ENABLED)).toBe("false");
  });

  it("does not ship the allowlist in configuration (it is a Worker secret)", () => {
    expect(JSON.stringify(development.vars)).not.toContain("DEV_TEST_ACCOUNTS");
    expect(JSON.stringify(production.vars)).not.toContain("DEV_TEST_ACCOUNTS");
  });
});

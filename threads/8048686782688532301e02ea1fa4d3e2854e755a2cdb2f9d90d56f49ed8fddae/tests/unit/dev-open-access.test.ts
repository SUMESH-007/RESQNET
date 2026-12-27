import { describe, expect, it } from "vitest";
import { devOpenAccessAllowed, isProSubscription, type AuthUser } from "../../worker/lib";

/**
 * The development bypass lets one allowlisted test account exercise the app
 * without a Play purchase. If any of these guards regressed, either every
 * signed-in user could unlock Arena Pro on the public Worker, or a production
 * deployment could ship with the bypass left on. Both outcomes are unacceptable,
 * so the matrix below is pinned exactly like the fake-verifier production guard.
 */

function user(overrides: Partial<AuthUser> = {}): AuthUser {
  return {
    id: "11111111-2222-4333-8444-555555555555",
    email: "test-account@example.com",
    emailVerified: true,
    displayName: "Test Account",
    role: "user",
    onboardingCompleted: true,
    leaderboardVisibility: "public",
    ...overrides,
  };
}

/** Development worker with the flag on and one allowlisted account. */
function devEnv(overrides: Record<string, string | undefined> = {}) {
  return {
    ENVIRONMENT: "development",
    DEV_OPEN_ACCESS: "true",
    DEV_TEST_ACCOUNTS: "11111111-2222-4333-8444-555555555555,test-account@example.com",
    ...overrides,
  } as never;
}

describe("dev open-access guard", () => {
  it("allows an allowlisted account by immutable user id in development", () => {
    expect(devOpenAccessAllowed(devEnv(), user({ emailVerified: false }))).toBe(true);
  });

  it("allows an allowlisted account by verified email", () => {
    expect(devOpenAccessAllowed(devEnv(), user())).toBe(true);
  });

  it("never allows an email entry that the account has not verified", () => {
    expect(devOpenAccessAllowed(devEnv({ DEV_TEST_ACCOUNTS: "test-account@example.com" }), user({ emailVerified: false }))).toBe(false);
  });

  it("denies a non-allowlisted account even with the flag on", () => {
    expect(devOpenAccessAllowed(devEnv(), user({ id: "other-id", email: "other@example.com" }))).toBe(false);
  });

  it("denies when the flag is disabled, absent or not exactly 'true'", () => {
    const account = user();
    expect(devOpenAccessAllowed(devEnv({ DEV_OPEN_ACCESS: undefined }), account)).toBe(false);
    expect(devOpenAccessAllowed(devEnv({ DEV_OPEN_ACCESS: "false" }), account)).toBe(false);
    expect(devOpenAccessAllowed(devEnv({ DEV_OPEN_ACCESS: "1" }), account)).toBe(false);
  });

  it("denies in production even when the flag is left enabled", () => {
    expect(devOpenAccessAllowed(devEnv({ ENVIRONMENT: "production" }), user())).toBe(false);
    expect(devOpenAccessAllowed(devEnv({ ENVIRONMENT: "staging" }), user())).toBe(false);
    expect(devOpenAccessAllowed(devEnv({ ENVIRONMENT: undefined }), user())).toBe(false);
  });

  it("denies unauthenticated callers", () => {
    expect(devOpenAccessAllowed(devEnv(), null)).toBe(false);
    expect(devOpenAccessAllowed(devEnv(), undefined)).toBe(false);
  });

  it("denies when the allowlist is empty", () => {
    expect(devOpenAccessAllowed(devEnv({ DEV_TEST_ACCOUNTS: "" }), user())).toBe(false);
    expect(devOpenAccessAllowed(devEnv({ DEV_TEST_ACCOUNTS: "   " }), user())).toBe(false);
    expect(devOpenAccessAllowed(devEnv({ DEV_TEST_ACCOUNTS: undefined }), user())).toBe(false);
  });

  it("matches the allowlist case-insensitively with whitespace tolerated", () => {
    expect(devOpenAccessAllowed(
      devEnv({ DEV_TEST_ACCOUNTS: "  TEST-ACCOUNT@EXAMPLE.COM  " }),
      user(),
    )).toBe(true);
    expect(devOpenAccessAllowed(
      devEnv({ DEV_TEST_ACCOUNTS: "11111111-2222-4333-8444-555555555555" }),
      user(),
    )).toBe(true);
  });
});

/**
 * The bypass is consulted only after the real subscription lookup fails, so the
 * entitlement definition itself must be untouched: genuine Play-verified access
 * still works exactly as before, and a free plan still never counts as Pro.
 */
describe("premium entitlement is unchanged by the bypass", () => {
  const now = new Date().toISOString();
  const soon = new Date(Date.now() + 86_400_000).toISOString();

  it("still grants Pro for an active, unexpired pro subscription", () => {
    expect(isProSubscription({ plan_id: "pro", status: "active", current_period_end: soon })).toBe(true);
    expect(isProSubscription({ plan_id: "pro", status: "active", current_period_end: null })).toBe(true);
  });

  it("still refuses free, expired and foreign-plan rows", () => {
    expect(isProSubscription({ plan_id: "free", status: "active", current_period_end: soon })).toBe(false);
    expect(isProSubscription({ plan_id: "pro", status: "expired", current_period_end: soon })).toBe(false);
    expect(isProSubscription({ plan_id: "pro", status: "active", current_period_end: new Date(Date.now() - 60_000).toISOString() })).toBe(false);
    expect(isProSubscription(null)).toBe(false);
  });
});

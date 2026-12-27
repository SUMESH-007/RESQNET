import assert from "node:assert/strict";
import test from "node:test";
import { ApiError, createApiClient, type StoredTokens } from "../api-core.ts";

/**
 * These tests exercise the mobile auth client against a stubbed fetch, so the
 * refresh rules are verified without a device: proactive refresh, single-flight
 * rotation (the server treats a second rotation as token replay), 401 retry,
 * offline behaviour and session clearing.
 */

const BASE = "http://api.test";

function makeStorage(initial: StoredTokens | null = null) {
  let tokens = initial;
  return {
    get: async () => tokens,
    set: async (next: StoredTokens | null) => { tokens = next; },
    current: () => tokens,
  };
}

function tokens(overrides: Partial<StoredTokens> = {}): StoredTokens {
  return {
    accessToken: "access-1",
    refreshToken: "refresh-1",
    accessTokenExpiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
    refreshTokenExpiresAt: new Date(Date.now() + 30 * 86_400_000).toISOString(),
    ...overrides,
  };
}

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

test("attaches the access token and parses JSON", async () => {
  const storage = makeStorage(tokens());
  const seen: Array<{ url: string; auth?: string }> = [];
  const client = createApiClient({
    baseUrl: BASE,
    storage,
    fetchImpl: (async (url: string | URL, init?: RequestInit) => {
      seen.push({ url: String(url), auth: (init?.headers as Record<string, string>)?.Authorization });
      return jsonResponse({ xp: 120 });
    }) as typeof fetch,
  });

  const result = await client.request<{ xp: number }>("/dashboard");
  assert.equal(result.xp, 120);
  assert.equal(seen[0].url, `${BASE}/api/dashboard`);
  assert.equal(seen[0].auth, "Bearer access-1");
});

test("refreshes proactively when the access token is about to expire", async () => {
  const storage = makeStorage(tokens({ accessTokenExpiresAt: new Date(Date.now() + 5_000).toISOString() }));
  const calls: string[] = [];
  const client = createApiClient({
    baseUrl: BASE,
    storage,
    fetchImpl: (async (url: string | URL) => {
      calls.push(String(url));
      if (String(url).endsWith("/api/mobile/auth/refresh")) {
        return jsonResponse(tokens({
          accessToken: "access-2",
          refreshToken: "refresh-2",
          accessTokenExpiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
        }));
      }
      return jsonResponse({ ok: true });
    }) as typeof fetch,
  });

  await client.request("/dashboard");
  assert.equal(calls[0], `${BASE}/api/mobile/auth/refresh`);
  assert.equal(calls[1], `${BASE}/api/dashboard`);
  assert.equal(storage.current()?.accessToken, "access-2");
  assert.equal(storage.current()?.refreshToken, "refresh-2");
});

test("retries once after a 401 and rotates the refresh token exactly once", async () => {
  const storage = makeStorage(tokens());
  let refreshCalls = 0;
  let dashboardCalls = 0;
  const client = createApiClient({
    baseUrl: BASE,
    storage,
    fetchImpl: (async (url: string | URL, init?: RequestInit) => {
      if (String(url).endsWith("/api/mobile/auth/refresh")) {
        refreshCalls++;
        return jsonResponse(tokens({
          accessToken: "access-2",
          refreshToken: "refresh-2",
          accessTokenExpiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
        }));
      }
      dashboardCalls++;
      const auth = (init?.headers as Record<string, string>)?.Authorization;
      if (auth === "Bearer access-1") return jsonResponse({ error: "Please sign in to continue." }, 401);
      return jsonResponse({ xp: 42 });
    }) as typeof fetch,
  });

  // Two parallel protected calls both hit the expired token. A second rotation
  // would look like a stolen-token replay to the server, so only one must happen.
  const [a, b] = await Promise.all([
    client.request<{ xp: number }>("/dashboard"),
    client.request<{ xp: number }>("/sessions"),
  ]);
  assert.equal(a.xp, 42);
  assert.deepEqual(b, { xp: 42 });
  assert.equal(refreshCalls, 1, "refresh must be single-flight");
  assert.equal(dashboardCalls, 4, "each call retries exactly once after rotating");
});

test("clears the session and notifies the app when the refresh token is rejected", async () => {
  const storage = makeStorage(tokens({ accessTokenExpiresAt: new Date(0).toISOString() }));
  let expired = false;
  const client = createApiClient({
    baseUrl: BASE,
    storage,
    onSessionExpired: () => { expired = true; },
    fetchImpl: (async () => jsonResponse({ error: "Your session has expired. Please sign in again.", code: "INVALID_REFRESH" }, 401)) as typeof fetch,
  });

  await assert.rejects(
    () => client.request("/dashboard"),
    (error: unknown) => error instanceof ApiError && error.code === "INVALID_REFRESH",
  );
  assert.equal(storage.current(), null, "a rejected refresh token must be removed from storage");
  assert.equal(expired, true, "the app must be told so it can sign out");
});

test("an offline refresh keeps the tokens and reports a network error instead of signing out", async () => {
  const storage = makeStorage(tokens({ accessTokenExpiresAt: new Date(0).toISOString() }));
  let signedOut = false;
  const client = createApiClient({
    baseUrl: BASE,
    storage,
    onSessionExpired: () => { signedOut = true; },
    fetchImpl: (async () => { throw new Error("network down"); }) as typeof fetch,
  });

  await assert.rejects(
    () => client.request("/dashboard"),
    (error: unknown) => error instanceof ApiError && error.code === "NETWORK",
  );
  assert.equal(storage.current()?.refreshToken, "refresh-1", "tokens must survive a transport failure");
  assert.equal(signedOut, false, "losing the network must not end the session");
});

test("authenticate stores the token pair and clearSession removes it", async () => {
  const storage = makeStorage();
  const client = createApiClient({
    baseUrl: BASE,
    storage,
    fetchImpl: (async () => jsonResponse({
      user: { id: "u1" }, premium: false, ...tokens(),
    })) as typeof fetch,
  });

  const result = await client.authenticate<{ user: { id: string } }>("/api/mobile/auth/login", {
    email: "a@b.co", password: "Secret123",
  });
  assert.equal(result.user.id, "u1");
  assert.equal(storage.current()?.accessToken, "access-1");
  assert.equal(await client.hasStoredTokens(), true);

  await client.clearSession();
  assert.equal(await client.hasStoredTokens(), false);
});

test("login errors surface the server field errors", async () => {
  const storage = makeStorage();
  const client = createApiClient({
    baseUrl: BASE,
    storage,
    fetchImpl: (async () => jsonResponse({ error: "Please fix the highlighted fields.", fields: { password: "Include at least one letter and one number" } }, 400)) as typeof fetch,
  });

  await assert.rejects(
    () => client.authenticate("/api/mobile/auth/login", { email: "a@b.co", password: "x" }),
    (error: unknown) => error instanceof ApiError && error.fields?.password?.includes("letter"),
  );
  assert.equal(storage.current(), null, "a failed login must not store tokens");
});

test("a network failure is reported as a NETWORK error, not a crash", async () => {
  const client = createApiClient({
    baseUrl: BASE,
    storage: makeStorage(tokens()),
    fetchImpl: (async () => { throw new TypeError("Network request failed"); }) as typeof fetch,
  });

  await assert.rejects(
    () => client.request("/dashboard"),
    (error: unknown) => error instanceof ApiError && error.code === "NETWORK" && error.status === 0,
  );
});

test("a server that never answers fails with a TIMEOUT error instead of hanging", async () => {
  // A stalled connection is what a backgrounded server or a flaky network looks
  // like: fetch never settles, so without a deadline the screen would spin forever.
  const client = createApiClient({
    baseUrl: BASE,
    storage: makeStorage(tokens()),
    timeoutMs: 60,
    fetchImpl: ((_url: string, init?: RequestInit) => new Promise((_resolve, reject) => {
      init?.signal?.addEventListener("abort", () => {
        const error = new Error("Aborted");
        error.name = "AbortError";
        reject(error);
      });
    })) as unknown as typeof fetch,
  });

  const started = Date.now();
  await assert.rejects(
    () => client.request("/leaderboard"),
    (error: unknown) => error instanceof ApiError && error.code === "TIMEOUT" && error.status === 0,
  );
  assert.ok(Date.now() - started < 5_000, "the call must give up quickly");
});

test("a refresh that times out keeps the session instead of signing out", async () => {
  const storage = makeStorage(tokens({ accessTokenExpiresAt: new Date(0).toISOString() }));
  const client = createApiClient({
    baseUrl: BASE,
    storage,
    timeoutMs: 60,
    onSessionExpired: () => { throw new Error("must not sign out on a timeout"); },
    fetchImpl: ((_url: string, init?: RequestInit) => new Promise((_resolve, reject) => {
      init?.signal?.addEventListener("abort", () => {
        const error = new Error("Aborted");
        error.name = "AbortError";
        reject(error);
      });
    })) as unknown as typeof fetch,
  });

  await assert.rejects(
    () => client.request("/dashboard"),
    (error: unknown) => error instanceof ApiError && error.code === "TIMEOUT",
  );
  assert.ok(storage.current()?.refreshToken, "the refresh token must survive a timeout");
});

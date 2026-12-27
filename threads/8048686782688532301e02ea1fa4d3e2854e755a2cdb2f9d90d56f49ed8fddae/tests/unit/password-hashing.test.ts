import { describe, expect, it } from "vitest";
import { PBKDF2_ITERATIONS, PBKDF2_MAX_ITERATIONS, hashPassword, verifyPassword } from "../../worker/lib";

/**
 * Cloudflare's production Workers runtime throws
 * `NotSupportedError: Pbkdf2 failed: iteration counts above 100000 are not supported`
 * for any PBKDF2 call above 100,000 iterations. The old 210,000 cost therefore made
 * every production signup answer 500 ("Something went wrong on our side") and left
 * every account unverified at login, while local dev happened to tolerate it.
 *
 * These tests fail if the cost ever climbs back past the ceiling, or if a stored
 * hash minted above it starts throwing instead of mismatching.
 */
describe("password hashing stays inside the Workers PBKDF2 ceiling", () => {
  it("never asks the runtime for more iterations than it accepts", () => {
    expect(PBKDF2_ITERATIONS).toBeLessThanOrEqual(PBKDF2_MAX_ITERATIONS);
    expect(PBKDF2_MAX_ITERATIONS).toBeLessThanOrEqual(100_000);
    expect(PBKDF2_ITERATIONS).toBeGreaterThanOrEqual(10_000);
  });

  it("round-trips a password through hashPassword and verifyPassword", async () => {
    const stored = await hashPassword("Arena1234");
    expect(stored.startsWith(`pbkdf2-sha256$${PBKDF2_ITERATIONS}$`)).toBe(true);
    expect(await verifyPassword("Arena1234", stored)).toBe(true);
    expect(await verifyPassword("Wrong1234", stored)).toBe(false);
  });

  it("mismatches a legacy hash minted above the ceiling instead of throwing", async () => {
    // Real 210,000-iteration format: verifying it would ask the runtime for a cost
    // it refuses, so it must resolve to false, never reject the promise.
    const legacy = "pbkdf2-sha256$210000$c2FsdHNhbHRzYWx0c2E=$aGFzaGhhc2hoYXNoaGFzaA==";
    await expect(verifyPassword("Arena1234", legacy)).resolves.toBe(false);
  });

  it("rejects malformed or non-PBKDF2 stored values without throwing", async () => {
    await expect(verifyPassword("Arena1234", "not-a-hash")).resolves.toBe(false);
    await expect(verifyPassword("Arena1234", "argon2id$c2FsdA==$aGFzaA==")).resolves.toBe(false);
    await expect(verifyPassword("Arena1234", "pbkdf2-sha256$abc$c2E=$aGFzaA==")).resolves.toBe(false);
    await expect(verifyPassword("Arena1234", "pbkdf2-sha256$5000$c2FsdA==$aGFzaA==")).resolves.toBe(false);
  });
});

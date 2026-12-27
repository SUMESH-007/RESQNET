import { describe, expect, it } from "vitest";
import { fakeVerifierEnabled, playConfigured, playPackageName } from "../../worker/play";

/**
 * The fake verifier exists so the local API suite can exercise purchase
 * verification without Google credentials. If it were ever active in
 * production, a made-up token like `fake-active-monthly-x` would unlock Arena
 * Pro for free. These tests pin the guard that prevents that.
 */
describe("fake verifier production guard", () => {
  const fake = { PLAY_FAKE_VERIFIER: "true", PLAY_PACKAGE_NAME: "com.interviewarena.app" } as never;

  it("is enabled locally when the flag is on", () => {
    expect(fakeVerifierEnabled({ ...fake, ENVIRONMENT: "development" } as never)).toBe(true);
    expect(fakeVerifierEnabled({ ...fake, ENVIRONMENT: "staging" } as never)).toBe(true);
    expect(fakeVerifierEnabled({ ...fake, ENVIRONMENT: undefined } as never)).toBe(true);
  });

  it("is refused when ENVIRONMENT is production, even with the flag set", () => {
    expect(fakeVerifierEnabled({ ...fake, ENVIRONMENT: "production" } as never)).toBe(false);
  });

  it("is off unless the flag is explicitly the string true", () => {
    expect(fakeVerifierEnabled({ PLAY_FAKE_VERIFIER: "false", ENVIRONMENT: "development" } as never)).toBe(false);
    expect(fakeVerifierEnabled({ PLAY_FAKE_VERIFIER: "1", ENVIRONMENT: "development" } as never)).toBe(false);
    expect(fakeVerifierEnabled({ ENVIRONMENT: "development" } as never)).toBe(false);
  });
});

describe("real verification fails closed without credentials", () => {
  it("playConfigured is false when the service account secret is absent", () => {
    expect(playConfigured({ ENVIRONMENT: "production" } as never)).toBe(false);
    expect(playConfigured({ ENVIRONMENT: "production", PLAY_SERVICE_ACCOUNT_JSON: "  " } as never)).toBe(false);
    expect(playConfigured({ ENVIRONMENT: "production", PLAY_SERVICE_ACCOUNT_JSON: "{}" } as never)).toBe(true);
  });
});

describe("play package name", () => {
  it("defaults to the app id and honours an override", () => {
    expect(playPackageName({} as never)).toBe("com.interviewarena.app");
    expect(playPackageName({ PLAY_PACKAGE_NAME: "com.example.other" } as never)).toBe("com.example.other");
  });
});

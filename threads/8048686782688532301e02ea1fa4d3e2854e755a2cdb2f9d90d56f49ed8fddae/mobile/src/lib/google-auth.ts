/**
 * "Continue with Google" for the Android app.
 *
 * The native Google Sign-In SDK shows the account picker and returns an ID token.
 * That token is *not* trusted by the app: it is posted to the Worker, which
 * verifies Google's signature, issuer, audience and expiry before any account is
 * created, linked or signed in. The token pair the app stores is the app's own
 * rotating one, exactly like password sign-in.
 *
 * Two failure modes are worth calling out:
 *   - The native module is missing: a build made before this feature existed. The
 *     module is required lazily so such a build shows a friendly message instead of
 *     crashing at import time.
 *   - No client id / no Play services: the button is still rendered (branding) but
 *     explains what is missing instead of pretending to work.
 */
import { api } from "./api";
import type { AuthUser } from "./types";

/** Public OAuth *web* client id (not a secret; it is inlined into the bundle). */
export const GOOGLE_WEB_CLIENT_ID = (process.env.EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID ?? "").trim();

export type GoogleSignInFailure =
  | "cancelled"
  | "not_configured"
  | "needs_rebuild"
  | "play_services"
  | "no_id_token"
  | "failed";

export class GoogleSignInError extends Error {
  reason: GoogleSignInFailure;
  constructor(reason: GoogleSignInFailure, message: string) {
    super(message);
    this.name = "GoogleSignInError";
    this.reason = reason;
  }
}

type GoogleModule = typeof import("@react-native-google-signin/google-signin");

let moduleCache: GoogleModule | null = null;
let moduleChecked = false;

/** Loads the native module once. A missing module is a "rebuild required" state, not a crash. */
function nativeModule(): GoogleModule | null {
  if (moduleChecked) return moduleCache;
  moduleChecked = true;
  try {
    moduleCache = require("@react-native-google-signin/google-signin") as GoogleModule;
  } catch {
    moduleCache = null;
  }
  return moduleCache;
}

export type GoogleAvailability = "ready" | "not_configured" | "needs_rebuild";

/** What the UI should say before the user taps anything. */
export function googleAvailability(): GoogleAvailability {
  if (!GOOGLE_WEB_CLIENT_ID) return "not_configured";
  if (!nativeModule()) return "needs_rebuild";
  return "ready";
}

/** Explains an unavailable button in the same words the login screen shows. */
export function googleUnavailableNote(availability: GoogleAvailability): string | null {
  if (availability === "not_configured") {
    return "Google sign-in is not configured in this build yet. Set EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID and rebuild the app.";
  }
  if (availability === "needs_rebuild") {
    return "This installed build predates Google sign-in. Install the updated app to use it, or sign in with your password.";
  }
  return null;
}

let configured = false;

function configureOnce(mod: GoogleModule): void {
  if (configured) return;
  mod.GoogleSignin.configure({
    // Requesting the ID token for the WEB client is what makes the token's audience
    // the value the Worker verifies (GOOGLE_CLIENT_ID).
    webClientId: GOOGLE_WEB_CLIENT_ID,
    scopes: ["email", "profile"],
    // The server never calls Google APIs on the user's behalf, so no auth code.
    offlineAccess: false,
  });
  configured = true;
}

function errorCode(error: unknown): string | null {
  if (error && typeof error === "object" && "code" in error) {
    const code = (error as { code?: unknown }).code;
    return typeof code === "string" ? code : null;
  }
  return null;
}

/**
 * Opens the Google account picker and resolves with a fresh ID token.
 *
 * Throws GoogleSignInError otherwise: cancellation is a `cancelled` reason so the
 * screen can stay silent, while every other reason carries a message worth showing.
 */
export async function requestGoogleIdToken(): Promise<string> {
  if (!GOOGLE_WEB_CLIENT_ID) {
    throw new GoogleSignInError("not_configured", "Google sign-in is not configured in this build.");
  }
  const mod = nativeModule();
  if (!mod) {
    throw new GoogleSignInError(
      "needs_rebuild",
      "This installed build predates Google sign-in. Install the updated app to use it.",
    );
  }
  configureOnce(mod);

  try {
    await mod.GoogleSignin.hasPlayServices({ showPlayServicesUpdateDialog: true });
  } catch {
    throw new GoogleSignInError(
      "play_services",
      "Google Play services is missing or out of date on this device, so Google sign-in cannot open. You can still sign in with your email and password.",
    );
  }

  let response: Awaited<ReturnType<GoogleModule["GoogleSignin"]["signIn"]>>;
  try {
    response = await mod.GoogleSignin.signIn();
  } catch (error) {
    const code = errorCode(error);
    if (code === mod.statusCodes.SIGN_IN_CANCELLED || code === mod.statusCodes.IN_PROGRESS) {
      throw new GoogleSignInError("cancelled", "Google sign-in was cancelled.");
    }
    if (code === mod.statusCodes.PLAY_SERVICES_NOT_AVAILABLE) {
      throw new GoogleSignInError(
        "play_services",
        "Google Play services is unavailable on this device, so Google sign-in cannot open. Use email and password instead.",
      );
    }
    throw new GoogleSignInError(
      "failed",
      error instanceof Error && error.message
        ? `Google sign-in failed: ${error.message}`
        : "Google sign-in failed. Please try again.",
    );
  }

  if (response.type === "cancelled") {
    throw new GoogleSignInError("cancelled", "Google sign-in was cancelled.");
  }
  const idToken = response.data.idToken;
  if (!idToken) {
    throw new GoogleSignInError(
      "no_id_token",
      "Google did not return an ID token. Check that the Android OAuth client is registered for this app's package name and signing certificate, then try again.",
    );
  }
  return idToken;
}

export interface GoogleSessionPayload {
  user: AuthUser;
  premium: boolean;
}

/**
 * Trades a verified-by-Google ID token for the app's own rotating session.
 * The Worker performs the verification; this call never sends a password.
 */
export async function exchangeGoogleIdToken(idToken: string): Promise<GoogleSessionPayload> {
  return api.authenticate<GoogleSessionPayload>("/api/mobile/auth/google", { idToken });
}

/** Connects Google to the signed-in account (Settings → Connected accounts). */
export async function linkGoogleToAccount(idToken: string): Promise<string> {
  const result = await api.request<{ message?: string; googleEmail?: string }>("/mobile/auth/google/link", {
    method: "POST",
    body: { idToken },
  });
  return result.message ?? "Google is now connected to this account.";
}

export function isGoogleCancellation(error: unknown): boolean {
  return error instanceof GoogleSignInError && error.reason === "cancelled";
}

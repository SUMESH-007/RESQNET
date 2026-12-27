/**
 * Framework-free API client for the native app.
 *
 * Kept free of React Native imports so the refresh behaviour can be unit tested
 * with Node (see src/lib/__tests__/api-core.test.mjs).
 *
 * Auth model (server side lives in worker/mobile.ts):
 *   access token   15 minutes, sent as `Authorization: Bearer`
 *   refresh token  30 days, rotated on every use
 * The client refreshes proactively shortly before expiry and reactively on a 401,
 * with a single in-flight refresh shared by every waiting request.
 */

export interface StoredTokens {
  accessToken: string;
  refreshToken: string;
  accessTokenExpiresAt: string;
  refreshTokenExpiresAt: string;
}

export interface TokenStorage {
  get(): Promise<StoredTokens | null>;
  set(tokens: StoredTokens | null): Promise<void>;
  /** true when storage itself is unavailable (e.g. a locked keystore). */
  readonly unavailable?: boolean;
}

export class ApiError extends Error {
  status: number;
  code?: string;
  fields?: Record<string, string>;
  constructor(status: number, message: string, code?: string, fields?: Record<string, string>) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
    this.fields = fields;
  }
}

export interface ApiClientOptions {
  baseUrl: string;
  storage: TokenStorage;
  fetchImpl?: typeof fetch;
  /** Called when the session is gone (refresh rejected) so the UI can sign out. */
  onSessionExpired?: () => void;
  /** Called when the API answers 402 SUBSCRIPTION_REQUIRED so the paywall takes over. */
  onSubscriptionRequired?: () => void;
  /** Refresh this many milliseconds before the access token actually expires. */
  refreshSkewMs?: number;
  /**
   * Give up on a request after this long. React Native's fetch has no timeout of
   * its own: a server that accepts the connection but never answers (a sleeping
   * laptop, a flaky mobile network) leaves a screen spinning forever.
   */
  timeoutMs?: number;
}

export interface RequestOptions {
  method?: string;
  body?: unknown;
  /** Skip attaching the access token (used by the auth bootstrap calls). */
  anonymous?: boolean;
  /** Internal: set to false on the retry so a 401 cannot loop. */
  allowRetry?: boolean;
  signal?: AbortSignal;
}

const NETWORK_ERROR = "Network error. Check your connection and try again.";
const TIMEOUT_ERROR = "The server took too long to answer. Check your connection and try again.";
const DEFAULT_TIMEOUT_MS = 20_000;

/** fetch plus a hard deadline, keeping the caller's own abort signal working. */
async function fetchWithTimeout(
  fetchImpl: typeof fetch,
  url: string,
  init: RequestInit,
  timeoutMs: number,
  externalSignal?: AbortSignal,
): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  const forwardAbort = () => controller.abort();
  externalSignal?.addEventListener("abort", forwardAbort);
  try {
    return await fetchImpl(url, { ...init, signal: controller.signal });
  } finally {
    clearTimeout(timer);
    externalSignal?.removeEventListener("abort", forwardAbort);
  }
}

/**
 * The outcome of a refresh attempt. "offline" is deliberately separate from
 * "expired": losing the network must never sign a user out, while a rejected
 * refresh token means the server has already revoked the session.
 */
type RefreshOutcome =
  | { status: "ok"; tokens: StoredTokens }
  | { status: "expired" }
  | { status: "offline" };

export function createApiClient(options: ApiClientOptions) {
  const fetchImpl = options.fetchImpl ?? fetch;
  const skew = options.refreshSkewMs ?? 30_000;
  const timeoutMs = options.timeoutMs ?? DEFAULT_TIMEOUT_MS;

  /** Turns a rejected fetch into an ApiError without losing "offline" vs "too slow". */
  function networkFailure(error: unknown, externalSignal?: AbortSignal): ApiError {
    const aborted = error instanceof Error && error.name === "AbortError";
    if (aborted && !externalSignal?.aborted) return new ApiError(0, TIMEOUT_ERROR, "TIMEOUT");
    return new ApiError(0, NETWORK_ERROR, "NETWORK");
  }
  let inFlightRefresh: Promise<RefreshOutcome> | null = null;

  function isExpiring(tokens: StoredTokens | null): boolean {
    if (!tokens?.accessTokenExpiresAt) return true;
    const expires = new Date(tokens.accessTokenExpiresAt).getTime();
    if (Number.isNaN(expires)) return true;
    return expires - skew <= Date.now();
  }

  async function refresh(): Promise<RefreshOutcome> {
    // Single flight: concurrent 401s share one rotation, because the server
    // treats a second use of a rotated refresh token as a stolen-token replay
    // and revokes the whole session.
    if (inFlightRefresh) return inFlightRefresh;
    inFlightRefresh = (async (): Promise<RefreshOutcome> => {
      const current = await options.storage.get();
      if (!current?.refreshToken) return { status: "expired" };
      let response: Response;
      try {
        response = await fetchWithTimeout(fetchImpl, `${options.baseUrl}/api/mobile/auth/refresh`, {
          method: "POST",
          headers: { "Content-Type": "application/json", Accept: "application/json" },
          body: JSON.stringify({ refreshToken: current.refreshToken }),
        }, timeoutMs);
      } catch {
        // Transport failure or timeout: keep the tokens so the next attempt can
        // succeed. Only a rejected refresh token signs the user out.
        return { status: "offline" };
      }
      if (!response.ok) {
        await options.storage.set(null);
        options.onSessionExpired?.();
        return { status: "expired" };
      }
      const data = await response.json() as StoredTokens;
      const tokens: StoredTokens = {
        accessToken: data.accessToken,
        refreshToken: data.refreshToken,
        accessTokenExpiresAt: data.accessTokenExpiresAt,
        refreshTokenExpiresAt: data.refreshTokenExpiresAt,
      };
      await options.storage.set(tokens);
      return { status: "ok", tokens };
    })().finally(() => { inFlightRefresh = null; });
    return inFlightRefresh;
  }

  async function request<T = unknown>(path: string, requestOptions: RequestOptions = {}): Promise<T> {
    const url = `${options.baseUrl}/api${path}`;
    let tokens = requestOptions.anonymous ? null : await options.storage.get();
    if (tokens && isExpiring(tokens)) {
      const outcome = await refresh();
      if (outcome.status === "ok") tokens = outcome.tokens;
      if (outcome.status === "expired") {
        // The server has already revoked this session; asking again is pointless.
        throw new ApiError(401, "Your session has expired. Please sign in again.", "INVALID_REFRESH");
      }
    }

    const send = async (token: StoredTokens | null) => {
      try {
        return await fetchWithTimeout(fetchImpl, url, {
          method: requestOptions.method ?? "GET",
          headers: {
            "Content-Type": "application/json",
            Accept: "application/json",
            ...(token?.accessToken ? { Authorization: `Bearer ${token.accessToken}` } : {}),
          },
          body: requestOptions.body === undefined ? undefined : JSON.stringify(requestOptions.body),
        }, timeoutMs, requestOptions.signal);
      } catch (error) {
        throw networkFailure(error, requestOptions.signal);
      }
    };

    let response = await send(tokens);

    if (response.status === 401 && !requestOptions.anonymous && requestOptions.allowRetry !== false && tokens) {
      const outcome = await refresh();
      if (outcome.status === "ok") {
        response = await send(outcome.tokens);
      } else if (outcome.status === "offline") {
        // Do not sign the user out for a dropped connection: the token may still
        // be valid, and clearing it would lose a working session.
        throw new ApiError(0, "Can't reach the server. Check your connection and try again.", "NETWORK");
      }
    }

    const text = await response.text();
    let data: unknown = null;
    if (text) {
      try { data = JSON.parse(text); } catch { data = null; }
    }
    if (!response.ok) {
      const body = (data ?? {}) as { error?: string; code?: string; fields?: Record<string, string> };
      if (response.status === 402 && body.code === "SUBSCRIPTION_REQUIRED") {
        options.onSubscriptionRequired?.();
      }
      throw new ApiError(
        response.status,
        body.error ?? `Request failed (${response.status}).`,
        body.code,
        body.fields,
      );
    }
    return data as T;
  }

  return {
    request,
    /** Rotates the token pair. Returns false when the session is gone. */
    async refresh(): Promise<boolean> {
      const outcome = await refresh();
      return outcome.status === "ok";
    },
    /** Exchanges credentials for tokens through the bootstrap endpoints. */
    async authenticate<T = unknown>(
      path: "/api/mobile/auth/login" | "/api/mobile/auth/signup" | "/api/mobile/auth/google",
      body: Record<string, unknown>,
    ): Promise<T & StoredTokens> {
      const response = await fetchImpl(`${options.baseUrl}${path}`, {
        method: "POST",
        headers: { "Content-Type": "application/json", Accept: "application/json" },
        body: JSON.stringify(body),
      });
      const text = await response.text();
      let data: unknown = null;
      if (text) {
        try { data = JSON.parse(text); } catch { data = null; }
      }
      if (!response.ok) {
        const errorBody = (data ?? {}) as { error?: string; code?: string; fields?: Record<string, string> };
        throw new ApiError(
          response.status,
          errorBody.error ?? `Request failed (${response.status}).`,
          errorBody.code,
          errorBody.fields,
        );
      }
      const payload = data as T & StoredTokens;
      await options.storage.set({
        accessToken: payload.accessToken,
        refreshToken: payload.refreshToken,
        accessTokenExpiresAt: payload.accessTokenExpiresAt,
        refreshTokenExpiresAt: payload.refreshTokenExpiresAt,
      });
      return payload;
    },
    async clearSession(): Promise<void> {
      await options.storage.set(null);
    },
    hasStoredTokens: async () => Boolean((await options.storage.get())?.refreshToken),
  };
}

export type ApiClient = ReturnType<typeof createApiClient>;

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message;
  if (error instanceof Error) return error.message;
  return "Something went wrong. Please try again.";
}

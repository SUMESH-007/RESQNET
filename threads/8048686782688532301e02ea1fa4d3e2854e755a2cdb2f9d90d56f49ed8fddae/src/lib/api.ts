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

let unauthorizedHandler: (() => void) | null = null;
export function setUnauthorizedHandler(fn: (() => void) | null) {
  unauthorizedHandler = fn;
}

/**
 * Called when the API answers 402 SUBSCRIPTION_REQUIRED: the product is
 * subscription-only, so the shell sends the user to the paywall instead of
 * rendering a broken screen.
 */
let subscriptionRequiredHandler: (() => void) | null = null;
export function setSubscriptionRequiredHandler(fn: (() => void) | null) {
  subscriptionRequiredHandler = fn;
}

export async function api<T = unknown>(
  path: string,
  options: { method?: string; body?: unknown; signal?: AbortSignal } = {},
): Promise<T> {
  let response: Response;
  try {
    response = await fetch(`/api${path}`, {
      method: options.method ?? "GET",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", Accept: "application/json" },
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      signal: options.signal,
    });
  } catch {
    throw new ApiError(0, "Network error. Check your connection and try again.", "NETWORK");
  }
  let data: unknown = null;
  const text = await response.text();
  if (text) {
    try { data = JSON.parse(text); } catch { data = null; }
  }
  if (!response.ok) {
    const obj = (data ?? {}) as { error?: string; code?: string; fields?: Record<string, string> };
    if (response.status === 401 && !path.startsWith("/auth/")) unauthorizedHandler?.();
    if (response.status === 402 && obj.code === "SUBSCRIPTION_REQUIRED") subscriptionRequiredHandler?.();
    throw new ApiError(response.status, obj.error ?? `Request failed (${response.status}).`, obj.code, obj.fields);
  }
  return data as T;
}

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message;
  if (error instanceof Error) return error.message;
  return "Something went wrong. Please try again.";
}

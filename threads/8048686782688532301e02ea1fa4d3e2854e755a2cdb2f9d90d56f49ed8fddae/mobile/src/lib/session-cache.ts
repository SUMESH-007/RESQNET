import type { Completion } from "./types";

/**
 * The scoring summary is produced by POST /sessions/:id/complete. The runner
 * passes it to the results screen through this small in-memory cache so the app
 * does not need a second scoring call. If the app was restarted (or the flow was
 * entered from history), the results screen falls back to the idempotent
 * complete endpoint, which awards nothing a second time.
 */
const cache = new Map<string, Completion>();

export function rememberCompletion(sessionId: string, completion: Completion): void {
  cache.set(sessionId, completion);
  if (cache.size > 20) {
    const oldest = cache.keys().next().value;
    if (oldest) cache.delete(oldest);
  }
}

export function takeCompletion(sessionId: string): Completion | null {
  return cache.get(sessionId) ?? null;
}

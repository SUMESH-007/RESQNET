import * as SecureStore from "expo-secure-store";
import type { StoredTokens, TokenStorage } from "./api-core";

/**
 * Token storage backed by expo-secure-store, which on Android uses the Keystore
 * (AES-GCM, per-app keys). Tokens are never written to AsyncStorage, files, logs
 * or the JS bundle.
 *
 * A locked or reset keystore means the tokens are unrecoverable: the app treats
 * that as signed out rather than crashing, so a device restore simply requires a
 * fresh login.
 */
const KEY = "interview_arena_tokens_v1";

export const tokenStorage: TokenStorage = {
  async get() {
    try {
      const raw = await SecureStore.getItemAsync(KEY);
      if (!raw) return null;
      const parsed = JSON.parse(raw) as StoredTokens;
      if (!parsed?.accessToken || !parsed?.refreshToken) return null;
      return parsed;
    } catch {
      // Unreadable or corrupt entry: drop it so the app can sign in again.
      try { await SecureStore.deleteItemAsync(KEY); } catch { /* nothing else to do */ }
      return null;
    }
  },
  async set(tokens) {
    try {
      if (!tokens) {
        await SecureStore.deleteItemAsync(KEY);
        return;
      }
      await SecureStore.setItemAsync(KEY, JSON.stringify(tokens), {
        keychainAccessible: SecureStore.WHEN_UNLOCKED,
      });
    } catch {
      // Storage failures must never take the app down; the user is simply asked
      // to sign in again next launch.
    }
  },
};

/** Small helper for non-secret local preferences (ad consent flags, bonus claims). */
export async function readFlag(key: string): Promise<string | null> {
  try { return await SecureStore.getItemAsync(`ia_${key}`); } catch { return null; }
}

export async function writeFlag(key: string, value: string | null): Promise<void> {
  try {
    if (value === null) await SecureStore.deleteItemAsync(`ia_${key}`);
    else await SecureStore.setItemAsync(`ia_${key}`, value);
  } catch { /* ignored */ }
}

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, errorMessage, setSubscriptionRequiredHandler } from "./api";
import { fetchEntitlement } from "./billing";
import { exchangeGoogleIdToken, linkGoogleToAccount, requestGoogleIdToken } from "./google-auth";
import type { AuthUser, BillingEntitlement } from "./types";

interface AuthContextValue {
  user: AuthUser | null;
  /** Server-verified subscription access; the app never sets this itself. */
  premium: boolean;
  entitlement: BillingEntitlement | null;
  /** True until the stored session has been checked on this launch. */
  restoring: boolean;
  signIn: (email: string, password: string) => Promise<void>;
  /** Opens the Google picker and signs in through the Worker-verified token flow. */
  signInWithGoogle: () => Promise<AuthUser>;
  /** Connects Google to the signed-in account; throws when cancelled or refused. */
  linkGoogle: () => Promise<string>;
  signUp: (input: { email: string; password: string; displayName: string }) => Promise<{ devVerificationToken?: string }>;
  signOut: () => Promise<void>;
  reload: () => Promise<void>;
  refreshEntitlement: () => Promise<BillingEntitlement | null>;
  setUser: (user: AuthUser | null) => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [premium, setPremium] = useState(false);
  const [entitlement, setEntitlement] = useState<BillingEntitlement | null>(null);
  const [restoring, setRestoring] = useState(true);
  const mounted = useRef(true);

  const loadMe = useCallback(async () => {
    const data = await api.request<{ user: AuthUser | null; premium?: boolean }>("/auth/me");
    return data;
  }, []);

  const refreshEntitlement = useCallback(async () => {
    try {
      const next = await fetchEntitlement();
      if (mounted.current) {
        setEntitlement(next);
        setPremium(next.premium);
      }
      return next;
    } catch {
      // A failed refresh keeps the last known state: losing the network must not
      // silently downgrade a paying subscriber.
      return null;
    }
  }, []);

  const reload = useCallback(async () => {
    try {
      const data = await loadMe();
      if (!mounted.current) return;
      setUser(data.user);
      setPremium(Boolean(data.premium));
      if (data.user) await refreshEntitlement();
    } catch (error) {
      // Offline on launch must not look like a sign-out: only clear the user when
      // the server answered and rejected the session.
      if (!mounted.current) return;
      if (error instanceof Error && "status" in error && (error as { status: number }).status === 401) {
        setUser(null);
        setPremium(false);
        setEntitlement(null);
      }
    }
  }, [loadMe, refreshEntitlement]);

  useEffect(() => {
    // A 402 from any premium endpoint means the server no longer sees an active
    // subscription (expired, refunded or revoked). Drop local access so the paywall
    // takes over instead of leaving screens half-loaded.
    setSubscriptionRequiredHandler(() => {
      setPremium(false);
      setEntitlement((current) => (current ? { ...current, premium: false } : current));
    });
    return () => setSubscriptionRequiredHandler(null);
  }, []);

  useEffect(() => {
    mounted.current = true;
    (async () => {
      const hasTokens = await api.hasStoredTokens();
      if (hasTokens) await reload();
      else setUser(null);
      if (mounted.current) setRestoring(false);
    })();
    return () => { mounted.current = false; };
  }, [reload]);

  const signIn = useCallback(async (email: string, password: string) => {
    const result = await api.authenticate<{ user: AuthUser; premium: boolean }>(
      "/api/mobile/auth/login",
      { email, password },
    );
    setUser(result.user);
    setPremium(Boolean(result.premium));
    await refreshEntitlement();
  }, [refreshEntitlement]);

  const signInWithGoogle = useCallback(async (): Promise<AuthUser> => {
    // The native SDK returns Google's ID token; the Worker verifies it and only then
    // issues this app's rotating tokens. Premium still comes from D1, never from
    // signing in: a Google account with no purchase lands on the paywall.
    const idToken = await requestGoogleIdToken();
    const result = await exchangeGoogleIdToken(idToken);
    if (mounted.current) {
      setUser(result.user);
      setPremium(Boolean(result.premium));
    }
    await refreshEntitlement();
    return result.user;
  }, [refreshEntitlement]);

  const linkGoogle = useCallback(async (): Promise<string> => {
    const idToken = await requestGoogleIdToken();
    return linkGoogleToAccount(idToken);
  }, []);

  const signUp = useCallback(async (input: { email: string; password: string; displayName: string }) => {
    const result = await api.authenticate<{ user: AuthUser; premium: boolean; devVerificationToken?: string }>(
      "/api/mobile/auth/signup",
      input,
    );
    setUser(result.user);
    setPremium(Boolean(result.premium));
    await refreshEntitlement();
    return { devVerificationToken: result.devVerificationToken };
  }, [refreshEntitlement]);

  const signOut = useCallback(async () => {
    try {
      await api.request("/mobile/auth/logout", { method: "POST", allowRetry: false });
    } catch (error) {
      // A revoked or expired token still signs the user out locally. Surface
      // nothing: the local session is what the user asked to end.
      if (!(error instanceof Error)) return;
    } finally {
      await api.clearSession();
      setUser(null);
      setPremium(false);
      setEntitlement(null);
    }
  }, []);

  const value = useMemo(
    () => ({
      user, premium, entitlement, restoring, signIn, signInWithGoogle, linkGoogle, signUp, signOut,
      reload, refreshEntitlement, setUser,
    }),
    [user, premium, entitlement, restoring, signIn, signInWithGoogle, linkGoogle, signUp, signOut, reload, refreshEntitlement],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) throw new Error("useAuth must be used inside AuthProvider");
  return context;
}

export { errorMessage };

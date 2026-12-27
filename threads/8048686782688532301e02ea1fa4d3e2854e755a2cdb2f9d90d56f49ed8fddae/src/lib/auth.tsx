import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from "react";
import { Navigate, useLocation } from "react-router-dom";
import { api, setSubscriptionRequiredHandler, setUnauthorizedHandler } from "./api";

export interface AuthUser {
  id: string;
  email: string;
  emailVerified: boolean;
  displayName: string;
  role: "user" | "admin";
  onboardingCompleted: boolean;
  leaderboardVisibility: "public" | "private";
}

interface AuthContextValue {
  user: AuthUser | null;
  premium: boolean;
  loading: boolean;
  reload: () => Promise<void>;
  setUser: (user: AuthUser | null) => void;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [premium, setPremium] = useState(false);
  const [loading, setLoading] = useState(true);

  const reload = useCallback(async () => {
    try {
      const data = await api<{ user: AuthUser | null; premium?: boolean }>("/auth/me");
      setUser(data.user);
      setPremium(Boolean(data.premium));
    } catch {
      setUser(null);
      setPremium(false);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void reload();
    setUnauthorizedHandler(() => setUser(null));
    // Subscription-only product: a 402 from any premium endpoint opens the paywall
    // instead of leaving the page in a broken state.
    setSubscriptionRequiredHandler(() => {
      if (window.location.pathname !== "/billing") window.location.assign("/billing");
    });
    return () => {
      setUnauthorizedHandler(null);
      setSubscriptionRequiredHandler(null);
    };
  }, [reload]);

  const logout = useCallback(async () => {
    try { await api("/auth/logout", { method: "POST" }); } catch { /* clear locally regardless */ }
    setUser(null);
    setPremium(false);
  }, []);

  const value = useMemo(() => ({ user, premium, loading, reload, setUser, logout }), [user, premium, loading, reload, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used inside AuthProvider");
  return ctx;
}

/** Pages a signed-in account without a subscription may still open. */
const SUBSCRIPTION_EXEMPT = ["/billing", "/profile", "/help", "/onboarding", "/admin"];

export function ProtectedRoute({ children }: { children: ReactNode }) {
  const { user, premium, loading } = useAuth();
  const location = useLocation();
  if (loading) {
    return (
      <div className="flex min-h-screen items-center justify-center" aria-busy="true" aria-label="Loading your account">
        <div className="h-9 w-9 animate-spin rounded-full border-2 border-violet/30 border-t-violet" />
      </div>
    );
  }
  if (!user) return <Navigate to={`/login?next=${encodeURIComponent(location.pathname)}`} replace />;
  if (!user.onboardingCompleted && location.pathname !== "/onboarding") {
    return <Navigate to="/onboarding" replace />;
  }
  // The web app is subscription-only as well: the API rejects premium calls with
  // 402 anyway, so routing them to the paywall is the honest UI.
  if (user.onboardingCompleted && !premium && !SUBSCRIPTION_EXEMPT.includes(location.pathname)) {
    return <Navigate to="/billing" replace />;
  }
  return <>{children}</>;
}

export function AdminRoute({ children }: { children: ReactNode }) {
  const { user, loading } = useAuth();
  if (loading) return <div className="p-10 text-center text-muted">Checking permissions…</div>;
  if (!user) return <Navigate to="/login?next=/admin" replace />;
  if (user.role !== "admin") {
    return (
      <div className="mx-auto max-w-lg p-8 text-center">
        <div className="surface rounded-2xl p-8">
          <p className="text-xs font-semibold uppercase tracking-[0.2em] text-rose">403 · Forbidden</p>
          <h1 className="mt-3 text-2xl font-bold">Admin access required</h1>
          <p className="mt-2 text-sm text-muted">This area is restricted. Admin roles are assigned only through a trusted server-side database procedure.</p>
          <a href="/dashboard" className="mt-6 inline-flex rounded-lg bg-violet px-4 py-2 text-sm font-semibold text-white">Back to dashboard</a>
        </div>
      </div>
    );
  }
  return <>{children}</>;
}

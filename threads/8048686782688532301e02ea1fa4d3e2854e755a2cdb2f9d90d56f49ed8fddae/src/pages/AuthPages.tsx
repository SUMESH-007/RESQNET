import { useEffect, useState, type ReactNode } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { api, ApiError, errorMessage } from "../lib/api";
import { useAuth } from "../lib/auth";
import { useSeo } from "../lib/hooks";
import { Badge, Button, Callout, Card, Input, Logo, useToast } from "../components/ui";
import { Icon } from "../components/icons";

function AuthShell({ title, subtitle, children, footer }: { title: string; subtitle: string; children: ReactNode; footer?: ReactNode }) {
  return (
    <div className="relative flex min-h-screen flex-col">
      <div className="absolute inset-0 grid-lines opacity-60" aria-hidden="true" />
      <header className="relative z-10 mx-auto flex w-full max-w-6xl items-center justify-between px-4 py-5 sm:px-6">
        <Logo />
        <Link to="/" className="text-xs text-muted hover:text-ivory">← Back to home</Link>
      </header>
      <main className="relative z-10 mx-auto grid w-full max-w-5xl flex-1 items-center gap-10 px-4 py-10 sm:px-6 lg:grid-cols-[1fr_1.05fr] lg:gap-16">
        <div className="hidden lg:block">
          <Badge tone="violet">Placement practice, gamified</Badge>
          <h1 className="mt-5 text-4xl font-bold leading-tight tracking-tight">Small daily reps.<br /><span className="text-gradient">Visible progress.</span></h1>
          <p className="mt-4 max-w-md text-sm leading-relaxed text-muted">Practise real interview formats, review transparent feedback, and turn your preparation into a streak you want to protect.</p>
          <div className="mt-8 space-y-3">
            {[
              { icon: "swords", title: "Nine practice categories", copy: "HR, technical, aptitude, coding, communication and more." },
              { icon: "bolt", title: "Earn XP for verified work", copy: "Server-side ledger, duplicate protection, no page-refresh rewards." },
              { icon: "chart", title: "See what to improve", copy: "Category analytics and a documented readiness indicator." },
            ].map((f) => (
              <div key={f.title} className="flex gap-3">
                <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg border border-violet/25 bg-violet/10 text-violet-2"><Icon name={f.icon} size={16} /></span>
                <div><p className="text-sm font-medium text-ivory">{f.title}</p><p className="text-xs text-muted">{f.copy}</p></div>
              </div>
            ))}
          </div>
          <p className="mt-8 max-w-sm text-[10px] leading-relaxed text-faint">No placement guarantees. Automated practice feedback is a study aid, not a professional or AI-certified evaluation.</p>
        </div>
        <Card className="w-full p-6 sm:p-8">
          <h2 className="text-2xl font-bold tracking-tight">{title}</h2>
          <p className="mt-1.5 text-sm text-muted">{subtitle}</p>
          <div className="mt-6">{children}</div>
          {footer && <div className="mt-6 border-t border-line/60 pt-4 text-center text-xs text-muted">{footer}</div>}
        </Card>
      </main>
    </div>
  );
}

export function LoginPage() {
  useSeo({ title: "Log in — Interview Arena", description: "Sign in to continue your placement preparation.", noindex: true });
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const { setUser } = useAuth();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const next = params.get("next") ?? "/dashboard";

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setLoading(true); setError(""); setFields({});
    try {
      const result = await api<{ user: Parameters<typeof setUser>[0] }>("/auth/login", { method: "POST", body: { email, password } });
      setUser(result.user);
      navigate(next.startsWith("/") ? next : "/dashboard", { replace: true });
    } catch (err) {
      setError(errorMessage(err));
      if (err instanceof ApiError && err.fields) setFields(err.fields);
    } finally { setLoading(false); }
  }

  return (
    <AuthShell title="Welcome back" subtitle="Continue building your interview readiness."
      footer={<>New here? <Link to="/signup" className="font-semibold text-violet-2 hover:text-violet-3">Create a free account</Link></>}>
      <form onSubmit={submit} className="space-y-4" noValidate>
        {error && <Callout tone="rose">{error}</Callout>}
        <Input label="Email" type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} error={fields.email} placeholder="you@example.com" />
        <div>
          <Input label="Password" type="password" autoComplete="current-password" required value={password} onChange={(e) => setPassword(e.target.value)} error={fields.password} placeholder="Your password" />
          <div className="mt-1.5 text-right"><Link to="/forgot-password" className="text-[11px] text-muted hover:text-violet-2">Forgot password?</Link></div>
        </div>
        <Button type="submit" loading={loading} className="w-full">Log in <Icon name="arrow" size={15} /></Button>
      </form>
    </AuthShell>
  );
}

export function SignupPage() {
  useSeo({ title: "Create your free account — Interview Arena", description: "Start practising interview questions, earning XP and tracking your readiness for free.", noindex: true });
  const [displayName, setDisplayName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [devToken, setDevToken] = useState<string | null>(null);
  const { setUser, reload } = useAuth();
  const navigate = useNavigate();

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setFields({});
    if (password !== confirm) { setFields({ confirm: "Passwords do not match." }); return; }
    setLoading(true); setError("");
    try {
      const result = await api<{ user: Parameters<typeof setUser>[0]; devVerificationToken?: string }>("/auth/signup", {
        method: "POST", body: { displayName, email, password },
      });
      setDevToken(result.devVerificationToken ?? null);
      setUser(result.user);
      await reload();
      if (result.devVerificationToken) {
        // Development only: show the verification link so local testing works without email delivery.
        navigate(`/onboarding?verify=${encodeURIComponent(result.devVerificationToken)}`, { replace: true });
      } else {
        navigate("/onboarding", { replace: true });
      }
    } catch (err) {
      setError(errorMessage(err));
      if (err instanceof ApiError && err.fields) setFields(err.fields);
    } finally { setLoading(false); }
  }

  return (
    <AuthShell title="Create your account" subtitle="Free to start. Your practice history is private to you."
      footer={<>Already have an account? <Link to="/login" className="font-semibold text-violet-2 hover:text-violet-3">Log in</Link></>}>
      <form onSubmit={submit} className="space-y-4" noValidate>
        {error && <Callout tone="rose">{error}</Callout>}
        {devToken && (
          <Callout tone="amber" title="Development verification link">
            Email delivery is not configured locally. <Link className="underline" to={`/verify-email?token=${encodeURIComponent(devToken)}`}>Verify this account</Link>. This token is never returned in production.
          </Callout>
        )}
        <Input label="Display name" required value={displayName} onChange={(e) => setDisplayName(e.target.value)} error={fields.displayName} maxLength={40} placeholder="How should we address you?" hint="This name appears on leaderboards if your profile is public." />
        <Input label="Email" type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} error={fields.email} placeholder="you@example.com" />
        <Input label="Password" type="password" autoComplete="new-password" required value={password} onChange={(e) => setPassword(e.target.value)} error={fields.password} hint="At least 8 characters, including a letter and a number." placeholder="Create a password" />
        <Input label="Confirm password" type="password" autoComplete="new-password" required value={confirm} onChange={(e) => setConfirm(e.target.value)} error={fields.confirm} placeholder="Repeat your password" />
        <Button type="submit" loading={loading} className="w-full">Create free account</Button>
        <p className="text-center text-[10px] leading-relaxed text-faint">By creating an account you agree to the <Link to="/terms" className="underline">Terms</Link> and <Link to="/privacy" className="underline">Privacy Policy</Link>.</p>
      </form>
    </AuthShell>
  );
}

export function ForgotPasswordPage() {
  useSeo({ title: "Reset your password — Interview Arena", noindex: true });
  const [email, setEmail] = useState("");
  const [loading, setLoading] = useState(false);
  const [message, setMessage] = useState("");
  const [devToken, setDevToken] = useState<string | null>(null);
  const [error, setError] = useState("");

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setLoading(true); setError(""); setMessage("");
    try {
      const result = await api<{ message: string; devResetToken?: string }>("/auth/forgot-password", { method: "POST", body: { email } });
      setMessage(result.message);
      setDevToken(result.devResetToken ?? null);
    } catch (err) { setError(errorMessage(err)); }
    finally { setLoading(false); }
  }

  return (
    <AuthShell title="Forgot your password?" subtitle="Enter your email and we will create a secure reset link. We never reveal whether an account exists."
      footer={<Link to="/login" className="font-semibold text-violet-2">Back to login</Link>}>
      <form onSubmit={submit} className="space-y-4">
        {error && <Callout tone="rose">{error}</Callout>}
        {message && (
          <Callout tone="mint" title="Check your inbox">
            {message}
            {devToken && <div className="mt-2"><Link className="break-all underline" to={`/reset-password?token=${encodeURIComponent(devToken)}`}>Development reset link</Link><p className="mt-1 text-[10px]">Shown only in local development because email delivery is not configured.</p></div>}
          </Callout>
        )}
        <Input label="Email" type="email" required value={email} onChange={(e) => setEmail(e.target.value)} placeholder="you@example.com" />
        <Button type="submit" loading={loading} className="w-full">Create reset link</Button>
      </form>
    </AuthShell>
  );
}

export function ResetPasswordPage() {
  useSeo({ title: "Choose a new password — Interview Arena", noindex: true });
  const [params] = useSearchParams();
  const token = params.get("token") ?? "";
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});
  const [error, setError] = useState("");
  const [success, setSuccess] = useState(false);
  const [loading, setLoading] = useState(false);
  const toast = useToast();

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    if (password !== confirm) { setFields({ confirm: "Passwords do not match." }); return; }
    setLoading(true); setError(""); setFields({});
    try {
      await api("/auth/reset-password", { method: "POST", body: { token, password } });
      setSuccess(true);
      toast("Password updated. Sign in with your new password.", "success");
    } catch (err) {
      setError(errorMessage(err));
      if (err instanceof ApiError && err.fields) setFields(err.fields);
    } finally { setLoading(false); }
  }

  return (
    <AuthShell title="Choose a new password" subtitle="This link can be used once. Signing in again will be required."
      footer={<Link to="/login" className="font-semibold text-violet-2">Back to login</Link>}>
      {!token ? (
        <Callout tone="rose" title="Missing reset token">Open the full reset link from your email. Development links are shown on the forgot-password page.</Callout>
      ) : success ? (
        <div className="space-y-4">
          <Callout tone="mint" title="Password updated">Your password has been changed and all other sessions were signed out.</Callout>
          <Link to="/login"><Button className="w-full">Go to login</Button></Link>
        </div>
      ) : (
        <form onSubmit={submit} className="space-y-4">
          {error && <Callout tone="rose">{error}</Callout>}
          <Input label="New password" type="password" autoComplete="new-password" required value={password} onChange={(e) => setPassword(e.target.value)} error={fields.password} hint="At least 8 characters, including a letter and a number." />
          <Input label="Confirm new password" type="password" autoComplete="new-password" required value={confirm} onChange={(e) => setConfirm(e.target.value)} error={fields.confirm} />
          <Button type="submit" loading={loading} className="w-full">Update password</Button>
        </form>
      )}
    </AuthShell>
  );
}

export function VerifyEmailPage() {
  useSeo({ title: "Verify your email — Interview Arena", noindex: true });
  const [params] = useSearchParams();
  const token = params.get("token") ?? "";
  const { user, reload } = useAuth();
  const [state, setState] = useState<"idle" | "loading" | "success" | "error">(token ? "loading" : "idle");
  const [message, setMessage] = useState("");
  const [resending, setResending] = useState(false);
  const [devToken, setDevToken] = useState<string | null>(null);
  const toast = useToast();

  useEffect(() => {
    if (!token) return;
    let active = true;
    api<{ message: string }>("/auth/verify-email", { method: "POST", body: { token } })
      .then((result) => { if (active) { setState("success"); setMessage(result.message); void reload(); } })
      .catch((err) => { if (active) { setState("error"); setMessage(errorMessage(err)); } });
    return () => { active = false; };
  }, [token, reload]);

  async function resend() {
    setResending(true);
    try {
      const result = await api<{ message: string; devVerificationToken?: string }>("/auth/resend-verification", { method: "POST" });
      setMessage(result.message);
      setDevToken(result.devVerificationToken ?? null);
      toast(result.message, "success");
    } catch (err) { toast(errorMessage(err), "error"); }
    finally { setResending(false); }
  }

  return (
    <AuthShell title="Email verification" subtitle="Verified email helps protect account recovery and notifications."
      footer={<Link to="/dashboard" className="font-semibold text-violet-2">Continue to dashboard</Link>}>
      <div className="space-y-4">
        {state === "loading" && <div className="flex items-center gap-3 text-sm text-muted"><span className="h-5 w-5 animate-spin rounded-full border-2 border-violet/30 border-t-violet" /> Verifying your link…</div>}
        {state === "success" && <Callout tone="mint" title="Email verified">{message}</Callout>}
        {state === "error" && <Callout tone="rose" title="Verification failed">{message}</Callout>}
        {state === "idle" && (
          <Callout tone="amber" title="No verification token">Open the verification link from your email. In local development, the token is shown after signup because email delivery is not configured.</Callout>
        )}
        {user && !user.emailVerified && (
          <Button variant="secondary" onClick={resend} loading={resending} className="w-full">
            <Icon name="refresh" size={15} /> Send a new verification link
          </Button>
        )}
        {devToken && (
          <Callout tone="amber" title="Development link">
            <Link className="break-all underline" to={`/verify-email?token=${encodeURIComponent(devToken)}`}>Open this verification link</Link>
          </Callout>
        )}
        {user?.emailVerified && <Badge tone="mint"><Icon name="check" size={10} /> Your email is verified</Badge>}
        <p className="text-[10px] leading-relaxed text-faint">Production email delivery requires a configured transactional email provider. Until then, verification links are not emailed. The app remains usable, and this limitation is shown in the documentation.</p>
      </div>
    </AuthShell>
  );
}

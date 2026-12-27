import { useEffect, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useAuth } from "../lib/auth";
import { useApi, useSeo } from "../lib/hooks";
import type { Category } from "../lib/types";
import { Badge, Button, Callout, Card, Input, Progress, Select, Textarea, cn, useToast } from "../components/ui";
import { Icon } from "../components/icons";

const educationLevels = ["Class 12", "Diploma", "B.Tech / B.E.", "BCA", "BSc", "BCom", "BBA", "MCA", "MBA", "Other"];
const targetRoles = ["Software Developer", "Data Analyst", "Business Analyst", "QA / Tester", "Support Engineer", "Product Associate", "Marketing Associate", "Finance Analyst", "Not sure yet"];
const experienceLevels = ["Student", "Fresher (0 years)", "0–1 years", "1–2 years", "2+ years"];
const goals = ["Prepare for campus placements", "Prepare for off-campus job applications", "Improve interview confidence", "Practise aptitude for exams", "Build communication skills"];

export default function Onboarding() {
  useSeo({ title: "Set up your arena — Interview Arena", noindex: true });
  const { user, reload } = useAuth();
  const navigate = useNavigate();
  const toast = useToast();
  const [step, setStep] = useState(0);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [displayName, setDisplayName] = useState(user?.displayName ?? "");
  const [educationLevel, setEducationLevel] = useState("");
  const [degree, setDegree] = useState("");
  const [graduationYear, setGraduationYear] = useState("");
  const [targetRole, setTargetRole] = useState("");
  const [experienceLevel, setExperienceLevel] = useState("Student");
  const [goal, setGoal] = useState("");
  const [preferred, setPreferred] = useState<string[]>([]);
  const [params, setParams] = useSearchParams();
  const { data: catData } = useApi<{ categories: Category[] }>("/categories");
  const categories = catData?.categories ?? [];
  const thisYear = new Date().getFullYear();
  const years = Array.from({ length: 9 }, (_, i) => thisYear - 2 + i);

  /**
   * Signup passes a development verification token here because email delivery is
   * not configured locally. Consume it once, then drop it from the URL so a refresh
   * or a shared link cannot replay it.
   */
  useEffect(() => {
    const token = params.get("verify");
    if (!token) return;
    let cancelled = false;
    void (async () => {
      try {
        await api("/auth/verify-email", { method: "POST", body: { token } });
        if (!cancelled) await reload();
      } catch {
        // Leave the unverified banner in place; the user can request a fresh link.
      }
      if (!cancelled) {
        params.delete("verify");
        setParams(params, { replace: true });
      }
    })();
    return () => { cancelled = true; };
  }, [params, reload, setParams]);

  async function finish(skip = false) {
    setSaving(true); setError("");
    try {
      await api("/profile/onboarding", {
        method: "POST",
        body: skip ? { skipped: true } : {
          displayName: displayName.trim() || undefined,
          educationLevel: educationLevel || undefined,
          degree: degree.trim() || undefined,
          graduationYear: graduationYear ? Number(graduationYear) : undefined,
          targetRole: targetRole || undefined,
          experienceLevel: experienceLevel || undefined,
          preparationGoal: goal || undefined,
          preferredCategories: preferred,
        },
      });
      await reload();
      toast(skip ? "You can personalise your profile later." : "Your arena is ready. Start your first session.", "success");
      navigate("/dashboard", { replace: true });
    } catch (err) {
      setError(errorMessage(err));
    } finally { setSaving(false); }
  }

  if (user?.onboardingCompleted) {
    return (
      <div className="mx-auto max-w-lg py-10">
        <Card className="p-8 text-center">
          <Icon name="check" size={26} className="mx-auto text-mint" />
          <h1 className="mt-3 text-xl font-bold">Onboarding is already complete</h1>
          <p className="mt-2 text-sm text-muted">You can update these details anytime from Profile and Settings.</p>
          <div className="mt-5 flex justify-center gap-2">
            <Link to="/dashboard"><Button>Go to dashboard</Button></Link>
            <Link to="/profile"><Button variant="secondary">Edit profile</Button></Link>
          </div>
        </Card>
      </div>
    );
  }

  return (
    <div className="relative mx-auto max-w-2xl">
      <div className="absolute -top-10 left-1/2 -z-10 h-64 w-96 -translate-x-1/2 rounded-full bg-violet/15 blur-[100px]" aria-hidden="true" />
      <div className="mb-6 text-center">
        <Badge tone="violet">Quick setup · about 1 minute</Badge>
        <h1 className="mt-3 text-2xl font-bold tracking-tight sm:text-3xl">Build your practice arena</h1>
        <p className="mx-auto mt-2 max-w-md text-sm text-muted">These answers personalise recommendations. Optional questions can be skipped, and you can change everything later.</p>
      </div>
      <div className="mb-5">
        <div className="mb-1.5 flex justify-between text-[11px] text-faint"><span>Step {step + 1} of 3</span><span>{Math.round(((step + 1) / 3) * 100)}%</span></div>
        <Progress value={step + 1} max={3} label="Onboarding progress" />
      </div>
      <Card className="p-6 sm:p-7">
        {error && <div className="mb-4"><Callout tone="rose">{error}</Callout></div>}
        {step === 0 && (
          <div className="space-y-4">
            <div>
              <h2 className="text-lg font-semibold">About your studies</h2>
              <p className="text-xs text-muted">Used to tailor interview advice to your stage.</p>
            </div>
            <Input label="Display name" value={displayName} onChange={(e) => setDisplayName(e.target.value)} maxLength={40} hint="Shown to you and, if public, on the leaderboard." />
            <Select label="Education level" value={educationLevel} onChange={(e) => setEducationLevel(e.target.value)} optional>
              <option value="">Select education level</option>
              {educationLevels.map((l) => <option key={l} value={l}>{l}</option>)}
            </Select>
            <Input label="Degree or course" value={degree} onChange={(e) => setDegree(e.target.value)} placeholder="e.g. BCA, B.Tech Computer Science" maxLength={120} optional />
            <Select label="Graduation year" value={graduationYear} onChange={(e) => setGraduationYear(e.target.value)} optional>
              <option value="">Select graduation year</option>
              {years.map((y) => <option key={y} value={y}>{y}</option>)}
            </Select>
          </div>
        )}
        {step === 1 && (
          <div className="space-y-4">
            <div>
              <h2 className="text-lg font-semibold">Your target</h2>
              <p className="text-xs text-muted">Helps us recommend relevant categories, not limit what you can practise.</p>
            </div>
            <Select label="Target role" value={targetRole} onChange={(e) => setTargetRole(e.target.value)} optional>
              <option value="">Select a target role</option>
              {targetRoles.map((r) => <option key={r} value={r}>{r}</option>)}
            </Select>
            <Select label="Experience level" value={experienceLevel} onChange={(e) => setExperienceLevel(e.target.value)} optional>
              {experienceLevels.map((l) => <option key={l} value={l}>{l}</option>)}
            </Select>
            <Textarea label="Main preparation goal" value={goal} onChange={(e) => setGoal(e.target.value)} placeholder="What would make this preparation successful for you?" maxLength={300} rows={3} optional />
          </div>
        )}
        {step === 2 && (
          <div className="space-y-4">
            <div>
              <h2 className="text-lg font-semibold">Favourite practice areas</h2>
              <p className="text-xs text-muted">Pick a few to prioritise. This does not lock any category.</p>
            </div>
            <div className="grid gap-2 sm:grid-cols-2">
              {categories.map((cat) => {
                const active = preferred.includes(cat.slug);
                return (
                  <button key={cat.id} type="button" onClick={() => setPreferred((p) => active ? p.filter((s) => s !== cat.slug) : [...p, cat.slug])}
                    aria-pressed={active}
                    className={cn("flex items-center gap-2.5 rounded-xl border p-3 text-left text-xs transition-colors", active ? "border-violet/60 bg-violet/10 text-violet-3" : "border-line bg-night-2/50 text-muted hover:border-line-bright")}>
                    <span className={cn("flex h-7 w-7 items-center justify-center rounded-lg", active ? "bg-violet/20" : "bg-white/5")}><Icon name={cat.iconKey} size={14} /></span>
                    <span className="font-medium">{cat.name}</span>
                    {active && <Icon name="check" size={13} className="ml-auto" />}
                  </button>
                );
              })}
            </div>
            <Callout tone="violet" title="You are in control">
              Practice history stays private. Leaderboard visibility can be set to private at any time in Profile and Settings.
            </Callout>
          </div>
        )}
        <div className="mt-6 flex flex-wrap items-center justify-between gap-3 border-t border-line/60 pt-5">
          <button type="button" onClick={() => finish(true)} disabled={saving} className="text-xs text-faint underline-offset-2 hover:text-muted hover:underline">Skip setup for now</button>
          <div className="flex gap-2">
            {step > 0 && <Button variant="secondary" onClick={() => setStep((s) => s - 1)}>Back</Button>}
            {step < 2 ? <Button onClick={() => setStep((s) => s + 1)}>Continue <Icon name="arrow" size={14} /></Button> : <Button onClick={() => finish(false)} loading={saving}>Enter the Arena <Icon name="swords" size={15} /></Button>}
          </div>
        </div>
      </Card>
    </div>
  );
}

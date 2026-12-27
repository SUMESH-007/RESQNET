import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { api, ApiError, errorMessage } from "../lib/api";
import { useAuth } from "../lib/auth";
import { useApi, useSeo, formatDate } from "../lib/hooks";
import type { Category, Profile as ProfileType } from "../lib/types";
import { PageHeader } from "../components/Layout";
import { Avatar, Badge, Button, Callout, Card, CardHeader, Dialog, Input, PageSkeleton, Select, Textarea, Toggle, cn, useToast } from "../components/ui";
import { Icon } from "../components/icons";

const educationLevels = ["Class 12", "Diploma", "B.Tech / B.E.", "BCA", "BSc", "BCom", "BBA", "MCA", "MBA", "Other"];
const experienceLevels = ["Student", "Fresher (0 years)", "0–1 years", "1–2 years", "2+ years"];

export default function Profile() {
  useSeo({ title: "Profile and Settings — Interview Arena", noindex: true });
  const { data, loading, error, reload } = useApi<{ profile: ProfileType }>("/profile");
  const { data: catData } = useApi<{ categories: Category[] }>("/categories");
  const { reload: reloadAuth, logout } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [saving, setSaving] = useState(false);
  const [fields, setFields] = useState<Record<string, string>>({});
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deletePassword, setDeletePassword] = useState("");
  const [deleteConfirm, setDeleteConfirm] = useState("");
  const [deleting, setDeleting] = useState(false);
  const [pwCurrent, setPwCurrent] = useState("");
  const [pwNew, setPwNew] = useState("");
  const [pwConfirm, setPwConfirm] = useState("");
  const [pwSaving, setPwSaving] = useState(false);
  const [form, setForm] = useState({
    displayName: "", avatarUrl: "", educationLevel: "", degree: "", graduationYear: "",
    targetRole: "", experienceLevel: "", preparationGoal: "", preferredCategories: [] as string[],
    leaderboardVisibility: "public" as "public" | "private", notifyEmail: true, notifyQuests: true,
  });

  useEffect(() => {
    if (!data) return;
    const p = data.profile;
    setForm({
      displayName: p.displayName ?? "", avatarUrl: p.avatarUrl ?? "", educationLevel: p.educationLevel ?? "",
      degree: p.degree ?? "", graduationYear: p.graduationYear ? String(p.graduationYear) : "",
      targetRole: p.targetRole ?? "", experienceLevel: p.experienceLevel ?? "", preparationGoal: p.preparationGoal ?? "",
      preferredCategories: p.preferredCategories ?? [], leaderboardVisibility: p.leaderboardVisibility,
      notifyEmail: p.notifyEmail, notifyQuests: p.notifyQuests,
    });
  }, [data]);

  async function save() {
    setSaving(true); setFields({});
    try {
      await api("/profile", {
        method: "PATCH",
        body: {
          displayName: form.displayName.trim(),
          avatarUrl: form.avatarUrl.trim() || null,
          educationLevel: form.educationLevel || null,
          degree: form.degree.trim() || null,
          graduationYear: form.graduationYear ? Number(form.graduationYear) : null,
          targetRole: form.targetRole.trim() || null,
          experienceLevel: form.experienceLevel || null,
          preparationGoal: form.preparationGoal.trim() || null,
          preferredCategories: form.preferredCategories,
          leaderboardVisibility: form.leaderboardVisibility,
          notifyEmail: form.notifyEmail,
          notifyQuests: form.notifyQuests,
        },
      });
      toast("Profile settings saved.", "success");
      reload();
      void reloadAuth();
    } catch (err) {
      if (err instanceof ApiError && err.fields) setFields(err.fields);
      toast(errorMessage(err), "error");
    } finally { setSaving(false); }
  }

  async function changePassword(e: React.FormEvent) {
    e.preventDefault();
    if (pwNew !== pwConfirm) { toast("New passwords do not match.", "error"); return; }
    setPwSaving(true);
    try {
      await api("/auth/change-password", { method: "POST", body: { currentPassword: pwCurrent, newPassword: pwNew } });
      toast("Password changed. Other devices were signed out.", "success");
      setPwCurrent(""); setPwNew(""); setPwConfirm("");
    } catch (err) { toast(errorMessage(err), "error"); }
    finally { setPwSaving(false); }
  }

  async function deleteAccount() {
    setDeleting(true);
    try {
      await api("/profile/account", { method: "DELETE", body: { password: deletePassword, confirmation: deleteConfirm } });
      toast("Account deleted. You have been signed out.", "success");
      await logout();
      navigate("/", { replace: true });
    } catch (err) { toast(errorMessage(err), "error"); }
    finally { setDeleting(false); }
  }

  if (loading) return <PageSkeleton />;
  if (error || !data) return <Card className="p-6 text-sm text-rose">{error ?? "Profile could not be loaded."}</Card>;
  const p = data.profile;
  const categories = catData?.categories ?? [];
  const yearOptions = Array.from({ length: 9 }, (_, i) => new Date().getFullYear() - 2 + i);

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Profile and Settings" title="Your account, your rules"
        description="Update your practice preferences, privacy and security. XP, achievements and billing status cannot be edited here."
        actions={<Button onClick={save} loading={saving}>Save changes</Button>} />

      <div className="grid gap-4 lg:grid-cols-[1fr_1.6fr]">
        <div className="space-y-4">
          <Card className="p-5">
            <div className="flex items-center gap-4">
              {form.avatarUrl ? <img src={form.avatarUrl} alt="" className="h-14 w-14 rounded-full object-cover ring-1 ring-line" onError={(e) => { (e.currentTarget as HTMLImageElement).style.display = "none"; }} /> : <Avatar name={form.displayName || p.displayName} size={56} />}
              <div className="min-w-0"><p className="truncate text-sm font-semibold">{p.displayName}</p><p className="truncate text-xs text-faint">{p.email}</p><div className="mt-1 flex flex-wrap gap-1">{p.emailVerified ? <Badge tone="mint">Verified</Badge> : <Badge tone="amber">Unverified</Badge>}<Badge tone="violet">Level {p.level}</Badge>{p.role === "admin" && <Badge tone="cyan">Admin</Badge>}</div></div>
            </div>
            <div className="mt-4 grid grid-cols-2 gap-2 text-center">
              <div className="rounded-lg border border-line bg-night-2/50 p-2"><p className="text-lg font-bold">{p.xp.toLocaleString("en-IN")}</p><p className="text-[9px] uppercase tracking-wider text-faint">Total XP</p></div>
              <div className="rounded-lg border border-line bg-night-2/50 p-2"><p className="text-lg font-bold">{p.streak.current}</p><p className="text-[9px] uppercase tracking-wider text-faint">Day streak</p></div>
            </div>
            <div className="mt-3 space-y-1 text-[11px] text-faint">
              <p>Member since {formatDate(p.createdAt)}</p>
              <p>Plan: {p.premium ? "Arena Pro" : "Arena Free"} · <Link to="/billing" className="text-violet-2">Manage</Link></p>
            </div>
          </Card>
          <Card className="p-5">
            <h2 className="text-sm font-semibold">Account protection</h2>
            <p className="mt-1 text-[11px] leading-relaxed text-muted">Your password is stored as a salted PBKDF2 hash. Session cookies are HttpOnly and SameSite=Lax.</p>
            {!p.emailVerified && <div className="mt-3"><Link to="/verify-email"><Button size="sm" variant="secondary">Verify email</Button></Link></div>}
            <div className="mt-3 rounded-lg border border-line bg-night-2/50 p-3 text-[10px] leading-relaxed text-faint">Protected fields (XP, achievements, subscription status, admin role) are server-controlled and cannot be changed from this form.</div>
          </Card>
        </div>

        <div className="space-y-4">
          <Card>
            <CardHeader title="Personal details" subtitle="Shown in the app and on public leaderboards if enabled" icon="user" />
            <div className="grid gap-4 p-5 sm:grid-cols-2">
              <div className="sm:col-span-2"><Input label="Display name" value={form.displayName} onChange={(e) => setForm({ ...form, displayName: e.target.value })} error={fields.displayName} maxLength={40} /></div>
              <div className="sm:col-span-2"><Input label="Avatar image URL" value={form.avatarUrl} onChange={(e) => setForm({ ...form, avatarUrl: e.target.value })} error={fields.avatarUrl} placeholder="https://…" optional hint="Image uploads are not available in this MVP. Use an https image URL." /></div>
              <Select label="Education level" value={form.educationLevel} onChange={(e) => setForm({ ...form, educationLevel: e.target.value })} optional>
                <option value="">Not set</option>
                {educationLevels.map((l) => <option key={l} value={l}>{l}</option>)}
              </Select>
              <Input label="Degree or course" value={form.degree} onChange={(e) => setForm({ ...form, degree: e.target.value })} maxLength={120} optional />
              <Select label="Graduation year" value={form.graduationYear} onChange={(e) => setForm({ ...form, graduationYear: e.target.value })} optional>
                <option value="">Not set</option>
                {yearOptions.map((y) => <option key={y} value={y}>{y}</option>)}
              </Select>
              <Select label="Experience level" value={form.experienceLevel} onChange={(e) => setForm({ ...form, experienceLevel: e.target.value })} optional>
                <option value="">Not set</option>
                {experienceLevels.map((l) => <option key={l} value={l}>{l}</option>)}
              </Select>
              <div className="sm:col-span-2"><Input label="Target role" value={form.targetRole} onChange={(e) => setForm({ ...form, targetRole: e.target.value })} maxLength={120} optional /></div>
              <div className="sm:col-span-2"><Textarea label="Preparation goal" value={form.preparationGoal} onChange={(e) => setForm({ ...form, preparationGoal: e.target.value })} maxLength={300} rows={3} optional /></div>
            </div>
          </Card>

          <Card>
            <CardHeader title="Practice preferences" subtitle="Prioritise categories without locking others" icon="target" />
            <div className="p-5">
              <div className="grid gap-2 sm:grid-cols-2">
                {categories.map((cat) => {
                  const active = form.preferredCategories.includes(cat.slug);
                  return (
                    <button key={cat.id} type="button" aria-pressed={active}
                      onClick={() => setForm({ ...form, preferredCategories: active ? form.preferredCategories.filter((s) => s !== cat.slug) : [...form.preferredCategories, cat.slug] })}
                      className={cn("flex items-center gap-2 rounded-lg border px-3 py-2 text-left text-[11px] transition-colors", active ? "border-violet/50 bg-violet/10 text-violet-3" : "border-line bg-night-2/40 text-muted hover:border-line-bright")}>
                      <Icon name={cat.iconKey} size={13} /> {cat.name}{active && <Icon name="check" size={12} className="ml-auto" />}
                    </button>
                  );
                })}
              </div>
            </div>
          </Card>

          <Card>
            <CardHeader title="Privacy and notifications" subtitle="Control your leaderboard presence and alerts" icon="shield" />
            <div className="space-y-3 p-5">
              <Select label="Leaderboard visibility" value={form.leaderboardVisibility} onChange={(e) => setForm({ ...form, leaderboardVisibility: e.target.value as "public" | "private" })}
                hint="Private profiles are excluded from public rankings. Your email is never shown on the leaderboard.">
                <option value="public">Public — show my display name, level, XP and badges</option>
                <option value="private">Private — exclude me from rankings</option>
              </Select>
              <Toggle checked={form.notifyEmail} onChange={(v) => setForm({ ...form, notifyEmail: v })} label="Account emails" description="Security and account notices. Transactional email delivery is not configured yet, so nothing is sent today." />
              <Toggle checked={form.notifyQuests} onChange={(v) => setForm({ ...form, notifyQuests: v })} label="Quest reminders" description="Preference saved. Automated reminders require an email provider, which is not configured in this MVP." />
              <Callout tone="violet" title="Dark theme only">
                The Arena is designed as a consistent dark interface. A light theme is not offered rather than shipping an inconsistent half-theme.
              </Callout>
            </div>
          </Card>
        </div>
      </div>

      <Card id="security">
        <CardHeader title="Password and security" subtitle="Change your password; other sessions are signed out" icon="shield" />
        <form onSubmit={changePassword} className="grid gap-4 p-5 sm:grid-cols-3">
          <Input label="Current password" type="password" autoComplete="current-password" value={pwCurrent} onChange={(e) => setPwCurrent(e.target.value)} required />
          <Input label="New password" type="password" autoComplete="new-password" value={pwNew} onChange={(e) => setPwNew(e.target.value)} required hint="8+ characters, letter and number." />
          <Input label="Confirm new password" type="password" autoComplete="new-password" value={pwConfirm} onChange={(e) => setPwConfirm(e.target.value)} required />
          <div className="sm:col-span-3"><Button type="submit" loading={pwSaving} variant="secondary">Update password</Button></div>
        </form>
      </Card>

      <Card className="border-rose/25 p-5">
        <div className="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
          <div><h2 className="text-sm font-semibold text-rose">Delete account</h2><p className="mt-1 max-w-2xl text-[11px] leading-relaxed text-muted">This permanently deletes your profile, practice sessions, answers, XP ledger, achievements, streaks and subscription record. It cannot be undone.</p></div>
          <Button variant="danger" size="sm" onClick={() => setDeleteOpen(true)}>Delete my account</Button>
        </div>
      </Card>

      <div className="flex justify-end"><Button onClick={save} loading={saving}>Save changes</Button></div>

      <Dialog open={deleteOpen} onClose={() => setDeleteOpen(false)} title="Delete your account permanently?"
        description="This cannot be undone. All practice records and progress will be removed from the database."
        footer={<>
          <Button variant="secondary" onClick={() => setDeleteOpen(false)}>Cancel</Button>
          <Button variant="danger" onClick={deleteAccount} loading={deleting} disabled={deleteConfirm !== "DELETE" || !deletePassword}>Permanently delete</Button>
        </>}>
        <div className="space-y-3">
          <Callout tone="rose" title="Irreversible action">If you want to keep your history, cancel and simply stop practising instead.</Callout>
          <Input label="Your password" type="password" value={deletePassword} onChange={(e) => setDeletePassword(e.target.value)} autoComplete="current-password" />
          <Input label="Type DELETE to confirm" value={deleteConfirm} onChange={(e) => setDeleteConfirm(e.target.value)} placeholder="DELETE" />
        </div>
      </Dialog>
    </div>
  );
}

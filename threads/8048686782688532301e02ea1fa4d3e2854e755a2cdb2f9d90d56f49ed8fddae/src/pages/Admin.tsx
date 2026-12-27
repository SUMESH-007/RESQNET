import { useEffect, useState } from "react";
import { api, errorMessage } from "../lib/api";
import { useApi, useSeo, formatDate } from "../lib/hooks";
import { PageHeader } from "../components/Layout";
import {
  Badge, Button, Callout, Card, CardHeader, Dialog, EmptyState, Input, PageSkeleton, Select,
  StatCard, Textarea, Tabs, cn, useToast,
} from "../components/ui";
import { Icon } from "../components/icons";

type Tab = "overview" | "questions" | "categories" | "gamification" | "config" | "support" | "reports" | "payments" | "announcements" | "users" | "audit";

interface AdminQuestion {
  id: string; categoryId: string; categoryName: string; topic: string; questionText: string;
  questionType: string; difficulty: string; options: Array<{ key: string; text: string }> | null;
  correctAnswer: string | null; explanation: string | null; sampleAnswer: string | null;
  rubric: { key_points: Array<{ point: string; keywords: string[] }>; min_words?: number } | null;
  starterCode: string | null; isPremium: boolean; isActive: boolean; createdAt: string;
}

export default function Admin() {
  useSeo({ title: "Admin — Interview Arena", noindex: true });
  const [tab, setTab] = useState<Tab>("overview");
  const tabs: Array<{ value: Tab; label: string }> = [
    { value: "overview", label: "Overview" }, { value: "questions", label: "Questions" }, { value: "categories", label: "Categories" },
    { value: "gamification", label: "Quests & badges" }, { value: "config", label: "XP config" }, { value: "support", label: "Support" },
    { value: "reports", label: "Reports" }, { value: "payments", label: "Payments" }, { value: "announcements", label: "Announcements" },
    { value: "users", label: "Users" }, { value: "audit", label: "Audit log" },
  ];
  return (
    <div className="space-y-5">
      <PageHeader eyebrow="Operations" title="Admin dashboard"
        description="Content, configuration and moderation. Authorization is enforced on every server endpoint, not by hidden buttons." />
      <div className="flex flex-wrap gap-1 rounded-xl border border-line bg-night-2/70 p-1">
        {tabs.map((t) => (
          <button key={t.value} onClick={() => setTab(t.value)} className={cn("rounded-lg px-3 py-1.5 text-[11px] font-semibold transition-colors", tab === t.value ? "bg-violet/20 text-violet-3" : "text-muted hover:text-ivory")}>{t.label}</button>
        ))}
      </div>
      {tab === "overview" && <OverviewTab />}
      {tab === "questions" && <QuestionsTab />}
      {tab === "categories" && <CategoriesTab />}
      {tab === "gamification" && <GamificationTab />}
      {tab === "config" && <ConfigTab />}
      {tab === "support" && <SupportTab />}
      {tab === "reports" && <ReportsTab />}
      {tab === "payments" && <PaymentsTab />}
      {tab === "announcements" && <AnnouncementsTab />}
      {tab === "users" && <UsersTab />}
      {tab === "audit" && <AuditTab />}
    </div>
  );
}

function OverviewTab() {
  const { data, loading, error } = useApi<{ metrics: Record<string, number | null>; recentAudit: Array<{ action: string; entityType: string | null; createdAt: string }>; note: string }>("/admin/overview");
  if (loading) return <PageSkeleton />;
  if (error || !data) return <Card className="p-5 text-sm text-rose">{error ?? "Could not load metrics."}</Card>;
  const m = data.metrics;
  return (
    <div className="space-y-4">
      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <StatCard icon="users" label="Total users" value={m.users ?? 0} sub={`${m.verifiedUsers ?? 0} verified`} tone="violet" />
        <StatCard icon="chart" label="Active users (7d)" value={m.activeUsers7d ?? 0} sub={`${m.newUsers7d ?? 0} new`} tone="cyan" />
        <StatCard icon="terminal" label="Completed sessions" value={m.completedSessions ?? 0} sub={`${m.attempts ?? 0} attempts`} tone="mint" />
        <StatCard icon="target" label="Platform accuracy" value={m.accuracy === null ? "—" : `${m.accuracy}%`} sub="Auto-scored only" tone="amber" />
        <StatCard icon="bolt" label="XP awarded" value={Number(m.xpAwarded ?? 0).toLocaleString("en-IN")} tone="violet" />
        <StatCard icon="award" label="Achievements unlocked" value={m.achievementsUnlocked ?? 0} tone="amber" />
        <StatCard icon="card" label="Pro subscriptions" value={m.premiumSubscriptions ?? 0} sub="Payments not live" tone="cyan" />
        <StatCard icon="help" label="Open support" value={m.openSupport ?? 0} sub={`${m.openReports ?? 0} open reports`} tone="rose" />
      </div>
      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader title="Recent audit events" icon="shield" />
          {data.recentAudit.length ? <div className="divide-y divide-line/40">{data.recentAudit.map((a, i) => <div key={i} className="flex items-center justify-between gap-3 px-5 py-2.5 text-[11px]"><span className="text-muted">{a.action}</span><span className="text-faint">{formatDate(a.createdAt, true)}</span></div>)}</div> : <EmptyState title="No audit events" description="Privileged actions will be logged here." />}
        </Card>
        <Card className="p-5">
          <h2 className="text-sm font-semibold">Operational notes</h2>
          <ul className="mt-3 space-y-2 text-[11px] leading-relaxed text-muted">
            <li>• Admin roles are assigned only through a trusted database procedure, never this UI.</li>
            <li>• Live payments are disabled; checkout cannot grant premium.</li>
            <li>• Correct answers are returned only to admins and only after user submission.</li>
            <li>• {data.note}</li>
          </ul>
        </Card>
      </div>
    </div>
  );
}

function QuestionsTab() {
  const [page, setPage] = useState(1);
  const [search, setSearch] = useState("");
  const [category, setCategory] = useState("");
  const [editing, setEditing] = useState<AdminQuestion | null>(null);
  const [creating, setCreating] = useState(false);
  const query = `/admin/questions?page=${page}&q=${encodeURIComponent(search)}&category=${encodeURIComponent(category)}`;
  const { data, loading, error, reload } = useApi<{ questions: AdminQuestion[]; categories: Array<{ id: string; name: string }>; total: number; pageSize: number }>(query, [page, search, category]);
  return (
    <div className="space-y-3">
      <Card>
        <div className="flex flex-wrap items-end gap-3 border-b border-line/60 p-4">
          <div className="min-w-48 flex-1"><Input aria-label="Search questions" placeholder="Search question or topic…" value={search} onChange={(e) => { setSearch(e.target.value); setPage(1); }} /></div>
          <Select aria-label="Filter by category" value={category} onChange={(e) => { setCategory(e.target.value); setPage(1); }} className="h-10 w-52">
            <option value="">All categories</option>
            {(data?.categories ?? []).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </Select>
          <Button onClick={() => { setEditing(null); setCreating(true); }}><Icon name="quest" size={14} /> New question</Button>
        </div>
        {loading ? <div className="p-5"><PageSkeleton /></div> : error ? <div className="p-5 text-sm text-rose">{error}</div> : (
          <>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[760px] text-left text-xs">
                <thead className="border-b border-line/60 text-[10px] uppercase tracking-wider text-faint"><tr><th className="px-4 py-2.5 font-medium">Question</th><th className="px-3 py-2.5 font-medium">Type</th><th className="px-3 py-2.5 font-medium">Level</th><th className="px-3 py-2.5 font-medium">Access</th><th className="px-3 py-2.5 font-medium">Status</th><th className="px-4 py-2.5 text-right font-medium">Edit</th></tr></thead>
                <tbody className="divide-y divide-line/40">
                  {(data?.questions ?? []).map((q) => (
                    <tr key={q.id} className="hover:bg-white/[0.02]">
                      <td className="max-w-md px-4 py-3"><p className="line-clamp-2 text-ivory">{q.questionText}</p><p className="mt-0.5 text-[10px] text-faint">{q.categoryName} · {q.topic}</p></td>
                      <td className="px-3 py-3 text-muted">{q.questionType}</td>
                      <td className="px-3 py-3 text-muted">{q.difficulty}</td>
                      <td className="px-3 py-3">{q.isPremium ? <Badge tone="amber">Premium</Badge> : <Badge tone="neutral">Free</Badge>}</td>
                      <td className="px-3 py-3">{q.isActive ? <Badge tone="mint">Active</Badge> : <Badge tone="rose">Inactive</Badge>}</td>
                      <td className="px-4 py-3 text-right"><Button size="sm" variant="secondary" onClick={() => { setEditing(q); setCreating(false); }}>Edit</Button></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className="flex items-center justify-between px-4 py-3"><span className="text-[11px] text-faint">Page {page} · {data?.total ?? 0} questions</span><div className="flex gap-2"><Button size="sm" variant="secondary" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>Previous</Button><Button size="sm" variant="secondary" disabled={page * (data?.pageSize ?? 20) >= (data?.total ?? 0)} onClick={() => setPage((p) => p + 1)}>Next</Button></div></div>
          </>
        )}
      </Card>
      {(creating || editing) && <QuestionEditor question={editing} categories={data?.categories ?? []} onClose={() => { setEditing(null); setCreating(false); }} onSaved={() => { setEditing(null); setCreating(false); reload(); }} />}
    </div>
  );
}

function QuestionEditor({ question, categories, onClose, onSaved }: { question: AdminQuestion | null; categories: Array<{ id: string; name: string }>; onClose: () => void; onSaved: () => void }) {
  const toast = useToast();
  const [form, setForm] = useState({
    categoryId: question?.categoryId ?? categories[0]?.id ?? "",
    topic: question?.topic ?? "",
    questionText: question?.questionText ?? "",
    questionType: question?.questionType ?? "mcq",
    difficulty: question?.difficulty ?? "beginner",
    optionsText: question?.options?.map((o) => `${o.key}. ${o.text}`).join("\n") ?? "",
    correctAnswer: question?.correctAnswer ?? "",
    explanation: question?.explanation ?? "",
    sampleAnswer: question?.sampleAnswer ?? "",
    rubricText: question?.rubric?.key_points?.map((k) => `${k.point} | ${k.keywords.join(", ")}`).join("\n") ?? "",
    minWords: String(question?.rubric?.min_words ?? 40),
    starterCode: question?.starterCode ?? "",
    isPremium: question?.isPremium ?? false,
    isActive: question?.isActive ?? true,
  });
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});

  async function save() {
    setSaving(true); setError(""); setFields({});
    const options = form.optionsText.split("\n").map((line) => {
      const match = line.match(/^\s*([A-Za-z0-9]+)[.)]\s*(.+)$/);
      return match ? { key: match[1].toUpperCase(), text: match[2].trim() } : null;
    }).filter((o): o is { key: string; text: string } => Boolean(o));
    const keyPoints = form.rubricText.split("\n").map((line) => {
      const [point, keywords] = line.split("|");
      if (!point?.trim() || !keywords?.trim()) return null;
      return { point: point.trim(), keywords: keywords.split(",").map((k) => k.trim()).filter(Boolean) };
    }).filter((r): r is { point: string; keywords: string[] } => Boolean(r));
    const body = {
      categoryId: form.categoryId, topic: form.topic, questionText: form.questionText, questionType: form.questionType,
      difficulty: form.difficulty,
      options: form.questionType === "mcq" ? options : null,
      correctAnswer: form.correctAnswer || null,
      explanation: form.explanation || null,
      sampleAnswer: form.sampleAnswer || null,
      rubric: form.questionType !== "mcq" ? { key_points: keyPoints, min_words: Number(form.minWords) || 40 } : null,
      starterCode: form.starterCode || null,
      isPremium: form.isPremium, isActive: form.isActive,
    };
    try {
      if (question) await api(`/admin/questions/${question.id}`, { method: "PATCH", body });
      else await api("/admin/questions", { method: "POST", body });
      toast(question ? "Question updated." : "Question created.", "success");
      onSaved();
    } catch (err) {
      setError(errorMessage(err));
      if (err && typeof err === "object" && "fields" in err) setFields((err as { fields?: Record<string, string> }).fields ?? {});
    } finally { setSaving(false); }
  }

  return (
    <Dialog open onClose={onClose} wide title={question ? "Edit question" : "Create question"} description="Question changes take effect for new sessions immediately. Deactivate rather than delete to preserve attempt history."
      footer={<><Button variant="secondary" onClick={onClose}>Cancel</Button><Button onClick={save} loading={saving}>{question ? "Save changes" : "Create question"}</Button></>}>
      <div className="grid gap-3 sm:grid-cols-2">
        {error && <div className="sm:col-span-2"><Callout tone="rose">{error}</Callout></div>}
        <Select label="Category" value={form.categoryId} onChange={(e) => setForm({ ...form, categoryId: e.target.value })} error={fields.categoryId}>
          {categories.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </Select>
        <Input label="Topic" value={form.topic} onChange={(e) => setForm({ ...form, topic: e.target.value })} error={fields.topic} />
        <Select label="Question type" value={form.questionType} onChange={(e) => setForm({ ...form, questionType: e.target.value })}>
          <option value="mcq">Multiple choice</option><option value="short_text">Short answer</option><option value="long_text">Long answer</option>
          <option value="coding">Coding reasoning</option><option value="scenario">Scenario</option>
        </Select>
        <Select label="Difficulty" value={form.difficulty} onChange={(e) => setForm({ ...form, difficulty: e.target.value })}>
          <option value="beginner">Beginner</option><option value="intermediate">Intermediate</option><option value="advanced">Advanced</option>
        </Select>
        <div className="sm:col-span-2"><Textarea label="Question text" value={form.questionText} onChange={(e) => setForm({ ...form, questionText: e.target.value })} error={fields.questionText} rows={4} /></div>
        {form.questionType === "mcq" ? (
          <>
            <div className="sm:col-span-2"><Textarea label="Options" value={form.optionsText} onChange={(e) => setForm({ ...form, optionsText: e.target.value })} error={fields.options} rows={4} placeholder={"A. First option\nB. Second option"} hint="One option per line, starting with a key such as A. or B)." /></div>
            <Input label="Correct option key" value={form.correctAnswer} onChange={(e) => setForm({ ...form, correctAnswer: e.target.value.toUpperCase() })} error={fields.correctAnswer} placeholder="A" />
          </>
        ) : (
          <>
            <div className="sm:col-span-2"><Textarea label="Scoring rubric" value={form.rubricText} onChange={(e) => setForm({ ...form, rubricText: e.target.value })} error={fields.rubric} rows={5} placeholder={"Explains the STAR structure | situation, task, action, result\nGives a concrete example | project, team, deadline"} hint="One key point per line: expected point | comma-separated keywords." /></div>
            <Input label="Minimum words" type="number" value={form.minWords} onChange={(e) => setForm({ ...form, minWords: e.target.value })} />
            <div className="sm:col-span-2"><Textarea label="Suggested answer" value={form.sampleAnswer} onChange={(e) => setForm({ ...form, sampleAnswer: e.target.value })} rows={4} /></div>
            <div className="sm:col-span-2"><Textarea label="Feedback explanation" value={form.explanation} onChange={(e) => setForm({ ...form, explanation: e.target.value })} rows={2} /></div>
          </>
        )}
        {form.questionType === "coding" && <div className="sm:col-span-2"><Textarea label="Starter code" value={form.starterCode} onChange={(e) => setForm({ ...form, starterCode: e.target.value })} rows={4} /></div>}
        <Select label="Access" value={form.isPremium ? "premium" : "free"} onChange={(e) => setForm({ ...form, isPremium: e.target.value === "premium" })}><option value="free">Free</option><option value="premium">Premium</option></Select>
        <Select label="Status" value={form.isActive ? "active" : "inactive"} onChange={(e) => setForm({ ...form, isActive: e.target.value === "active" })}><option value="active">Active</option><option value="inactive">Inactive (hidden)</option></Select>
      </div>
    </Dialog>
  );
}

function CategoriesTab() {
  const { data, loading, reload } = useApi<{ categories: Array<Record<string, unknown>> }>("/admin/categories");
  const [name, setName] = useState(""); const [slug, setSlug] = useState(""); const [description, setDescription] = useState("");
  const toast = useToast();
  async function create() {
    try {
      await api("/admin/categories", { method: "POST", body: { name, slug, description, iconKey: "target", sortOrder: 99 } });
      toast("Category created.", "success"); setName(""); setSlug(""); setDescription(""); reload();
    } catch (err) { toast(errorMessage(err), "error"); }
  }
  async function toggle(id: string, active: boolean) {
    try { await api(`/admin/categories/${id}`, { method: "PATCH", body: { isActive: active } }); reload(); } catch (err) { toast(errorMessage(err), "error"); }
  }
  if (loading) return <PageSkeleton />;
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <Card>
        <CardHeader title="Categories" subtitle="Deactivate to hide from practice without deleting history" icon="layers" />
        <div className="divide-y divide-line/40">
          {(data?.categories ?? []).map((c) => (
            <div key={String(c.id)} className="flex items-center gap-3 px-5 py-3">
              <div className="min-w-0 flex-1"><p className="text-xs font-medium text-ivory">{String(c.name)}</p><p className="text-[10px] text-faint">{String(c.slug)} · {String(c.question_count)} questions</p></div>
              <Button size="sm" variant={c.is_active ? "secondary" : "outline"} onClick={() => toggle(String(c.id), !c.is_active)}>{c.is_active ? "Deactivate" : "Activate"}</Button>
            </div>
          ))}
        </div>
      </Card>
      <Card>
        <CardHeader title="Add category" icon="quest" />
        <div className="space-y-3 p-5">
          <Input label="Name" value={name} onChange={(e) => setName(e.target.value)} maxLength={80} />
          <Input label="Slug" value={slug} onChange={(e) => setSlug(e.target.value.toLowerCase().replace(/[^a-z0-9-]/g, "-"))} hint="Lowercase letters, numbers and hyphens." />
          <Textarea label="Description" value={description} onChange={(e) => setDescription(e.target.value)} rows={3} />
          <Button size="sm" onClick={create} disabled={!name || !slug || description.length < 5}>Create category</Button>
        </div>
      </Card>
    </div>
  );
}

function GamificationTab() {
  const quests = useApi<{ quests: Array<{ id: string; title: string; questType: string; xpReward: number; isActive: boolean }> }>("/admin/quests");
  const achievements = useApi<{ achievements: Array<{ id: string; name: string; xp_reward: number; is_active: number; description: string }> }>("/admin/achievements");
  const toast = useToast();
  async function patch(path: string, body: unknown, reload: () => void) {
    try { await api(path, { method: "PATCH", body }); toast("Saved.", "success"); reload(); } catch (err) { toast(errorMessage(err), "error"); }
  }
  return (
    <div className="grid gap-4 xl:grid-cols-2">
      <Card>
        <CardHeader title="Quest definitions" subtitle="XP values and active state" icon="quest" />
        <div className="divide-y divide-line/40">
          {(quests.data?.quests ?? []).map((q) => (
            <div key={q.id} className="flex flex-wrap items-center gap-2 px-5 py-3">
              <div className="min-w-0 flex-1"><p className="text-xs font-medium text-ivory">{q.title}</p><p className="text-[10px] text-faint">{q.questType}</p></div>
              <input type="number" defaultValue={q.xpReward} min={5} max={1000} aria-label={`XP for ${q.title}`} onBlur={(e) => { const n = Number(e.target.value); if (n !== q.xpReward) patch(`/admin/quests/${q.id}`, { xpReward: n }, quests.reload); }} className="w-20 rounded-lg border border-line bg-night px-2 py-1 text-xs text-ivory" />
              <Button size="sm" variant={q.isActive ? "secondary" : "outline"} onClick={() => patch(`/admin/quests/${q.id}`, { isActive: !q.isActive }, quests.reload)}>{q.isActive ? "Active" : "Inactive"}</Button>
            </div>
          ))}
        </div>
      </Card>
      <Card>
        <CardHeader title="Achievements" subtitle="XP rewards and availability" icon="award" />
        <div className="divide-y divide-line/40">
          {(achievements.data?.achievements ?? []).map((a) => (
            <div key={a.id} className="flex flex-wrap items-center gap-2 px-5 py-3">
              <div className="min-w-0 flex-1"><p className="text-xs font-medium text-ivory">{a.name}</p><p className="line-clamp-1 text-[10px] text-faint">{a.description}</p></div>
              <input type="number" defaultValue={a.xp_reward} min={0} max={1000} aria-label={`XP reward for ${a.name}`} onBlur={(e) => { const n = Number(e.target.value); if (n !== a.xp_reward) patch(`/admin/achievements/${a.id}`, { xpReward: n }, achievements.reload); }} className="w-20 rounded-lg border border-line bg-night px-2 py-1 text-xs text-ivory" />
              <Button size="sm" variant={a.is_active ? "secondary" : "outline"} onClick={() => patch(`/admin/achievements/${a.id}`, { isActive: !a.is_active }, achievements.reload)}>{a.is_active ? "Active" : "Inactive"}</Button>
            </div>
          ))}
        </div>
      </Card>
    </div>
  );
}

function ConfigTab() {
  const { data, loading, reload } = useApi<{ config: Array<{ key: string; value: string; description: string | null; updated_at: string }> }>("/admin/config");
  const toast = useToast();
  if (loading) return <PageSkeleton />;
  return (
    <Card>
      <CardHeader title="Server configuration" subtitle="Tunable XP and pricing values. Payment enablement requires provider configuration, not just a flag." icon="bolt" />
      <div className="divide-y divide-line/40">
        {(data?.config ?? []).map((c) => (
          <div key={c.key} className="flex flex-wrap items-center gap-3 px-5 py-3">
            <div className="min-w-0 flex-1"><p className="font-mono text-[11px] text-ivory">{c.key}</p><p className="text-[10px] text-faint">{c.description} · updated {formatDate(c.updated_at, true)}</p></div>
            {["xp.mcq_correct", "xp.session_completed", "xp.first_session_bonus", "plan.pro_price_inr"].includes(c.key) ? (
              <input type="number" defaultValue={c.value} aria-label={c.key} onBlur={async (e) => { try { await api("/admin/config", { method: "PATCH", body: { key: c.key, value: e.target.value } }); toast("Configuration saved.", "success"); reload(); } catch (err) { toast(errorMessage(err), "error"); } }} className="w-24 rounded-lg border border-line bg-night px-2 py-1 text-xs text-ivory" />
            ) : <Badge tone="amber">{c.value}</Badge>}
          </div>
        ))}
      </div>
      <div className="p-5"><Callout tone="amber" title="Payments remain disabled">Changing configuration is audited. Enabling live payments requires merchant credentials, checkout creation, webhook verification and idempotent entitlement updates, which are not configured.</Callout></div>
    </Card>
  );
}

function SupportTab() {
  const { data, loading, reload } = useApi<{ requests: Array<{ id: string; email: string; subject: string; message: string; status: string; created_at: string }> }>("/admin/support");
  const toast = useToast();
  if (loading) return <PageSkeleton />;
  return (
    <Card>
      <CardHeader title="Support requests" subtitle="Latest 50 · minimal data" icon="message" />
      {data?.requests.length ? <div className="divide-y divide-line/40">{data.requests.map((r) => (
        <div key={r.id} className="px-5 py-4">
          <div className="flex flex-wrap items-center gap-2"><p className="text-xs font-semibold text-ivory">{r.subject}</p><Badge tone={r.status === "resolved" ? "mint" : r.status === "in_review" ? "amber" : "rose"}>{r.status}</Badge><span className="ml-auto text-[10px] text-faint">{formatDate(r.created_at, true)}</span></div>
          <p className="mt-1 text-[11px] text-muted">{r.email}</p>
          <p className="mt-1 whitespace-pre-wrap text-[11px] leading-relaxed text-muted">{r.message}</p>
          <div className="mt-2"><Select aria-label="Support status" value={r.status} onChange={async (e) => { try { await api(`/admin/support/${r.id}`, { method: "PATCH", body: { status: e.target.value } }); toast("Status updated.", "success"); reload(); } catch (err) { toast(errorMessage(err), "error"); } }} className="h-8 w-40 py-1 text-[11px]"><option value="open">Open</option><option value="in_review">In review</option><option value="resolved">Resolved</option></Select></div>
        </div>
      ))}</div> : <EmptyState icon="message" title="No support requests" description="Submissions from the Help and Contact forms appear here." />}
    </Card>
  );
}

function ReportsTab() {
  const { data, loading, reload } = useApi<{ reports: Array<{ id: string; reason: string; status: string; created_at: string; question_id: string; question_text: string }> }>("/admin/reports");
  const toast = useToast();
  async function act(id: string, status: string, deactivate = false) {
    try { await api(`/admin/reports/${id}`, { method: "PATCH", body: { status, deactivateQuestion: deactivate } }); toast("Report updated.", "success"); reload(); } catch (err) { toast(errorMessage(err), "error"); }
  }
  if (loading) return <PageSkeleton />;
  return (
    <Card>
      <CardHeader title="Flagged questions" subtitle="Review content reports; deactivate rather than delete" icon="flag" />
      {data?.reports.length ? <div className="divide-y divide-line/40">{data.reports.map((r) => (
        <div key={r.id} className="px-5 py-4">
          <div className="flex flex-wrap items-center gap-2"><Badge tone={r.status === "open" ? "rose" : "neutral"}>{r.status}</Badge><span className="text-[10px] text-faint">{formatDate(r.created_at, true)}</span></div>
          <p className="mt-1 text-[11px] text-muted">Reason: {r.reason}</p>
          <p className="mt-1 line-clamp-2 text-xs text-ivory">{r.question_text}</p>
          <div className="mt-2 flex flex-wrap gap-2">
            <Button size="sm" variant="secondary" onClick={() => act(r.id, "reviewed")}>Mark reviewed</Button>
            <Button size="sm" variant="ghost" onClick={() => act(r.id, "dismissed")}>Dismiss</Button>
            <Button size="sm" variant="danger" onClick={() => act(r.id, "reviewed", true)}>Deactivate question</Button>
          </div>
        </div>
      ))}</div> : <EmptyState icon="flag" title="No flagged questions" description="User-submitted content reports will appear here." />}
    </Card>
  );
}

function PaymentsTab() {
  const { data, loading } = useApi<{ subscriptions: Array<Record<string, unknown>>; events: Array<Record<string, unknown>>; livePaymentsEnabled: boolean; note: string }>("/admin/payments");
  if (loading) return <PageSkeleton />;
  return (
    <div className="space-y-4">
      <Callout tone="amber" title={`Live payments: ${data?.livePaymentsEnabled ? "flag on, provider not configured" : "disabled"}`}>{data?.note}</Callout>
      <Card>
        <CardHeader title="Subscription records" subtitle="Plan status is server-controlled" icon="card" />
        {data?.subscriptions.length ? <div className="divide-y divide-line/40">{data.subscriptions.map((s, i) => <div key={i} className="flex flex-wrap items-center gap-2 px-5 py-3 text-[11px]"><span className="font-medium text-ivory">{String(s.display_name)}</span><Badge tone="violet">{String(s.plan_id)}</Badge><span className="text-muted">{String(s.status)}</span><span className="ml-auto text-faint">{s.current_period_end ? `Ends ${String(s.current_period_end)}` : "No period"}</span></div>)}</div> : <EmptyState icon="card" title="No paid subscriptions" description="No payment provider is configured, so no Pro subscription exists." />}
      </Card>
      <Card>
        <CardHeader title="Payment events" subtitle="Webhook reconciliation records" icon="shield" />
        {data?.events.length ? <div className="divide-y divide-line/40">{data.events.map((e, i) => <div key={i} className="px-5 py-3 text-[11px] text-muted">{String(e.provider_event_id)} · {String(e.event_type)} · {String(e.processing_status)}</div>)}</div> : <EmptyState icon="shield" title="No payment events" description="Verified provider webhooks would be recorded here with idempotency protection." />}
      </Card>
    </div>
  );
}

function AnnouncementsTab() {
  const { data, loading, reload } = useApi<{ announcements: Array<{ id: string; title: string; body: string; is_published: number; published_at: string | null; created_at: string }> }>("/admin/announcements");
  const [title, setTitle] = useState(""); const [body, setBody] = useState("");
  const toast = useToast();
  async function create(publish: boolean) {
    try { await api("/admin/announcements", { method: "POST", body: { title, body, publish } }); toast(publish ? "Announcement published." : "Draft saved.", "success"); setTitle(""); setBody(""); reload(); } catch (err) { toast(errorMessage(err), "error"); }
  }
  if (loading) return <PageSkeleton />;
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <Card>
        <CardHeader title="Published and draft announcements" icon="sparkles" />
        {data?.announcements.length ? <div className="divide-y divide-line/40">{data.announcements.map((a) => (
          <div key={a.id} className="px-5 py-3">
            <div className="flex items-center gap-2"><p className="text-xs font-semibold text-ivory">{a.title}</p><Badge tone={a.is_published ? "mint" : "neutral"}>{a.is_published ? "Published" : "Draft"}</Badge></div>
            <p className="mt-1 text-[11px] text-muted">{a.body}</p>
            <Button size="sm" variant="ghost" className="mt-1" onClick={async () => { try { await api(`/admin/announcements/${a.id}`, { method: "PATCH", body: { isPublished: !a.is_published } }); reload(); } catch (err) { toast(errorMessage(err), "error"); } }}>{a.is_published ? "Unpublish" : "Publish"}</Button>
          </div>
        ))}</div> : <EmptyState title="No announcements" description="Create one to show a notice on user dashboards." />}
      </Card>
      <Card>
        <CardHeader title="New announcement" icon="quest" />
        <div className="space-y-3 p-5">
          <Input label="Title" value={title} onChange={(e) => setTitle(e.target.value)} maxLength={120} />
          <Textarea label="Body" value={body} onChange={(e) => setBody(e.target.value)} rows={4} maxLength={2000} />
          <div className="flex gap-2"><Button size="sm" variant="secondary" onClick={() => create(false)} disabled={title.length < 3 || body.length < 5}>Save draft</Button><Button size="sm" onClick={() => create(true)} disabled={title.length < 3 || body.length < 5}>Publish</Button></div>
        </div>
      </Card>
    </div>
  );
}

function UsersTab() {
  const { data, loading } = useApi<{ users: Array<{ displayName: string; role: string; verified: boolean; suspended: boolean; onboardingCompleted: boolean; joinedAt: string; lastLoginAt: string | null; totalXp: number; sessions: number }>; note: string }>("/admin/users");
  if (loading) return <PageSkeleton />;
  return (
    <Card>
      <CardHeader title="Users" subtitle="Latest 100 · aggregate practice data only" icon="users" />
      <div className="overflow-x-auto">
        <table className="w-full min-w-[700px] text-left text-xs">
          <thead className="border-b border-line/60 text-[10px] uppercase tracking-wider text-faint"><tr><th className="px-4 py-2.5 font-medium">Display name</th><th className="px-3 py-2.5 font-medium">Role</th><th className="px-3 py-2.5 font-medium">Verified</th><th className="px-3 py-2.5 font-medium">XP</th><th className="px-3 py-2.5 font-medium">Sessions</th><th className="px-4 py-2.5 font-medium">Joined</th></tr></thead>
          <tbody className="divide-y divide-line/40">
            {(data?.users ?? []).map((u, i) => (
              <tr key={i}><td className="px-4 py-2.5 text-ivory">{u.displayName}{u.suspended && <Badge tone="rose" className="ml-2">Suspended</Badge>}</td><td className="px-3 py-2.5 text-muted">{u.role}</td><td className="px-3 py-2.5">{u.verified ? <Badge tone="mint">Yes</Badge> : <Badge tone="amber">No</Badge>}</td><td className="px-3 py-2.5 text-muted">{u.totalXp}</td><td className="px-3 py-2.5 text-muted">{u.sessions}</td><td className="px-4 py-2.5 text-faint">{formatDate(u.joinedAt)}</td></tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="p-4 text-[10px] text-faint">{data?.note}</p>
    </Card>
  );
}

function AuditTab() {
  const { data, loading } = useApi<{ logs: Array<{ action: string; entityType: string | null; entityId: string | null; metadata: unknown; createdAt: string }> }>("/admin/audit");
  if (loading) return <PageSkeleton />;
  return (
    <Card>
      <CardHeader title="Audit log" subtitle="Privileged actions and security events" icon="shield" />
      {data?.logs.length ? <div className="divide-y divide-line/40">{data.logs.map((l, i) => (
        <div key={i} className="flex flex-wrap items-center gap-2 px-5 py-2.5 text-[11px]"><span className="font-medium text-ivory">{l.action}</span>{l.entityType && <Badge tone="neutral">{l.entityType}</Badge>}<span className="ml-auto text-faint">{formatDate(l.createdAt, true)}</span></div>
      ))}</div> : <EmptyState icon="shield" title="No audit events yet" description="Signups, logins, content changes, claims and admin actions are recorded." />}
    </Card>
  );
}

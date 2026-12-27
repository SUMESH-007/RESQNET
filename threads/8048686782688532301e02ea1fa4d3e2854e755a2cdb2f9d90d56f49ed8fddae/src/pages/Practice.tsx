import { useEffect, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useApi, useSeo, formatDate, formatDuration } from "../lib/hooks";
import type { Category } from "../lib/types";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, CardHeader, EmptyState, ErrorState, PageSkeleton, Select, useToast, cn } from "../components/ui";
import { Icon } from "../components/icons";

interface SessionList {
  sessions: Array<{ id: string; sessionType: string; status: string; score: number | null; questionCount: number; startedAt: string; completedAt: string | null; durationSeconds: number; categoryName: string; difficulty: string }>;
  inProgress: Array<{ id: string; sessionType: string; questionCount: number; startedAt: string; categoryName: string }>;
  page: number; total: number; pageSize: number;
}

const typeLabel: Record<string, string> = {
  practice: "Practice", mock_interview: "Mock interview", aptitude_test: "Aptitude test", coding: "Coding", communication: "Communication",
};

export default function Practice() {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const toast = useToast();
  useSeo({ title: "Practice Arena — Interview Arena", description: "Choose a category, difficulty and session length to start practising.", noindex: true });
  const [page, setPage] = useState(1);
  const { data: catData, loading: catLoading, error: catError, reload: reloadCats } = useApi<{ categories: Category[]; pro: boolean }>("/categories");
  const { data: history, loading: historyLoading, reload: reloadHistory } = useApi<SessionList>(`/sessions?page=${page}`);
  const { data: recData } = useApi<{ recommendation: { categoryId: string; categoryName: string; reason: string; suggestedCount: number; resumeSessionId: string | null } }>("/recommendation");
  const [category, setCategory] = useState(params.get("category") ?? "");
  const [difficulty, setDifficulty] = useState("mixed");
  const [count, setCount] = useState(Number(params.get("count")) || 5);
  const [topic, setTopic] = useState("");
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState("");

  const categories = catData?.categories ?? [];
  const selected = categories.find((c) => c.id === category);
  const rec = recData?.recommendation;

  useEffect(() => {
    if (!category && rec?.categoryId && params.get("category")) setCategory(params.get("category")!);
  }, [category, rec, params]);

  useEffect(() => { setTopic(""); }, [category]);

  async function start() {
    setStarting(true); setError("");
    try {
      const result = await api<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: { sessionType: "practice", categoryId: category || null, difficulty, count, topic: topic || null },
      });
      toast("Session started. Good luck.", "success");
      navigate(`/practice/session/${result.session.id}`);
    } catch (err) { setError(errorMessage(err)); }
    finally { setStarting(false); }
  }

  if (catLoading || historyLoading) return <PageSkeleton />;
  if (catError) return <ErrorState message={catError} onRetry={reloadCats} />;

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Practice Arena" title="Choose your training ground"
        description="Filter by category, topic and difficulty. Every session is saved, scored and added to your analytics."
        actions={<Link to="/quests"><Button variant="secondary"><Icon name="quest" size={15} /> Daily quests</Button></Link>} />

      {rec && (
        <div className="flex flex-col justify-between gap-3 rounded-xl border border-violet/25 bg-violet/[0.06] p-4 sm:flex-row sm:items-center">
          <div className="flex items-start gap-3">
            <span className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-violet/15 text-violet-2"><Icon name="target" size={15} /></span>
            <div><p className="text-xs font-semibold text-ivory">Recommended: {rec.categoryName}</p><p className="mt-0.5 text-[11px] leading-relaxed text-muted">{rec.reason}</p></div>
          </div>
          <Button size="sm" variant="outline" className="shrink-0" onClick={() => { setCategory(rec.categoryId); setCount(rec.suggestedCount); setDifficulty("mixed"); }}>
            Use recommendation
          </Button>
        </div>
      )}

      <div className="grid gap-5 lg:grid-cols-[1.55fr_1fr]">
        <div>
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-sm font-semibold">Categories</h2>
            <span className="text-[11px] text-faint">{category ? "1 selected" : "All questions available"}</span>
          </div>
          <div className="grid gap-2.5 sm:grid-cols-2">
            <button onClick={() => setCategory("")} className={cn("rounded-xl border p-3.5 text-left transition-colors", !category ? "border-violet/60 bg-violet/10" : "border-line bg-panel/60 hover:border-line-bright")}>
              <span className="flex items-center gap-2 text-xs font-semibold text-ivory"><Icon name="sparkles" size={15} className="text-violet-2" /> Mixed practice</span>
              <p className="mt-1.5 text-[11px] leading-relaxed text-muted">Questions from every category available to you.</p>
            </button>
            {categories.map((cat) => (
              <button key={cat.id} onClick={() => setCategory(cat.id)} aria-pressed={category === cat.id}
                className={cn("rounded-xl border p-3.5 text-left transition-colors", category === cat.id ? "border-violet/60 bg-violet/10" : "border-line bg-panel/60 hover:border-line-bright")}>
                <div className="flex items-center gap-2">
                  <span className={cn("flex h-7 w-7 items-center justify-center rounded-lg", category === cat.id ? "bg-violet/20 text-violet-3" : "bg-white/5 text-muted")}><Icon name={cat.iconKey} size={14} /></span>
                  <span className="text-xs font-semibold text-ivory">{cat.name}</span>
                  {category === cat.id && <Icon name="check" size={13} className="ml-auto text-violet-2" />}
                </div>
                <p className="mt-1.5 line-clamp-2 text-[11px] leading-relaxed text-muted">{cat.description}</p>
                <div className="mt-2 flex items-center gap-2 text-[10px] text-faint">
                  <span>{cat.freeCount} free</span>
                  {cat.premiumLockedCount > 0 && <span className="flex items-center gap-0.5"><Icon name="lock" size={9} /> {cat.premiumLockedCount} premium</span>}
                  {cat.attempted > 0 && <span className="ml-auto text-violet-2">{cat.attempted} attempted</span>}
                </div>
              </button>
            ))}
          </div>
        </div>

        <div className="lg:sticky lg:top-20 lg:self-start">
          <Card>
            <CardHeader title="Session setup" subtitle={selected ? selected.name : "Mixed practice"} icon="swords" />
            <div className="space-y-4 p-5">
              <Select label="Difficulty" value={difficulty} onChange={(e) => setDifficulty(e.target.value)}>
                <option value="mixed">Mixed difficulty</option>
                <option value="beginner">Beginner</option>
                <option value="intermediate">Intermediate</option>
                <option value="advanced">Advanced</option>
              </Select>
              <Select label="Questions" value={count} onChange={(e) => setCount(Number(e.target.value))}>
                {[5, 8, 10, 15].map((n) => <option key={n} value={n}>{n} questions</option>)}
              </Select>
              {selected && selected.topics.length > 0 && (
                <Select label="Topic" value={topic} onChange={(e) => setTopic(e.target.value)} optional>
                  <option value="">All topics</option>
                  {selected.topics.map((t) => <option key={t.topic} value={t.topic}>{t.topic} ({t.count})</option>)}
                </Select>
              )}
              {error && <Callout tone="rose">{error}</Callout>}
              <Button className="w-full" onClick={start} loading={starting}><Icon name="play" size={15} /> Start session</Button>
              <p className="text-center text-[10px] leading-relaxed text-faint">A timer runs during the session. You can flag, skip and resume later. XP is awarded only when you complete and save the session.</p>
              {catData && !catData.pro && (
                <div className="flex items-start gap-2 rounded-lg border border-amber/20 bg-amber/[0.04] p-2.5 text-[10px] leading-relaxed text-muted">
                  <Icon name="lock" size={12} className="mt-0.5 shrink-0 text-amber" /> Premium questions are filtered out server-side. Payments are coming soon.
                </div>
              )}
            </div>
          </Card>
        </div>
      </div>

      {history?.inProgress && history.inProgress.length > 0 && (
        <Card>
          <CardHeader title="Resume an unfinished session" subtitle="Your answered questions are saved" icon="clock" />
          <div className="divide-y divide-line/50">
            {history.inProgress.map((s) => (
              <div key={s.id} className="flex flex-wrap items-center gap-3 px-5 py-3.5">
                <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-amber/10 text-amber"><Icon name="clock" size={15} /></span>
                <div className="min-w-0 flex-1"><p className="text-xs font-medium text-ivory">{s.categoryName} · {s.questionCount} questions</p><p className="text-[10px] text-faint">Started {formatDate(s.startedAt, true)}</p></div>
                <Link to={`/practice/session/${s.id}`}><Button size="sm" variant="secondary">Resume</Button></Link>
              </div>
            ))}
          </div>
        </Card>
      )}

      <Card>
        <CardHeader title="Practice history" subtitle="Completed and closed sessions" icon="clock"
          action={<span className="text-[11px] text-faint">{history?.total ?? 0} total</span>} />
        {history?.sessions.length ? (
          <>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[620px] text-left text-xs">
                <thead className="border-b border-line/60 text-[10px] uppercase tracking-wider text-faint">
                  <tr><th className="px-5 py-2.5 font-medium">Session</th><th className="px-3 py-2.5 font-medium">Type</th><th className="px-3 py-2.5 font-medium">Date</th><th className="px-3 py-2.5 font-medium">Duration</th><th className="px-3 py-2.5 font-medium">Score</th><th className="px-5 py-2.5 text-right font-medium">Review</th></tr>
                </thead>
                <tbody className="divide-y divide-line/40">
                  {history.sessions.map((s) => (
                    <tr key={s.id} className="hover:bg-white/[0.025]">
                      <td className="px-5 py-3"><p className="font-medium text-ivory">{s.categoryName}</p><p className="text-[10px] text-faint">{s.questionCount} questions · {s.difficulty}</p></td>
                      <td className="px-3 py-3"><Badge tone={s.sessionType === "mock_interview" ? "violet" : "neutral"}>{typeLabel[s.sessionType] ?? s.sessionType}</Badge></td>
                      <td className="px-3 py-3 text-muted">{formatDate(s.completedAt ?? s.startedAt)}</td>
                      <td className="px-3 py-3 text-muted">{formatDuration(s.durationSeconds)}</td>
                      <td className="px-3 py-3">{s.status === "completed" ? <span className="font-semibold text-ivory">{s.score === null ? "—" : Math.round(s.score)}</span> : <Badge tone={s.status === "abandoned" ? "rose" : "amber"}>{s.status}</Badge>}</td>
                      <td className="px-5 py-3 text-right">{s.status === "completed" ? <Link to={`/practice/review/${s.id}`} className="text-[11px] font-semibold text-violet-2 hover:text-violet-3">Review →</Link> : <span className="text-[10px] text-faint">—</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className="flex items-center justify-between border-t border-line/60 px-5 py-3">
              <span className="text-[11px] text-faint">Page {history.page}</span>
              <div className="flex gap-2">
                <Button size="sm" variant="secondary" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>Previous</Button>
                <Button size="sm" variant="secondary" disabled={page * history.pageSize >= history.total} onClick={() => setPage((p) => p + 1)}>Next</Button>
              </div>
            </div>
          </>
        ) : <EmptyState icon="swords" title="No practice history yet" description="Start a session above. Your scores, answers and feedback will be saved here." action={<Button onClick={start} loading={starting}>Start first session</Button>} />}
      </Card>

      <Callout tone="violet" title="How scoring works">
        Multiple-choice answers are scored exactly against the stored answer key and explanation. Written answers use a transparent rubric: 60% expected-point coverage, 20% depth and 20% clarity/structure. This is automated practice feedback, not a human or AI-certified evaluation.
      </Callout>

      <div className="text-center"><button onClick={() => { reloadHistory(); reloadCats(); }} className="inline-flex items-center gap-1.5 text-[11px] text-faint hover:text-muted"><Icon name="refresh" size={12} /> Refresh history</button></div>
    </div>
  );
}

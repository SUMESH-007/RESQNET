import { Link } from "react-router-dom";
import { useApi, useSeo, formatDate, formatDuration } from "../lib/hooks";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, CardHeader, EmptyState, PageSkeleton, Progress, StatCard } from "../components/ui";
import { Ring } from "../components/charts";
import { Icon } from "../components/icons";
import { CategoryBars, LineChart, StreakHeatmap } from "../components/charts";

interface Analytics {
  totals: {
    xp: number; level: { level: number; into: number; needed: number; remaining: number; percent: number };
    questionsAnswered: number; accuracy: number | null; sessionsCompleted: number; durationSeconds: number;
    avgScore: number | null; currentStreak: number; longestStreak: number; categoriesPractised: number; categoriesAvailable: number;
  };
  readiness: {
    score: number | null;
    components: { accuracy: number | null; coverage: number; consistency: number; recent: number | null };
    explanation: string; insufficient: boolean;
  };
  readinessWeights: Array<{ key: string; label: string; weight: number }>;
  categories: Array<{ id: string; slug: string; name: string; attempts: number; correct: number; avgScore: number | null; accuracy: number | null; covered: boolean }>;
  trend: Array<{ date: string; label: string; attempts: number; correct: number; accuracy: number | null; avgScore: number | null }>;
  streakHistory: Array<{ date: string; active: boolean }>;
  strongest: { name: string; avgScore: number | null; attempts: number } | null;
  weakest: { name: string; avgScore: number | null; attempts: number } | null;
  improvement: { recentAccuracy: number | null; previousAccuracy: number | null; recentAttempts: number; previousAttempts: number; delta: number | null; insufficient: boolean };
  xpHistory: Array<{ eventType: string; amount: number; createdAt: string }>;
  note: string;
}

export default function Analytics() {
  useSeo({ title: "Progress Analytics — Interview Arena", description: "Track accuracy, category performance, streaks and your preparation readiness.", noindex: true });
  const { data, loading, error, reload } = useApi<Analytics>("/analytics");

  if (loading) return <PageSkeleton />;
  if (error || !data) return <Card className="p-6 text-sm text-rose">{error ?? "Analytics could not be loaded."}</Card>;
  const t = data.totals;
  const r = data.readiness;
  const enough = !r.insufficient && r.score !== null;

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Progress Analytics" title="Your preparation, in evidence"
        description="Every chart is built from your saved attempts and sessions. Missing data is shown honestly, never filled with invented numbers."
        actions={<Link to="/practice"><Button><Icon name="swords" size={15} /> Add more data</Button></Link>} />

      <div className="grid gap-4 lg:grid-cols-[1.3fr_1fr]">
        <Card className="p-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div><h2 className="text-sm font-semibold">Readiness indicator</h2><p className="text-[11px] text-faint">Weighted preparation indicator, not a hiring prediction</p></div>
            <Badge tone={enough ? "cyan" : "amber"}>{enough ? "Based on your data" : "Not enough data yet"}</Badge>
          </div>
          <div className="mt-5 flex flex-col items-center gap-6 sm:flex-row">
            <Ring value={r.score} size={132} label="Readiness" />
            <div className="w-full flex-1 space-y-3">
              {[
                { label: "Accuracy", value: r.components.accuracy, weight: 40 },
                { label: "Category coverage", value: r.components.coverage, weight: 25 },
                { label: "Consistency", value: r.components.consistency, weight: 20 },
                { label: "Recent performance", value: r.components.recent, weight: 15 },
              ].map((item) => (
                <div key={item.label}>
                  <div className="mb-1 flex justify-between text-xs"><span className="text-muted">{item.label} <span className="text-faint">({item.weight}%)</span></span><span className="text-ivory">{item.value === null ? "No data" : `${item.value}/100`}</span></div>
                  <Progress value={item.value ?? 0} tone={item.value === null ? "violet" : item.value >= 70 ? "mint" : item.value >= 45 ? "amber" : "rose"} label={item.label} />
                </div>
              ))}
            </div>
          </div>
          <p className="mt-4 text-[11px] leading-relaxed text-muted">{r.explanation}</p>
          {!enough && <div className="mt-3"><Link to="/practice"><Button size="sm" variant="secondary">Answer a few questions</Button></Link></div>}
        </Card>

        <div className="grid grid-cols-2 gap-3">
          <StatCard icon="check" label="Questions answered" value={t.questionsAnswered} tone="mint" />
          <StatCard icon="target" label="Accuracy" value={t.accuracy === null ? "—" : `${t.accuracy}%`} tone="cyan" />
          <StatCard icon="terminal" label="Sessions" value={t.sessionsCompleted} tone="violet" />
          <StatCard icon="clock" label="Practice time" value={formatDuration(t.durationSeconds)} tone="amber" />
          <StatCard icon="flame" label="Current streak" value={`${t.currentStreak}d`} sub={`Longest ${t.longestStreak}d`} tone="amber" />
          <StatCard icon="chart" label="Coverage" value={`${t.categoriesPractised}/${t.categoriesAvailable}`} sub="categories" tone="violet" />
        </div>
      </div>

      <div className="grid gap-4 lg:grid-cols-[1.4fr_1fr]">
        <Card>
          <CardHeader title="Accuracy over time" subtitle="Last 14 days · days without practice are gaps, not zeros" icon="chart" />
          <div className="p-4">
            {data.trend.some((d) => d.attempts > 0) ? <LineChart data={data.trend.map((d) => ({ label: d.label, value: d.accuracy }))} label="Accuracy over the last fourteen days" height={200} /> : <EmptyState icon="chart" title="No accuracy data yet" description="Complete a session to generate a trend." />}
          </div>
        </Card>
        <Card>
          <CardHeader title="Category performance" subtitle="Average score per category" icon="layers" />
          <div className="p-5">
            {t.questionsAnswered ? <CategoryBars data={data.categories} /> : <EmptyState icon="layers" title="No category data yet" description="Your category scores appear after your first session." />}
          </div>
        </Card>
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader title="Streak history" subtitle="Active practice days over the last 30 days" icon="flame" />
          <div className="p-5"><StreakHeatmap days={data.streakHistory} /></div>
        </Card>
        <Card>
          <CardHeader title="Recent improvement" subtitle="Last 7 days vs the previous 7" icon="bolt" />
          <div className="space-y-4 p-5">
            {data.improvement.insufficient ? (
              <EmptyState icon="chart" title="Not enough data yet" description="Complete practice in two different weeks to compare your recent accuracy." />
            ) : (
              <>
                <div className="flex items-end gap-4">
                  <div><p className="text-3xl font-bold">{data.improvement.recentAccuracy}%</p><p className="text-[10px] uppercase tracking-wider text-faint">Recent accuracy</p></div>
                  <div className={`mb-1 text-sm font-semibold ${(data.improvement.delta ?? 0) > 0 ? "text-mint" : (data.improvement.delta ?? 0) < 0 ? "text-rose" : "text-muted"}`}>
                    {(data.improvement.delta ?? 0) > 0 ? "+" : ""}{data.improvement.delta} pts
                  </div>
                </div>
                <div className="grid grid-cols-2 gap-2 text-center">
                  <div className="rounded-lg border border-line bg-night-2/50 p-2"><p className="text-sm font-semibold">{data.improvement.recentAttempts}</p><p className="text-[9px] uppercase tracking-wider text-faint">Recent attempts</p></div>
                  <div className="rounded-lg border border-line bg-night-2/50 p-2"><p className="text-sm font-semibold">{data.improvement.previousAccuracy}%</p><p className="text-[9px] uppercase tracking-wider text-faint">Previous accuracy</p></div>
                </div>
              </>
            )}
            <div className="grid grid-cols-2 gap-2">
              <div className="rounded-lg border border-mint/20 bg-mint/[0.04] p-3"><p className="text-[9px] uppercase tracking-wider text-mint">Strongest</p><p className="mt-0.5 text-xs font-semibold text-ivory">{data.strongest?.name ?? "Not enough data"}</p>{data.strongest && <p className="text-[10px] text-faint">{data.strongest.avgScore}/100 average</p>}</div>
              <div className="rounded-lg border border-amber/20 bg-amber/[0.04] p-3"><p className="text-[9px] uppercase tracking-wider text-amber">Needs work</p><p className="mt-0.5 text-xs font-semibold text-ivory">{data.weakest?.name ?? "Not enough data"}</p>{data.weakest && <p className="text-[10px] text-faint">{data.weakest.avgScore}/100 average</p>}</div>
            </div>
          </div>
        </Card>
      </div>

      <div className="grid gap-4 lg:grid-cols-[1.1fr_1fr]">
        <Card>
          <CardHeader title="Level progress" subtitle="XP is derived only from the reward ledger" icon="bolt" />
          <div className="p-5">
            <div className="flex items-end justify-between"><div><p className="text-2xl font-bold">Level {t.level.level}</p><p className="text-xs text-muted">{t.xp.toLocaleString("en-IN")} total XP</p></div><p className="text-xs text-faint">{t.level.into}/{t.level.needed} to next</p></div>
            <Progress className="mt-3" value={t.level.into} max={t.level.needed} tone="violet" label="Level progress" />
            <p className="mt-2 text-[10px] text-faint">{t.level.remaining} XP needed for level {t.level.level + 1}. Formula: 1 + floor(total XP / 250).</p>
          </div>
        </Card>
        <Card>
          <CardHeader title="Recent XP events" subtitle="Append-only ledger" icon="sparkles" />
          {data.xpHistory.length ? (
            <div className="divide-y divide-line/40">
              {data.xpHistory.slice(0, 6).map((e, i) => (
                <div key={i} className="flex items-center justify-between gap-3 px-5 py-2.5 text-xs"><span className="capitalize text-muted">{e.eventType.replaceAll("_", " ")}</span><div className="text-right"><span className="font-semibold text-mint">+{e.amount} XP</span><p className="text-[9px] text-faint">{formatDate(e.createdAt, true)}</p></div></div>
              ))}
            </div>
          ) : <EmptyState icon="sparkles" title="No XP events yet" description="Complete a session to open your ledger." />}
        </Card>
      </div>

      <Callout tone="cyan" title="How readiness is calculated">
        {data.readinessWeights.map((w) => `${w.label} ${w.weight}%`).join(" · ")}. Each component is normalized to 0–100. Accuracy requires at least 10 attempts across 2 categories before a score is shown; otherwise you see “Not enough data yet.” This is a preparation indicator, not a prediction or guarantee of placement.
      </Callout>
      <div className="text-center"><button onClick={reload} className="inline-flex items-center gap-1.5 text-[11px] text-faint hover:text-muted"><Icon name="refresh" size={12} /> Refresh analytics</button></div>
    </div>
  );
}

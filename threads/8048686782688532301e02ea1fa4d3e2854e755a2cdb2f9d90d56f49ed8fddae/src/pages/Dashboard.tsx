import { useState } from "react";
import { Link } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useApi, useSeo, formatDate, relativeTime } from "../lib/hooks";
import type { DashboardData, QuestItem } from "../lib/types";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, CardHeader, EmptyState, ErrorState, PageSkeleton, Progress, StatCard, useToast } from "../components/ui";
import { Icon } from "../components/icons";
import { LineChart } from "../components/charts";
import { useAuth } from "../lib/auth";

function greeting(): string {
  const hour = Number(new Intl.DateTimeFormat("en-IN", { hour: "numeric", hour12: false, timeZone: "Asia/Kolkata" }).format(new Date()));
  if (hour < 12) return "Good morning";
  if (hour < 17) return "Good afternoon";
  return "Good evening";
}

export default function Dashboard() {
  const { data, loading, error, reload } = useApi<DashboardData>("/dashboard");
  useSeo({ title: "Dashboard — Interview Arena", noindex: true });
  const { user, reload: reloadAuth } = useAuth();
  const toast = useToast();
  const [claiming, setClaiming] = useState<string | null>(null);

  async function claim(quest: QuestItem) {
    setClaiming(quest.id);
    try {
      const result = await api<{ xpAwarded: number; alreadyClaimed: boolean }>(`/quests/${quest.id}/claim`, { method: "POST" });
      toast(result.alreadyClaimed ? "This reward was already claimed." : `Quest complete. +${result.xpAwarded} XP!`, result.alreadyClaimed ? "info" : "success");
      reload();
      void reloadAuth();
    } catch (err) { toast(errorMessage(err), "error"); }
    finally { setClaiming(null); }
  }

  if (loading) return <PageSkeleton />;
  if (error || !data) return <ErrorState message={error ?? "Dashboard could not be loaded."} onRetry={reload} />;
  const t = data.totals;
  const firstName = (user?.displayName ?? data.greetingName).split(" ")[0];
  const chart = data.trend.map((d) => ({ label: d.label, value: d.accuracy }));
  const startLink = data.recommendation ? `/practice?category=${data.recommendation.categoryId}&count=${data.recommendation.suggestedCount}` : "/practice";

  return (
    <div className="space-y-6">
      <PageHeader eyebrow={`${new Intl.DateTimeFormat("en-IN", { weekday: "long", day: "numeric", month: "long", timeZone: "Asia/Kolkata" }).format(new Date())} · IST`}
        title={`${greeting()}, ${firstName}`}
        description={data.isNewUser ? "Your arena is ready. One short session is all it takes to get your first XP, streak and readiness signal." : "Here is your preparation snapshot from your saved practice history."}
        actions={<>
          {data.inProgress && <Link to={`/practice/session/${data.inProgress.id}`}><Button variant="secondary"><Icon name="play" size={14} /> Resume session</Button></Link>}
          <Link to={startLink}><Button><Icon name="swords" size={15} /> Start Today&apos;s Challenge</Button></Link>
        </>} />

      {data.announcements[0] && (
        <div className="flex items-start gap-3 rounded-xl border border-cyan/20 bg-cyan/[0.05] px-4 py-3 text-xs">
          <Icon name="sparkles" size={15} className="mt-0.5 shrink-0 text-cyan" />
          <div><span className="font-semibold text-ivory">{data.announcements[0].title}.</span> <span className="text-muted">{data.announcements[0].body}</span></div>
        </div>
      )}

      {data.isNewUser && (
        <Card className="relative overflow-hidden p-6">
          <div className="absolute inset-0 grid-lines opacity-40" aria-hidden="true" />
          <div className="relative flex flex-col justify-between gap-5 sm:flex-row sm:items-center">
            <div>
              <Badge tone="violet">First practice</Badge>
              <h2 className="mt-2 text-xl font-bold">Start with a 5-question session</h2>
              <p className="mt-1 max-w-xl text-sm text-muted">{data.recommendation?.reason ?? "A short session gives you a baseline. Your XP, streak and analytics will come from real answers, not demo data."}</p>
            </div>
            <Link to={startLink} className="shrink-0"><Button><Icon name="play" size={15} /> Start now</Button></Link>
          </div>
        </Card>
      )}

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <StatCard icon="bolt" label="Current level" value={`Level ${t.level}`} sub={`${t.levelInto}/${t.levelNeeded} XP to next`} tone="violet" href="/analytics" />
        <StatCard icon="sparkles" label="Total XP" value={t.xp.toLocaleString("en-IN")} sub="Verified rewards only" tone="cyan" href="/analytics" />
        <StatCard icon="flame" label="Current streak" value={`${t.streak} day${t.streak === 1 ? "" : "s"}`} sub={t.practisedToday ? "Practised today" : "Complete a session today"} tone="amber" href="/quests" />
        <StatCard icon="chart" label="Best streak" value={`${t.bestStreak} day${t.bestStreak === 1 ? "" : "s"}`} sub="Longest run so far" tone="violet" />
        <StatCard icon="check" label="Questions answered" value={t.questionsAnswered} sub="Across all sessions" tone="mint" href="/analytics" />
        <StatCard icon="target" label="Average accuracy" value={t.accuracy === null ? "—" : `${t.accuracy}%`} sub={t.accuracy === null ? "No attempts yet" : "Auto-scored answers"} tone="cyan" href="/analytics" />
        <StatCard icon="terminal" label="Sessions completed" value={t.sessionsCompleted} sub="Practice, mocks and labs" tone="violet" href="/analytics" />
        <StatCard icon="shield" label="Readiness" value={t.readiness === null ? "—" : `${t.readiness}/100`} sub={t.readiness === null ? "Not enough data yet" : "Preparation indicator"} tone="amber" href="/analytics" />
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader title="Recommended next challenge" subtitle={data.recommendation ? "Based on your weakest category and recent activity" : "Choose any practice category to begin"}
            icon="target" action={data.recommendation && <Badge tone="violet">{data.recommendation.categoryName}</Badge>} />
          <div className="p-5">
            {data.recommendation ? (
              <>
                <p className="text-sm leading-relaxed text-muted">{data.recommendation.reason}</p>
                <div className="mt-4 flex flex-wrap items-center gap-2">
                  <Link to={startLink}><Button><Icon name="play" size={14} /> Start {data.recommendation.suggestedCount}-question session</Button></Link>
                  <Link to="/practice"><Button variant="secondary">Choose another arena</Button></Link>
                </div>
              </>
            ) : <EmptyState icon="swords" title="Pick an arena" description="No recommendation yet. Choose a category and start a short session." action={<Link to="/practice"><Button>Browse practice</Button></Link>} />}
            {data.inProgress && (
              <div className="mt-5 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber/25 bg-amber/[0.05] p-3">
                <div className="flex items-center gap-2 text-xs"><Icon name="clock" size={14} className="text-amber" /><span className="text-muted">Resume your unfinished {data.inProgress.categoryName} session ({data.inProgress.questionCount} questions, started {relativeTime(data.inProgress.startedAt)}).</span></div>
                <Link to={`/practice/session/${data.inProgress.id}`}><Button size="sm" variant="secondary">Resume</Button></Link>
              </div>
            )}
          </div>
        </Card>

        <Card>
          <CardHeader title="Weekly challenge" subtitle="One larger goal each week" icon="trophy"
            action={<Link to="/quests" className="text-[11px] font-semibold text-violet-2 hover:text-violet-3">All quests →</Link>} />
          <div className="p-5">
            {data.weeklyChallenge ? (
              <>
                <p className="text-sm font-semibold">{data.weeklyChallenge.title}</p>
                <p className="mt-1 text-xs text-muted">{data.weeklyChallenge.description ?? "Complete the weekly target to earn bonus XP."}</p>
                <div className="mt-4 flex items-baseline justify-between text-xs"><span className="text-faint">{data.weeklyChallenge.progress}/{data.weeklyChallenge.target}</span><span className="font-semibold text-amber">+{data.weeklyChallenge.xpReward} XP</span></div>
                <Progress className="mt-2" value={data.weeklyChallenge.progress} max={data.weeklyChallenge.target} tone="amber" label="Weekly challenge progress" />
                <div className="mt-4">
                  {data.weeklyChallenge.claimed ? <Badge tone="mint"><Icon name="check" size={10} /> Reward claimed</Badge>
                    : data.weeklyChallenge.completed ? <Button size="sm" onClick={() => claim(data.weeklyChallenge!)} loading={claiming === data.weeklyChallenge.id}>Claim reward</Button>
                      : <Link to="/quests"><Button size="sm" variant="secondary">View challenge</Button></Link>}
                </div>
              </>
            ) : <EmptyState title="No weekly challenge" description="Check back soon for the next challenge." />}
          </div>
        </Card>
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader title="Daily quests" subtitle="Rotate every day · rewards claimed once" icon="quest" action={<Link to="/quests" className="text-[11px] font-semibold text-violet-2 hover:text-violet-3">View all →</Link>} />
          <div className="divide-y divide-line/50">
            {data.quests.filter((q) => q.type === "daily").slice(0, 3).map((q) => (
              <div key={q.id} className="flex items-center gap-3 px-5 py-3.5">
                <span className={`flex h-8 w-8 shrink-0 items-center justify-center rounded-lg ${q.completed ? "bg-mint/10 text-mint" : "bg-white/5 text-faint"}`}><Icon name={q.completed ? "check" : "quest"} size={15} /></span>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-xs font-medium text-ivory">{q.title}</p>
                  <div className="mt-1 flex items-center gap-2"><Progress value={q.progress} max={q.target} className="h-1.5 max-w-36" label={q.title} /><span className="text-[10px] text-faint">{q.progress}/{q.target}</span></div>
                </div>
                <div className="shrink-0 text-right">
                  {q.claimed ? <Badge tone="mint">Claimed</Badge> : q.completed ? <Button size="sm" variant="secondary" onClick={() => claim(q)} loading={claiming === q.id}>+{q.xpReward} XP</Button> : <span className="text-[10px] text-faint">+{q.xpReward} XP</span>}
                </div>
              </div>
            ))}
            {!data.quests.some((q) => q.type === "daily") && <EmptyState title="Quests loading soon" description="Daily quests rotate at midnight IST." />}
          </div>
        </Card>

        <Card>
          <CardHeader title="Performance trend" subtitle="Accuracy by day · last 7 days" icon="chart" action={<Link to="/analytics" className="text-[11px] font-semibold text-violet-2 hover:text-violet-3">Analytics →</Link>} />
          <div className="p-4">
            {data.trend.some((d) => d.attempts > 0) ? <LineChart data={chart} label="Accuracy over the last seven days" /> : <EmptyState icon="chart" title="No trend yet" description="Complete a session to start your accuracy trend." action={<Link to="/practice"><Button size="sm">Start practising</Button></Link>} />}
          </div>
        </Card>
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader title="Recent activity" subtitle="Your latest completed sessions" icon="clock" />
          {data.recentSessions.length ? (
            <div className="divide-y divide-line/50">
              {data.recentSessions.map((s) => (
                <Link key={s.id} to={`/practice/review/${s.id}`} className="flex items-center gap-3 px-5 py-3 transition-colors hover:bg-white/[0.03]">
                  <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-violet/10 text-violet-2"><Icon name={s.sessionType === "mock_interview" ? "mic" : "swords"} size={15} /></span>
                  <div className="min-w-0 flex-1"><p className="truncate text-xs font-medium text-ivory">{s.categoryName} · {s.sessionType.replace("_", " ")}</p><p className="text-[10px] text-faint">{formatDate(s.completedAt, true)} · {s.questionCount} questions</p></div>
                  <div className="shrink-0 text-right"><p className="text-sm font-bold text-ivory">{s.score === null ? "—" : Math.round(s.score)}</p><p className="text-[9px] uppercase tracking-wider text-faint">score</p></div>
                </Link>
              ))}
            </div>
          ) : <EmptyState icon="swords" title="No sessions yet" description="Your completed practice sessions will appear here with scores and review links." action={<Link to="/practice"><Button size="sm">Start first session</Button></Link>} />}
        </Card>

        <Card>
          <CardHeader title="Recent achievements" subtitle={`${data.recentAchievements.length} recent`} icon="award" action={<Link to="/achievements" className="text-[11px] font-semibold text-violet-2 hover:text-violet-3">All →</Link>} />
          <div className="p-4">
            {data.recentAchievements.length ? (
              <div className="space-y-2.5">
                {data.recentAchievements.map((a) => (
                  <div key={a.slug} className="flex items-center gap-3 rounded-xl border border-amber/20 bg-amber/[0.04] p-3">
                    <span className="flex h-9 w-9 items-center justify-center rounded-lg bg-amber/10 text-amber"><Icon name={a.iconKey} size={16} /></span>
                    <div className="min-w-0"><p className="truncate text-xs font-semibold text-ivory">{a.name}</p><p className="truncate text-[10px] text-faint">{a.description}</p></div>
                  </div>
                ))}
              </div>
            ) : <EmptyState icon="award" title="No badges yet" description="Complete your first session to unlock First Victory." />}
          </div>
        </Card>
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader title="Category performance" subtitle="Average score by category" icon="layers" action={<Link to="/analytics" className="text-[11px] font-semibold text-violet-2 hover:text-violet-3">Details →</Link>} />
          <div className="p-5">
            <div className="space-y-3">
              {data.categories.slice(0, 5).map((c) => (
                <div key={c.id}>
                  <div className="mb-1 flex justify-between text-xs"><span className="text-ivory/90">{c.name}</span><span className="text-faint">{c.attempts ? `${c.avgScore ?? 0}/100` : "Not practised"}</span></div>
                  <Progress value={c.avgScore ?? 0} tone={(c.avgScore ?? 0) >= 70 ? "mint" : (c.avgScore ?? 0) >= 45 ? "violet" : "rose"} label={`${c.name} average score`} />
                </div>
              ))}
            </div>
          </div>
        </Card>

        <Card>
          <CardHeader title="Leaderboard preview" subtitle="This week · valid XP only" icon="trophy" action={<Link to="/leaderboard" className="text-[11px] font-semibold text-violet-2 hover:text-violet-3">Full board →</Link>} />
          <div className="p-4">
            {data.leaderboard.entries.length ? (
              <div className="space-y-1.5">
                {data.leaderboard.entries.slice(0, 5).map((e) => (
                  <div key={`${e.rank}-${e.displayName}`} className={`flex items-center gap-3 rounded-lg border px-3 py-2 ${e.isYou ? "border-violet/40 bg-violet/10" : "border-line/60 bg-night-2/40"}`}>
                    <span className={`w-5 text-center text-xs font-bold ${e.rank === 1 ? "text-amber" : "text-faint"}`}>{e.rank}</span>
                    <span className="flex h-7 w-7 items-center justify-center rounded-full bg-violet/20 text-[10px] font-bold text-violet-3">{e.displayName[0]}</span>
                    <div className="min-w-0 flex-1"><p className="truncate text-xs text-ivory">{e.displayName}{e.isYou ? " (you)" : ""}</p><p className="text-[9px] text-faint">Level {e.level} · {e.achievements} badges</p></div>
                    <span className="text-xs font-semibold">{e.xp.toLocaleString("en-IN")} XP</span>
                  </div>
                ))}
              </div>
            ) : <EmptyState icon="trophy" title="No ranked players yet" description="The weekly board appears when players earn eligible XP." />}
            {data.leaderboard.you && <p className="mt-3 text-center text-[11px] text-muted">Your rank this week: <span className="font-semibold text-ivory">#{data.leaderboard.you.rank}</span> · {data.leaderboard.you.xp} XP</p>}
            {data.leaderboard.visibility === "private" && <p className="mt-3 text-center text-[11px] text-faint">Your profile is private, so you are not listed. <Link to="/profile" className="text-violet-2 underline">Change visibility</Link></p>}
          </div>
        </Card>
      </div>

      {t.readiness !== null && (
        <Callout tone="cyan" title="About readiness">
          {t.readinessExplanation} It is a study indicator, not a prediction or guarantee of placement.
        </Callout>
      )}
    </div>
  );
}

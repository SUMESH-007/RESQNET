import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useApi, useSeo, formatDate, formatDuration } from "../lib/hooks";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, CardHeader, EmptyState, PageSkeleton, Progress, Select, useToast, cn } from "../components/ui";
import { Icon } from "../components/icons";

interface AptitudeData {
  topics: Array<{ topic: string; attempts: number; correct: number; accuracy: number | null; averageScore: number | null }>;
  sessions: Array<{ id: string; score: number | null; correctCount: number; questionCount: number; startedAt: string; completedAt: string | null; status: string; durationSeconds: number }>;
}

const topicIcons: Record<string, string> = {
  Ratios: "calculator", Percentages: "target", "Time and work": "clock", "Speed and distance": "bolt",
  Probability: "sparkles", "Number series": "chart", Averages: "chart", "Data interpretation": "layers", "Simple interest": "card",
};

export default function Aptitude() {
  useSeo({ title: "Aptitude Arena — Interview Arena", description: "Practise quantitative aptitude, logical reasoning and data interpretation with explanations and topic-level insights.", noindex: true });
  const { data, loading, error, reload } = useApi<AptitudeData>("/aptitude");
  const [topic, setTopic] = useState("");
  const [difficulty, setDifficulty] = useState("mixed");
  const [count, setCount] = useState(10);
  const [starting, setStarting] = useState(false);
  const [startError, setStartError] = useState("");
  const navigate = useNavigate();
  const toast = useToast();

  async function start() {
    setStarting(true); setStartError("");
    try {
      const result = await api<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: { sessionType: "aptitude_test", categoryId: "aptitude", difficulty, count, topic: topic || null },
      });
      toast("Aptitude test started. Your timer is running.", "success");
      navigate(`/aptitude/session/${result.session.id}`);
    } catch (err) { setStartError(errorMessage(err)); }
    finally { setStarting(false); }
  }

  if (loading) return <PageSkeleton />;

  const topics = data?.topics ?? [];
  const practised = topics.filter((t) => t.attempts > 0);
  const weakest = practised.slice().sort((a, b) => (a.accuracy ?? 0) - (b.accuracy ?? 0))[0];

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Aptitude Arena" title="Speed meets accuracy"
        description="Quantitative aptitude, data interpretation and reasoning with deterministic answers and full explanations."
        actions={<Button onClick={() => document.getElementById("aptitude-setup")?.scrollIntoView({ behavior: "smooth" })}><Icon name="play" size={15} /> Start a test</Button>} />

      {weakest && weakest.accuracy !== null && (
        <div className="flex flex-col justify-between gap-3 rounded-xl border border-amber/25 bg-amber/[0.05] p-4 sm:flex-row sm:items-center">
          <div className="flex items-start gap-3"><Icon name="target" size={18} className="mt-0.5 text-amber" /><div><p className="text-xs font-semibold text-ivory">Weakest aptitude topic: {weakest.topic}</p><p className="text-[11px] text-muted">{weakest.accuracy}% accuracy over {weakest.attempts} attempts. A focused set will help most.</p></div></div>
          <Button size="sm" variant="outline" className="shrink-0" onClick={() => setTopic(weakest.topic)}>Focus on this topic</Button>
        </div>
      )}

      <div className="grid gap-5 lg:grid-cols-[1.5fr_1fr]">
        <div className="space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold">Topic breakdown</h2>
            <span className="text-[11px] text-faint">{practised.length}/{topics.length} topics practised</span>
          </div>
          <div className="grid gap-2.5 sm:grid-cols-2">
            {topics.map((t) => (
              <button key={t.topic} onClick={() => setTopic(t.topic)} aria-pressed={topic === t.topic}
                className={cn("rounded-xl border p-4 text-left transition-colors", topic === t.topic ? "border-violet/60 bg-violet/10" : "border-line bg-panel/60 hover:border-line-bright")}>
                <div className="flex items-center gap-2">
                  <span className="flex h-7 w-7 items-center justify-center rounded-lg bg-white/5 text-cyan"><Icon name={topicIcons[t.topic] ?? "calculator"} size={14} /></span>
                  <span className="text-xs font-semibold text-ivory">{t.topic}</span>
                  <span className="ml-auto text-[10px] text-faint">{t.attempts} attempted</span>
                </div>
                <div className="mt-2.5">
                  <Progress value={t.accuracy ?? 0} tone={t.accuracy === null ? "violet" : t.accuracy >= 70 ? "mint" : t.accuracy >= 45 ? "amber" : "rose"} label={`${t.topic} accuracy`} />
                  <div className="mt-1 flex justify-between text-[10px] text-faint"><span>{t.accuracy === null ? "No attempts yet" : `${t.accuracy}% accuracy`}</span><span>{t.averageScore === null ? "" : `avg ${t.averageScore}/100`}</span></div>
                </div>
              </button>
            ))}
          </div>
          <Callout tone="cyan" title="Timed practice">
            The session timer runs visibly from the moment you start. This MVP does not enforce a hard cutoff; complete the session when you are ready. Answers are scored exactly, with explanations for every question.
          </Callout>
        </div>

        <div className="lg:sticky lg:top-20 lg:self-start" id="aptitude-setup">
          <Card>
            <CardHeader title="Configure a test" subtitle="Deterministic scoring · detailed explanations" icon="calculator" />
            <div className="space-y-4 p-5">
              <Select label="Topic" value={topic} onChange={(e) => setTopic(e.target.value)}>
                <option value="">All aptitude topics</option>
                {topics.map((t) => <option key={t.topic} value={t.topic}>{t.topic}</option>)}
              </Select>
              <Select label="Difficulty" value={difficulty} onChange={(e) => setDifficulty(e.target.value)}>
                <option value="mixed">Mixed difficulty</option>
                <option value="beginner">Beginner</option>
                <option value="intermediate">Intermediate</option>
                <option value="advanced">Advanced</option>
              </Select>
              <Select label="Question count" value={count} onChange={(e) => setCount(Number(e.target.value))}>
                {[5, 10, 15].map((n) => <option key={n} value={n}>{n} questions</option>)}
              </Select>
              {startError && <Callout tone="rose">{startError}</Callout>}
              <Button className="w-full" onClick={start} loading={starting}><Icon name="play" size={15} /> Start timed test</Button>
              <p className="text-center text-[10px] leading-relaxed text-faint">Every question has a deterministic answer key and explanation. Topic-level results update after completion.</p>
            </div>
          </Card>
        </div>
      </div>

      <Card>
        <CardHeader title="Aptitude practice history" subtitle="Recent timed tests" icon="clock" action={<button onClick={reload} className="text-[11px] text-faint hover:text-muted">Refresh</button>} />
        {error ? <div className="p-5 text-sm text-rose">{error}</div> : data?.sessions.length ? (
          <div className="divide-y divide-line/50">
            {data.sessions.map((s) => (
              <div key={s.id} className="flex flex-wrap items-center gap-3 px-5 py-3.5">
                <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-cyan/10 text-cyan"><Icon name="calculator" size={15} /></span>
                <div className="min-w-0 flex-1"><p className="text-xs font-medium text-ivory">{s.questionCount}-question aptitude test</p><p className="text-[10px] text-faint">{formatDate(s.completedAt ?? s.startedAt, true)} · {formatDuration(s.durationSeconds)}</p></div>
                <span className="text-sm font-bold">{s.status === "completed" ? (s.score === null ? "—" : Math.round(s.score)) : "—"}<span className="text-[9px] text-faint">/100</span></span>
                <Link to={s.status === "completed" ? `/practice/review/${s.id}` : `/aptitude/session/${s.id}`}><Button size="sm" variant="secondary">{s.status === "completed" ? "Review" : "Resume"}</Button></Link>
              </div>
            ))}
          </div>
        ) : <EmptyState icon="calculator" title="No aptitude tests yet" description="Start with all topics, or pick a specific one above. Results feed your weakest-topic detection." />}
      </Card>
    </div>
  );
}

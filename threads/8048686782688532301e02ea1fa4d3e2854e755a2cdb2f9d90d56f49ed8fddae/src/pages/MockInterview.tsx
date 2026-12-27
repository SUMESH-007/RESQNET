import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useApi, useSeo, formatDate } from "../lib/hooks";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, CardHeader, EmptyState, PageSkeleton, Select, cn, useToast } from "../components/ui";
import { Icon } from "../components/icons";

const interviewTypes = [
  { id: "hr-interview", name: "HR Interview", icon: "users", copy: "Motivation, strengths, teamwork and career goals.", tone: "violet" },
  { id: "technical-interview", name: "Technical Interview", icon: "terminal", copy: "Core CS, debugging and role fundamentals.", tone: "cyan" },
  { id: "resume-based", name: "Behavioural Interview", icon: "file", copy: "STAR stories, project ownership and academics.", tone: "amber" },
  { id: "", name: "Mixed Placement", icon: "swords", copy: "A realistic mix of HR, technical and resume questions.", tone: "mint" },
];

interface MockHistory {
  sessions: Array<{ id: string; score: number | null; status: string; questionCount: number; startedAt: string; completedAt: string | null; categoryName: string; difficulty: string }>;
  total: number;
}

export default function MockInterview() {
  useSeo({ title: "Mock Interviews — Interview Arena", description: "Practise structured HR, technical, behavioural and mixed mock interviews.", noindex: true });
  const [type, setType] = useState("hr-interview");
  const [difficulty, setDifficulty] = useState("mixed");
  const [count, setCount] = useState(5);
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState("");
  const { data: history, loading } = useApi<MockHistory>("/sessions?type=mock_interview");
  const navigate = useNavigate();
  const toast = useToast();

  async function start() {
    setStarting(true); setError("");
    try {
      const result = await api<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: { sessionType: "mock_interview", categoryId: type || null, difficulty, count },
      });
      toast("Mock interview started. Feedback unlocks at the end.", "success");
      navigate(`/mock-interview/session/${result.session.id}`);
    } catch (err) { setError(errorMessage(err)); }
    finally { setStarting(false); }
  }

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Mock Interviews" title="Rehearse the real thing"
        description="A structured, sequential interview with a final practice report. No real-time AI interviewer, no emotion or personality claims." />

      <div className="grid gap-5 lg:grid-cols-[1.4fr_1fr]">
        <div className="space-y-5">
          <Card>
            <CardHeader title="Choose the interview" subtitle="Questions are drawn from the selected category" icon="mic" />
            <div className="grid gap-2.5 p-5 sm:grid-cols-2">
              {interviewTypes.map((t) => (
                <button key={t.name} onClick={() => setType(t.id)} aria-pressed={type === t.id}
                  className={cn("rounded-xl border p-4 text-left transition-colors", type === t.id ? "border-violet/60 bg-violet/10" : "border-line bg-night-2/40 hover:border-line-bright")}>
                  <span className={cn("flex h-8 w-8 items-center justify-center rounded-lg", type === t.id ? "bg-violet/20 text-violet-3" : "bg-white/5 text-muted")}><Icon name={t.icon} size={16} /></span>
                  <p className="mt-2.5 text-sm font-semibold text-ivory">{t.name}</p>
                  <p className="mt-1 text-[11px] leading-relaxed text-muted">{t.copy}</p>
                </button>
              ))}
            </div>
          </Card>

          <Card>
            <CardHeader title="Recent mock interviews" subtitle="Completed and in-progress sessions" icon="clock" />
            {loading ? <div className="p-5"><PageSkeleton /></div> : history?.sessions.length ? (
              <div className="divide-y divide-line/50">
                {history.sessions.map((s) => (
                  <div key={s.id} className="flex flex-wrap items-center gap-3 px-5 py-3.5">
                    <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-violet/10 text-violet-2"><Icon name="mic" size={15} /></span>
                    <div className="min-w-0 flex-1"><p className="text-xs font-medium text-ivory">{s.categoryName} mock · {s.questionCount} questions</p><p className="text-[10px] text-faint">{formatDate(s.completedAt ?? s.startedAt, true)}</p></div>
                    {s.status === "completed" ? <span className="text-sm font-bold">{s.score === null ? "—" : Math.round(s.score)}<span className="text-[9px] text-faint">/100</span></span> : <Badge tone="amber">{s.status.replace("_", " ")}</Badge>}
                    <Link to={s.status === "completed" ? `/practice/review/${s.id}` : `/mock-interview/session/${s.id}`}>
                      <Button size="sm" variant="secondary">{s.status === "completed" ? "View report" : "Resume"}</Button>
                    </Link>
                  </div>
                ))}
              </div>
            ) : <EmptyState icon="mic" title="No mock interviews yet" description="Your first mock gives you a baseline report with category scores and model answers." />}
          </Card>
        </div>

        <div className="space-y-4 lg:sticky lg:top-20 lg:self-start">
          <Card>
            <CardHeader title="Interview settings" icon="target" />
            <div className="space-y-4 p-5">
              <Select label="Difficulty" value={difficulty} onChange={(e) => setDifficulty(e.target.value)}>
                <option value="mixed">Mixed difficulty</option>
                <option value="beginner">Beginner</option>
                <option value="intermediate">Intermediate</option>
                <option value="advanced">Advanced</option>
              </Select>
              <Select label="Number of questions" value={count} onChange={(e) => setCount(Number(e.target.value))}>
                {[3, 5, 8, 10].map((n) => <option key={n} value={n}>{n} questions</option>)}
              </Select>
              {error && <Callout tone="rose">{error}</Callout>}
              <Button className="w-full" onClick={start} loading={starting}><Icon name="play" size={15} /> Start mock interview</Button>
              <p className="text-center text-[10px] leading-relaxed text-faint">Answers are scored with the same deterministic rubric as practice. The report is a practice aid, not a hiring decision.</p>
            </div>
          </Card>
          <Callout tone="cyan" title="Voice practice (optional)">
            On supported browsers, you can read questions aloud and dictate answers in the interview runner. Microphone permission errors are shown clearly. Audio is handled by your browser and is not stored by Interview Arena. We do not analyse accent, confidence, personality or emotion.
          </Callout>
          <Callout tone="violet" title="What the report includes">
            Overall practice score, category scores, answer completeness, strong answers, areas to improve, suggested model answers and recommended next steps.
          </Callout>
        </div>
      </div>
    </div>
  );
}


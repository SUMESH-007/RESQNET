import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useApi, useSeo, formatDate } from "../lib/hooks";
import type { Feedback } from "../lib/types";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, CardHeader, DifficultyBadge, EmptyState, PageSkeleton, Select, cn, useToast } from "../components/ui";
import { Icon } from "../components/icons";

interface LibraryQuestion {
  id: string; categoryName: string; topic: string; questionText: string; questionType: string;
  difficulty: string; starterCode: string | null; isPremium: boolean; attempts: number; bestScore: number | null;
}
interface LibraryResponse { questions: LibraryQuestion[]; page: number; pageSize: number; total: number; pro: boolean }
interface Submission { score: number; submittedAnswer: string; feedback: Feedback | null; createdAt: string; sessionStatus: string }
interface DetailResponse { question: LibraryQuestion; submissions: Submission[] }

export default function Coding() {
  useSeo({ title: "Coding Challenges — Interview Arena", description: "Practise coding reasoning, output prediction and pseudocode exercises with rubric feedback.", noindex: true });
  const { data, loading, error, reload } = useApi<LibraryResponse>("/library/coding");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [difficulty, setDifficulty] = useState("all");
  const [starting, setStarting] = useState(false);
  const navigate = useNavigate();
  const toast = useToast();
  const { data: detail, loading: detailLoading } = useApi<DetailResponse>(selectedId ? `/library/coding/${selectedId}` : null);

  const questions = (data?.questions ?? []).filter((q) => difficulty === "all" || q.difficulty === difficulty);
  const completed = (data?.questions ?? []).filter((q) => q.bestScore !== null).length;

  async function start(topic?: string, level?: string) {
    setStarting(true);
    try {
      const result = await api<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: { sessionType: "coding", categoryId: "coding", difficulty: level && level !== "mixed" ? level : "mixed", count: 3, topic: topic || null },
      });
      toast("Coding reasoning session started.", "success");
      navigate(`/coding/session/${result.session.id}`);
    } catch (err) { toast(errorMessage(err), "error"); }
    finally { setStarting(false); }
  }

  if (loading) return <PageSkeleton />;

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Coding Challenges" title="Think in steps, explain clearly"
        description="Output prediction, complexity, algorithms, SQL and pseudocode. Exercises are reasoning-based — no code runs on the server."
        actions={<Button onClick={() => start()} loading={starting}><Icon name="play" size={15} /> Start coding session</Button>} />

      <div className="grid gap-3 sm:grid-cols-3">
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Available exercises</p><p className="mt-1 text-xl font-bold">{data?.total ?? 0}</p></div>
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Attempted</p><p className="mt-1 text-xl font-bold">{completed}</p></div>
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Evaluation</p><p className="mt-1 text-sm font-semibold text-amber">Rubric-based reasoning</p></div>
      </div>

      <div className="grid gap-5 lg:grid-cols-[1.15fr_1fr]">
        <div>
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-sm font-semibold">Challenge library</h2>
            <Select aria-label="Filter by difficulty" value={difficulty} onChange={(e) => setDifficulty(e.target.value)} className="h-8 w-40 py-1 text-xs">
              <option value="all">All difficulties</option>
              <option value="beginner">Beginner</option>
              <option value="intermediate">Intermediate</option>
              <option value="advanced">Advanced</option>
            </Select>
          </div>
          {error ? <Card className="p-5 text-sm text-rose">{error}</Card> : questions.length ? (
            <div className="space-y-2.5">
              {questions.map((q) => (
                <button key={q.id} onClick={() => setSelectedId(q.id)}
                  className={cn("w-full rounded-xl border p-4 text-left transition-colors", selectedId === q.id ? "border-violet/60 bg-violet/10" : "border-line bg-panel/60 hover:border-line-bright")}>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-[10px] font-semibold uppercase tracking-wider text-faint">{q.topic}</span>
                    <DifficultyBadge difficulty={q.difficulty} />
                    {q.bestScore !== null && <Badge tone="mint"><Icon name="check" size={10} /> {Math.round(q.bestScore)}/100</Badge>}
                    {q.isPremium && <Badge tone="amber"><Icon name="lock" size={10} /> Premium</Badge>}
                    <span className="ml-auto text-[10px] text-faint">{q.attempts} attempt{q.attempts === 1 ? "" : "s"}</span>
                  </div>
                  <p className="mt-2 line-clamp-2 text-sm leading-relaxed text-ivory">{q.questionText}</p>
                </button>
              ))}
            </div>
          ) : <EmptyState icon="terminal" title="No challenges match" description="Try a different difficulty or check back for new challenges." />}
          {data?.pro === false && <p className="mt-3 text-[10px] text-faint">Premium coding exercises are hidden on the free plan. Payments are coming soon.</p>}
        </div>

        <div className="lg:sticky lg:top-20 lg:self-start">
          {!selectedId ? (
            <Card className="p-8 text-center">
              <span className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-violet/10 text-violet-2"><Icon name="terminal" size={22} /></span>
              <h2 className="mt-3 text-base font-semibold">Select a challenge</h2>
              <p className="mt-1 text-xs leading-relaxed text-muted">Read the problem, view the starter code, then start a focused reasoning session. Submissions and feedback appear here.</p>
              <div className="mt-4"><Button size="sm" onClick={() => start()} loading={starting}>Start mixed coding session</Button></div>
            </Card>
          ) : detailLoading ? <PageSkeleton /> : detail ? (
            <Card className="overflow-hidden">
              <div className="border-b border-line/60 px-5 py-4">
                <div className="flex flex-wrap items-center gap-2"><Badge tone="cyan">{detail.question.topic}</Badge><DifficultyBadge difficulty={detail.question.difficulty} /></div>
                <h2 className="mt-2 whitespace-pre-wrap text-sm font-semibold leading-relaxed">{detail.question.questionText}</h2>
              </div>
              <div className="space-y-4 p-5">
                {detail.question.starterCode && (
                  <div><p className="mb-1.5 text-[10px] font-semibold uppercase tracking-wider text-faint">Starter code</p><pre className="overflow-x-auto rounded-lg border border-line bg-night p-3 text-[11px] leading-relaxed text-cyan">{detail.question.starterCode}</pre></div>
                )}
                <Callout tone="amber" title="Reasoning exercise">
                  No compiler, hidden tests or arbitrary code execution. Your written reasoning is scored against a keyword rubric and answer structure. A secure code runner can be integrated later.
                </Callout>
                <div className="flex flex-wrap gap-2">
                  <Button size="sm" onClick={() => start(detail.question.topic, detail.question.difficulty)} loading={starting}>Practise this topic</Button>
                  <Button size="sm" variant="secondary" onClick={() => start()} loading={starting}>Mixed session</Button>
                </div>
                <div>
                  <p className="text-[10px] font-semibold uppercase tracking-wider text-faint">Your submissions</p>
                  {detail.submissions.length ? (
                    <div className="mt-2 space-y-2">
                      {detail.submissions.map((sub, i) => (
                        <details key={i} className="rounded-lg border border-line bg-night-2/50 p-3">
                          <summary className="flex cursor-pointer list-none justify-between gap-2 text-[11px]"><span className="text-muted">{formatDate(sub.createdAt, true)}</span><span className="font-semibold text-ivory">{Math.round(sub.score)}/100</span></summary>
                          <p className="mt-2 whitespace-pre-wrap text-[11px] leading-relaxed text-muted">{sub.submittedAnswer}</p>
                          {sub.feedback?.sample_answer && <div className="mt-2 border-t border-line/60 pt-2"><p className="text-[9px] uppercase tracking-wider text-violet-2">Suggested solution</p><p className="mt-1 whitespace-pre-wrap text-[11px] leading-relaxed text-muted">{sub.feedback.sample_answer}</p></div>}
                          {sub.feedback?.disclaimer && <p className="mt-1 text-[9px] text-faint">{sub.feedback.disclaimer}</p>}
                        </details>
                      ))}
                    </div>
                  ) : <p className="mt-1 text-[11px] text-faint">No submission yet. Start the topic session to attempt this exercise.</p>}
                </div>
                <p className="text-[10px] leading-relaxed text-faint">Complete the full session to earn session XP. Correct auto-scored questions also contribute ledger XP. Abandoned work earns nothing.</p>
              </div>
            </Card>
          ) : <Card className="p-5"><EmptyState icon="terminal" title="Challenge unavailable" description="This challenge could not be loaded, or it is part of the premium library." action={<Link to="/billing"><Button size="sm" variant="secondary">View plans</Button></Link>} /></Card>}
        </div>
      </div>
    </div>
  );
}

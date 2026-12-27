import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useApi, useSeo, formatDate } from "../lib/hooks";
import type { Feedback } from "../lib/types";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, DifficultyBadge, EmptyState, PageSkeleton, cn, useToast } from "../components/ui";
import { Icon } from "../components/icons";

interface LibraryQuestion {
  id: string; categoryName: string; topic: string; questionText: string; questionType: string;
  difficulty: string; starterCode: string | null; isPremium: boolean; attempts: number; bestScore: number | null;
}
interface LibraryResponse { questions: LibraryQuestion[]; page: number; pageSize: number; total: number; pro: boolean }
interface Submission { score: number; submittedAnswer: string; feedback: Feedback | null; createdAt: string; sessionStatus: string }
interface DetailResponse { question: LibraryQuestion; submissions: Submission[] }

const checklist = [
  "I answered the actual question asked",
  "I gave a specific example or detail",
  "I used a clear structure (STAR for experience questions)",
  "I explained the result or what I learned",
  "I kept the answer honest and relevant to my experience",
];

const guidance: Record<string, string[]> = {
  "Self introduction": ["Who you are and what you study", "One relevant project or skill", "A concrete example of your work", "Why this role interests you"],
  "Project explanation": ["The problem and intended users", "Your specific contribution", "The technology and one decision", "A challenge and the outcome"],
  "Explanation": ["Start with a simple analogy", "Avoid unexplained jargon", "Say what it does before how", "Check the listener could repeat it"],
  "Professional writing": ["Clear subject line", "Brief reason and specific request", "A concrete new date", "Professional sign-off"],
  "Group discussion": ["State a position early", "Give one benefit and one risk", "Invite or acknowledge other views", "End with a safeguard or next step"],
  "Workplace scenario": ["Describe behaviour, not personality", "Explain the impact", "Ask what is blocking the person", "Agree a concrete next step"],
  "STAR framework": ["Situation: set the scene briefly", "Task: your responsibility", "Action: what you personally did", "Result: outcome and lesson"],
};

export default function Communication() {
  useSeo({ title: "Communication Lab — Interview Arena", description: "Practise self-introductions, project explanations, workplace scenarios and professional writing with structured feedback.", noindex: true });
  const { data, loading, error } = useApi<LibraryResponse>("/library/communication");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [starting, setStarting] = useState(false);
  const [checks, setChecks] = useState<number[]>([]);
  const navigate = useNavigate();
  const toast = useToast();
  const { data: detail, loading: detailLoading } = useApi<DetailResponse>(selectedId ? `/library/communication/${selectedId}` : null);

  async function start(topic?: string) {
    setStarting(true);
    try {
      const result = await api<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: { sessionType: "communication", categoryId: "communication", difficulty: "mixed", count: 3, topic: topic || null },
      });
      toast("Communication practice started.", "success");
      navigate(`/communication/session/${result.session.id}`);
    } catch (err) { toast(errorMessage(err), "error"); }
    finally { setStarting(false); }
  }

  if (loading) return <PageSkeleton />;
  const done = (data?.questions ?? []).filter((q) => q.bestScore !== null).length;

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Communication Lab" title="Say it clearly, with evidence"
        description="Structured speaking and writing practice for interviews and the workplace. Sample answers must be adapted to your real experience."
        actions={<Button onClick={() => start()} loading={starting}><Icon name="play" size={15} /> Start practice</Button>} />

      <div className="grid gap-3 sm:grid-cols-3">
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Practice prompts</p><p className="mt-1 text-xl font-bold">{data?.total ?? 0}</p></div>
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Attempted</p><p className="mt-1 text-xl font-bold">{done}</p></div>
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Feedback style</p><p className="mt-1 text-sm font-semibold text-violet-2">Rubric + checklist</p></div>
      </div>

      <div className="grid gap-5 lg:grid-cols-[1.15fr_1fr]">
        <div className="space-y-2.5">
          {error ? <Card className="p-5 text-sm text-rose">{error}</Card> : (data?.questions ?? []).map((q) => (
            <button key={q.id} onClick={() => { setSelectedId(q.id); setChecks([]); }}
              className={cn("w-full rounded-xl border p-4 text-left transition-colors", selectedId === q.id ? "border-violet/60 bg-violet/10" : "border-line bg-panel/60 hover:border-line-bright")}>
              <div className="flex flex-wrap items-center gap-2"><span className="text-[10px] font-semibold uppercase tracking-wider text-faint">{q.topic}</span><DifficultyBadge difficulty={q.difficulty} />{q.bestScore !== null && <Badge tone="mint"><Icon name="check" size={10} /> {Math.round(q.bestScore)}/100</Badge>}</div>
              <p className="mt-2 line-clamp-2 text-sm leading-relaxed text-ivory">{q.questionText}</p>
            </button>
          ))}
          {!error && !(data?.questions ?? []).length && <EmptyState icon="message" title="No communication prompts" description="Prompts will appear here when available." />}
        </div>

        <div className="lg:sticky lg:top-20 lg:self-start">
          {!selectedId ? (
            <Card className="p-8 text-center">
              <span className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-violet/10 text-violet-2"><Icon name="message" size={22} /></span>
              <h2 className="mt-3 text-base font-semibold">Choose a prompt</h2>
              <p className="mt-1 text-xs leading-relaxed text-muted">Read the prompt, plan your structure, and use the self-review checklist before submitting.</p>
              <div className="mt-4"><Button size="sm" onClick={() => start()} loading={starting}>Start mixed practice</Button></div>
            </Card>
          ) : detailLoading ? <PageSkeleton /> : detail ? (
            <Card className="overflow-hidden">
              <div className="border-b border-line/60 px-5 py-4">
                <div className="flex flex-wrap items-center gap-2"><Badge tone="cyan">{detail.question.topic}</Badge><DifficultyBadge difficulty={detail.question.difficulty} /></div>
                <h2 className="mt-2 whitespace-pre-wrap text-sm font-semibold leading-relaxed">{detail.question.questionText}</h2>
              </div>
              <div className="space-y-4 p-5">
                <div>
                  <p className="text-[10px] font-semibold uppercase tracking-wider text-violet-2">Suggested response structure</p>
                  <ul className="mt-1.5 space-y-1 text-[11px] leading-relaxed text-muted">
                    {(guidance[detail.question.topic] ?? ["Open with a direct answer", "Support it with a specific example", "Explain the result or lesson", "Close with relevance to the role"]).map((g) => <li key={g} className="flex gap-1.5"><span className="text-violet-2">•</span>{g}</li>)}
                  </ul>
                </div>
                <div className="rounded-xl border border-line bg-night-2/50 p-3">
                  <p className="text-[10px] font-semibold uppercase tracking-wider text-faint">Self-review checklist</p>
                  <div className="mt-2 space-y-1.5">
                    {checklist.map((item, i) => (
                      <label key={item} className="flex cursor-pointer items-start gap-2 text-[11px] text-muted">
                        <input type="checkbox" checked={checks.includes(i)} onChange={() => setChecks((c) => c.includes(i) ? c.filter((x) => x !== i) : [...c, i])} className="mt-0.5 h-3.5 w-3.5 accent-violet" />
                        {item}
                      </label>
                    ))}
                  </div>
                </div>
                <Callout tone="violet" title="Example answers unlock after you attempt">
                  Practise first so the model answer does not replace your own thinking. Adapt any sample to real events, numbers and decisions from your life.
                </Callout>
                <Button size="sm" className="w-full" onClick={() => start(detail.question.topic)} loading={starting}>Practise this prompt</Button>
                {detail.submissions.length > 0 && (
                  <div>
                    <p className="text-[10px] font-semibold uppercase tracking-wider text-faint">Recent submissions</p>
                    <div className="mt-2 space-y-2">
                      {detail.submissions.map((sub, i) => (
                        <details key={i} className="rounded-lg border border-line bg-night-2/50 p-3">
                          <summary className="flex cursor-pointer list-none justify-between gap-2 text-[11px]"><span className="text-muted">{formatDate(sub.createdAt, true)}</span><span className="font-semibold text-ivory">{Math.round(sub.score)}/100</span></summary>
                          <p className="mt-2 whitespace-pre-wrap text-[11px] leading-relaxed text-muted">{sub.submittedAnswer}</p>
                          {sub.feedback?.sample_answer && <div className="mt-2 border-t border-line/60 pt-2"><p className="text-[9px] uppercase tracking-wider text-violet-2">Example answer</p><p className="mt-1 whitespace-pre-wrap text-[11px] leading-relaxed text-muted">{sub.feedback.sample_answer}</p></div>}
                          {sub.feedback?.disclaimer && <p className="mt-1 text-[9px] text-faint">{sub.feedback.disclaimer}</p>}
                        </details>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            </Card>
          ) : <EmptyState icon="message" title="Prompt unavailable" description="This prompt could not be loaded." />}
        </div>
      </div>

      <Callout tone="amber" title="What this cannot judge">
        Text practice can review structure and keyword coverage. It cannot measure confidence, accent, personality or speaking quality. Voice input, when available, is handled by your browser; audio is not stored by Interview Arena.
      </Callout>
      <p className="text-center text-[10px] text-faint">Need a full mock experience? <Link to="/mock-interview" className="text-violet-2 underline">Try a mock interview</Link>.</p>
    </div>
  );
}

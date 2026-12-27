import { Link, useParams } from "react-router-dom";
import { SessionRunner } from "../components/SessionRunner";
import { useApi, useSeo, formatDate } from "../lib/hooks";
import { Badge, Button, Callout, Card, EmptyState, ErrorState, PageSkeleton, Progress } from "../components/ui";
import { Icon } from "../components/icons";
import type { Question, Feedback } from "../lib/types";

export function SessionPage() {
  const { id } = useParams();
  useSeo({ title: "Practice session — Interview Arena", noindex: true });
  if (!id) return <ErrorState message="Session not found." />;
  return <SessionRunner id={id} />;
}

export function MockSessionPage() {
  const { id } = useParams();
  useSeo({ title: "Mock interview — Interview Arena", noindex: true });
  if (!id) return <ErrorState message="Session not found." />;
  return <SessionRunner id={id} mock />;
}

interface ReviewSession {
  id: string;
  score: number | null;
  status: string;
  completedAt: string | null;
  report: { overallScore: number; categoryScores: Array<{ category: string; averageScore: number }>; strongAnswers: Array<{ topic: string }>; areasToImprove: Array<{ topic: string }>; nextSteps: string[]; disclaimer: string } | null;
  questions: Array<Question & { correctAnswer: string | null; explanation: string | null; sampleAnswer: string | null; yourAnswer: string | null; yourScore: number | null; feedback: Feedback | null }>;
}

export function ReviewPage() {
  const { id } = useParams();
  const { data, loading, error, reload } = useApi<{ session: ReviewSession }>(id ? `/sessions/${id}/review` : null);
  useSeo({ title: "Session review — Interview Arena", noindex: true });
  if (loading) return <PageSkeleton />;
  if (error) return <ErrorState message={error} onRetry={reload} />;
  if (!data) return <ErrorState message="Review not available." />;
  const s = data.session;

  return (
    <div className="mx-auto max-w-4xl space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <p className="text-[10px] font-bold uppercase tracking-[0.2em] text-violet-2">Session review</p>
          <h1 className="mt-1 text-2xl font-bold">Every answer, with context</h1>
          <p className="mt-1 text-sm text-muted">Completed {formatDate(s.completedAt, true)} · Score {s.score === null ? "—" : Math.round(s.score)}/100</p>
        </div>
        <div className="flex gap-2">
          <Link to="/practice"><Button size="sm"><Icon name="swords" size={14} /> Practise again</Button></Link>
          <Link to="/dashboard"><Button size="sm" variant="secondary">Dashboard</Button></Link>
        </div>
      </div>

      {!s.questions.length ? <EmptyState icon="file" title="No questions to review" description="This session has no stored questions." /> : s.questions.map((q, i) => (
        <Card key={q.id} className="overflow-hidden">
          <div className="flex flex-wrap items-center gap-2 border-b border-line/60 px-5 py-3">
            <span className="text-[11px] font-semibold text-faint">Q{i + 1}</span>
            <Badge tone="cyan">{q.categoryName}</Badge>
            <span className="text-[11px] text-faint">{q.topic}</span>
            <span className="ml-auto text-xs font-bold text-ivory">{q.yourScore === null ? "Not answered" : `${Math.round(q.yourScore)}/100`}</span>
          </div>
          <div className="space-y-4 p-5">
            <p className="whitespace-pre-wrap text-sm leading-relaxed text-ivory">{q.questionText}</p>
            {q.questionType === "mcq" && (
              <div className="space-y-1.5">
                {q.options.map((o) => {
                  const correct = q.correctAnswer === o.key;
                  return <div key={o.key} className={`rounded-lg border px-3 py-2 text-xs ${correct ? "border-mint/40 bg-mint/[0.06] text-mint" : "border-line text-muted"}`}>{o.key}. {o.text} {correct && "· correct"}</div>;
                })}
              </div>
            )}
            <div className="rounded-xl border border-line bg-night-2/60 p-3">
              <p className="text-[10px] font-semibold uppercase tracking-wider text-faint">Your answer</p>
              <p className="mt-1 whitespace-pre-wrap text-xs leading-relaxed text-ivory/90">{q.yourAnswer ?? "Not answered"}</p>
            </div>
            {q.explanation && <Callout tone="violet" title="Explanation">{q.explanation}</Callout>}
            {q.feedback?.covered_points && q.feedback.covered_points.length > 0 && (
              <p className="text-xs text-mint">Covered: {q.feedback.covered_points.join(" · ")}</p>
            )}
            {q.feedback?.missing_points && q.feedback.missing_points.length > 0 && (
              <p className="text-xs text-amber">Could add: {q.feedback.missing_points.join(" · ")}</p>
            )}
            {q.sampleAnswer && (
              <div className="rounded-xl border border-line bg-night p-3">
                <p className="text-[10px] font-semibold uppercase tracking-wider text-violet-2">Suggested answer</p>
                <p className="mt-1 whitespace-pre-wrap text-xs leading-relaxed text-muted">{q.sampleAnswer}</p>
              </div>
            )}
            {q.feedback?.disclaimer && <p className="text-[10px] leading-relaxed text-faint">{q.feedback.disclaimer}</p>}
          </div>
        </Card>
      ))}

      {s.report && (
        <Card className="p-5">
          <h2 className="text-sm font-semibold">Report summary</h2>
          <div className="mt-3 space-y-2">
            {s.report.categoryScores.map((c) => (
              <div key={c.category}><div className="mb-1 flex justify-between text-xs"><span className="text-muted">{c.category}</span><span className="text-ivory">{c.averageScore}/100</span></div><Progress value={c.averageScore} label={`${c.category} report score`} /></div>
            ))}
          </div>
          <ol className="mt-4 space-y-1.5 text-xs text-muted">{s.report.nextSteps.map((step, i) => <li key={i}>{i + 1}. {step}</li>)}</ol>
          <p className="mt-3 text-[10px] text-faint">{s.report.disclaimer}</p>
        </Card>
      )}
    </div>
  );
}

import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useApi } from "../lib/hooks";
import type { Attempt, Completion, Feedback, Question, Session } from "../lib/types";
import { Badge, Button, Callout, Card, Dialog, DifficultyBadge, ErrorState, PageSkeleton, Progress, Textarea, cn, useToast } from "./ui";
import { Icon } from "./icons";
import { LineChart, Ring } from "./charts";

function secondsToClock(seconds: number): string {
  const s = Math.max(0, Math.floor(seconds));
  return `${String(Math.floor(s / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;
}

function VoicePractice({ text, onTranscript }: { text: string; onTranscript: (transcript: string) => void }) {
  const toast = useToast();
  const [listening, setListening] = useState(false);
  const recognitionRef = useRef<SpeechRecognitionLike | null>(null);
  const synthSupported = typeof window !== "undefined" && "speechSynthesis" in window;
  const Recognition = typeof window !== "undefined" ? (window.SpeechRecognition ?? window.webkitSpeechRecognition) : undefined;

  useEffect(() => () => { recognitionRef.current?.abort(); window.speechSynthesis?.cancel(); }, []);

  function listen() {
    if (!synthSupported) { toast("Text-to-speech is not supported in this browser. Read the question silently instead.", "error"); return; }
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = "en-IN";
    utterance.rate = 0.95;
    window.speechSynthesis.speak(utterance);
  }

  function dictate() {
    if (!Recognition) { toast("Speech recognition is not supported in this browser. Type your answer instead.", "error"); return; }
    if (listening) { recognitionRef.current?.stop(); setListening(false); return; }
    const recognition = new Recognition();
    recognition.lang = "en-IN";
    recognition.continuous = false;
    recognition.interimResults = false;
    recognition.onresult = (event) => {
      let transcript = "";
      for (let i = event.resultIndex; i < event.results.length; i++) {
        if (event.results[i].isFinal) transcript += event.results[i][0].transcript;
      }
      if (transcript.trim()) onTranscript(transcript.trim());
    };
    recognition.onerror = (event) => {
      const messages: Record<string, string> = {
        "not-allowed": "Microphone permission was denied. Allow microphone access in your browser settings, or type your answer.",
        "service-not-allowed": "Microphone access is blocked by the browser. Type your answer instead.",
        "no-speech": "No speech was detected. Try again or type your answer.",
        network: "The browser speech service could not be reached. Type your answer instead.",
      };
      toast(messages[event.error] ?? "Speech recognition failed. Type your answer instead.", "error");
      setListening(false);
    };
    recognition.onend = () => setListening(false);
    recognitionRef.current = recognition;
    try {
      recognition.start();
      setListening(true);
    } catch {
      toast("The microphone could not be started. Check browser permissions.", "error");
      setListening(false);
    }
  }

  return (
    <div className="mb-3 flex flex-wrap items-center gap-2">
      <button type="button" onClick={listen} className="inline-flex items-center gap-1.5 rounded-lg border border-line bg-night-2/60 px-2.5 py-1.5 text-[11px] text-muted hover:border-line-bright hover:text-ivory"><Icon name="mic" size={13} /> Listen</button>
      <button type="button" onClick={dictate} aria-pressed={listening} className={cn("inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-[11px]", listening ? "border-rose/50 bg-rose/10 text-rose" : "border-line bg-night-2/60 text-muted hover:border-line-bright hover:text-ivory")}><Icon name="mic" size={13} /> {listening ? "Stop dictation" : "Dictate answer"}</button>
      <span className="text-[9px] text-faint">Browser-based voice. Audio is not stored by Interview Arena; no confidence, accent or emotion analysis.</span>
    </div>
  );
}

function FeedbackPanel({ question, feedback, score, isMock }: { question: Question; feedback: Feedback | null; score: number; isMock: boolean }) {
  if (isMock) {
    return (
      <Callout tone="violet" title="Answer recorded">
        Feedback and model answers unlock in your mock interview report when you finish all questions. This mimics a real interview.
      </Callout>
    );
  }
  return (
    <div className="space-y-3">
      <div className={cn("rounded-xl border p-4", score >= 70 ? "border-mint/30 bg-mint/[0.06]" : score >= 40 ? "border-amber/30 bg-amber/[0.06]" : "border-rose/30 bg-rose/[0.06]")}>
        <div className="flex items-center justify-between gap-3">
          <p className="text-sm font-semibold text-ivory">{question.questionType === "mcq" ? (score === 100 ? "Correct answer" : "Not quite") : "Automated practice feedback"}</p>
          <span className="text-sm font-bold text-ivory">{Math.round(score)}/100</span>
        </div>
        {question.questionType === "mcq" && feedback?.correct_option_text && (
          <p className="mt-2 text-sm text-muted">Correct option: <span className="font-semibold text-ivory">{feedback.correct_key} — {feedback.correct_option_text}</span></p>
        )}
        {feedback?.explanation && <p className="mt-2 text-xs leading-relaxed text-muted">{feedback.explanation}</p>}
        {feedback?.clarity && <p className="mt-2 text-xs leading-relaxed text-muted">{feedback.clarity}</p>}
        {feedback?.structure && <p className="mt-1 text-xs leading-relaxed text-muted">{feedback.structure}</p>}
      </div>
      {feedback?.covered_points && feedback.covered_points.length > 0 && (
        <div className="rounded-xl border border-mint/20 bg-mint/[0.04] p-3">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-mint">Points covered</p>
          <ul className="mt-1.5 space-y-1 text-xs text-muted">{feedback.covered_points.map((p) => <li key={p}>• {p}</li>)}</ul>
        </div>
      )}
      {feedback?.missing_points && feedback.missing_points.length > 0 && (
        <div className="rounded-xl border border-amber/20 bg-amber/[0.04] p-3">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-amber">Points you could add</p>
          <ul className="mt-1.5 space-y-1 text-xs text-muted">{feedback.missing_points.map((p) => <li key={p}>• {p}</li>)}</ul>
        </div>
      )}
      {feedback?.sample_answer && (
        <div className="rounded-xl border border-line bg-night-2/70 p-3">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-violet-2">Suggested answer</p>
          <p className="mt-1.5 whitespace-pre-wrap text-xs leading-relaxed text-muted">{feedback.sample_answer}</p>
          <p className="mt-2 text-[10px] italic text-faint">Adapt this to your real experience. Do not memorise it word for word.</p>
        </div>
      )}
      {feedback?.disclaimer && <p className="text-[10px] leading-relaxed text-faint">{feedback.disclaimer}</p>}
    </div>
  );
}

export function SessionRunner({ id, mock = false }: { id: string; mock?: boolean }) {
  const { data, loading, error, reload, setData } = useApi<{ session: Session }>(`/sessions/${id}`);
  const navigate = useNavigate();
  const toast = useToast();
  const [index, setIndex] = useState(0);
  const [selected, setSelected] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [finishing, setFinishing] = useState(false);
  const [exitOpen, setExitOpen] = useState(false);
  const [finishOpen, setFinishOpen] = useState(false);
  const [completion, setCompletion] = useState<Completion | null>(null);
  const [elapsed, setElapsed] = useState(0);
  const [flagged, setFlagged] = useState<string[]>([]);
  const initialized = useRef(false);

  const session = data?.session ?? null;
  const inProgress = session?.status === "in_progress";
  const attempts = session?.attempts ?? [];
  const attemptMap = useMemo(() => new Map(attempts.map((a) => [a.questionId, a])), [attempts]);
  const question = session?.questions[index] ?? null;
  const currentAttempt = question ? attemptMap.get(question.id) : undefined;
  const answeredCount = attempts.length;

  useEffect(() => {
    if (!session) return;
    setFlagged(session.flagged ?? []);
    if (!initialized.current) {
      initialized.current = true;
      const firstUnanswered = session.questions.findIndex((q) => !session.attempts.some((a) => a.questionId === q.id));
      setIndex(firstUnanswered >= 0 ? firstUnanswered : 0);
    }
  }, [session]);

  useEffect(() => {
    if (!session) return;
    const update = () => setElapsed(Math.floor((Date.now() - new Date(session.startedAt).getTime()) / 1000));
    update();
    if (session.status !== "in_progress") return;
    const timer = window.setInterval(update, 1000);
    return () => window.clearInterval(timer);
  }, [session]);

  useEffect(() => {
    if (!inProgress) return;
    const handler = (e: BeforeUnloadEvent) => { e.preventDefault(); e.returnValue = ""; };
    window.addEventListener("beforeunload", handler);
    return () => window.removeEventListener("beforeunload", handler);
  }, [inProgress]);

  useEffect(() => {
    if (!session || session.status !== "in_progress") return;
    setSelected("");
  }, [index, session?.id, session?.status]);

  if (loading) return <PageSkeleton />;
  if (error) return <ErrorState message={error} onRetry={reload} />;
  if (!session) return <ErrorState message="Session not found." />;

  if (session.status === "completed") {
    return <SummaryView session={session} completion={completion} mock={mock || session.sessionType === "mock_interview"} />;
  }
  if (session.status === "abandoned") {
    return (
      <Card className="p-8 text-center">
        <Icon name="flag" size={26} className="mx-auto text-amber" />
        <h1 className="mt-3 text-xl font-bold">This session was closed</h1>
        <p className="mt-2 text-sm text-muted">No XP was awarded for unanswered work. You can start a fresh session whenever you are ready.</p>
        <div className="mt-5 flex justify-center gap-2">
          <Link to="/practice"><Button>Back to Practice Arena</Button></Link>
          <Link to="/dashboard"><Button variant="secondary">Dashboard</Button></Link>
        </div>
      </Card>
    );
  }
  if (!question) return <ErrorState message="This session has no questions." />;

  const progress = (answeredCount / session.questionCount) * 100;
  const isLast = index === session.questions.length - 1;

  async function submitAnswer() {
    if (!question) return;
    if (!selected.trim()) { toast("Choose or write an answer first.", "error"); return; }
    setSubmitting(true);
    const started = Date.now();
    try {
      const result = await api<{ attempt: Attempt; alreadySubmitted: boolean }>(`/sessions/${session!.id}/answer`, {
        method: "POST",
        body: { questionId: question.id, answer: selected, timeSpentSeconds: Math.floor((Date.now() - new Date(session!.startedAt).getTime()) / 1000) },
      });
      setData({
        session: {
          ...session!,
          attempts: [...session!.attempts.filter((a) => a.questionId !== question.id), result.attempt],
        },
      });
      if (result.alreadySubmitted) toast("This answer was already submitted.", "info");
    } catch (err) {
      toast(errorMessage(err), "error");
    } finally {
      setSubmitting(false);
      void started;
    }
  }

  async function toggleFlag() {
    try {
      const result = await api<{ flagged: string[] }>(`/sessions/${session!.id}/flag`, { method: "POST", body: { questionId: question!.id } });
      setFlagged(result.flagged);
      toast(result.flagged.includes(question!.id) ? "Question flagged for review." : "Flag removed.", "info");
    } catch (err) { toast(errorMessage(err), "error"); }
  }

  async function finish() {
    setFinishing(true);
    try {
      const result = await api<{ alreadyCompleted: boolean; summary: Completion; message?: string }>(`/sessions/${session!.id}/complete`, { method: "POST" });
      setCompletion(result.summary);
      setFinishOpen(false);
      await reload();
      if (result.summary.levelUp) toast(`Level up! You reached level ${result.summary.level}.`, "success");
      else toast(`Session saved. ${result.summary.xpAwarded} XP earned.`, "success");
    } catch (err) {
      toast(errorMessage(err), "error");
    } finally {
      setFinishing(false);
    }
  }

  async function abandon() {
    try {
      await api(`/sessions/${session!.id}/abandon`, { method: "POST" });
      toast("Session closed without XP.", "info");
      navigate(mock ? "/mock-interview" : "/practice");
    } catch (err) { toast(errorMessage(err), "error"); }
  }

  return (
    <div className="mx-auto max-w-4xl">
      <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <Badge tone="violet">{mock ? "Mock interview" : "Practice session"}</Badge>
          <Badge tone="neutral"><Icon name="clock" size={10} /> {secondsToClock(elapsed)}</Badge>
          {session.questionCount > 1 && <span className="text-xs text-faint">Question {index + 1} of {session.questions.length}</span>}
        </div>
        <Button variant="ghost" size="sm" onClick={() => setExitOpen(true)}><Icon name="close" size={14} /> Exit</Button>
      </div>

      <div className="mb-4">
        <div className="mb-1.5 flex justify-between text-[11px] text-faint"><span>{answeredCount} answered</span><span>{session.questions.length - answeredCount} remaining</span></div>
        <Progress value={progress} label="Session progress" />
      </div>

      <Card className="overflow-hidden">
        <div className="border-b border-line/70 px-5 py-4">
          <div className="flex flex-wrap items-center gap-2">
            <Badge tone="cyan">{question.categoryName}</Badge>
            <span className="text-xs text-faint">{question.topic}</span>
            <DifficultyBadge difficulty={question.difficulty} />
            {question.isPremium && <Badge tone="amber"><Icon name="lock" size={10} /> Premium</Badge>}
            {mock && <Badge tone="violet">Feedback at the end</Badge>}
          </div>
          <h1 className="mt-3 whitespace-pre-wrap text-lg font-semibold leading-relaxed text-ivory sm:text-xl">{question.questionText}</h1>
          {question.questionType === "coding" && <p className="mt-2 text-xs text-amber">Reasoning exercise: code is not executed or judged by a compiler in this MVP.</p>}
        </div>
        <div className="p-5">
          {question.starterCode && (
            <pre className="mb-4 overflow-x-auto rounded-xl border border-line bg-night p-4 text-xs leading-relaxed text-cyan">{question.starterCode}</pre>
          )}
          {question.questionType === "mcq" ? (
            <fieldset disabled={Boolean(currentAttempt) || submitting} className="space-y-2">
              <legend className="sr-only">Answer options</legend>
              {question.options.map((option) => {
                const isSelected = currentAttempt ? currentAttempt.submittedAnswer === option.key || currentAttempt.submittedAnswer === option.text : selected === option.key;
                const isCorrect = currentAttempt?.feedback?.correct_key === option.key;
                return (
                  <label key={option.key}
                    className={cn("flex cursor-pointer items-start gap-3 rounded-xl border p-3.5 text-sm transition-colors",
                      currentAttempt
                        ? isCorrect ? "border-mint/50 bg-mint/[0.07]" : isSelected ? "border-rose/40 bg-rose/[0.05]" : "border-line bg-night-2/50"
                        : isSelected ? "border-violet bg-violet/10" : "border-line bg-night-2/50 hover:border-line-bright hover:bg-panel-2/50")}>
                    <input type="radio" name={`q-${question.id}`} value={option.key} checked={isSelected} onChange={() => setSelected(option.key)} className="sr-only" />
                    <span className={cn("flex h-6 w-6 shrink-0 items-center justify-center rounded-full border text-[11px] font-bold", isSelected ? "border-violet bg-violet text-white" : "border-line-bright text-muted")}>{option.key}</span>
                    <span className="pt-0.5 text-ivory/90">{option.text}</span>
                  </label>
                );
              })}
            </fieldset>
          ) : (
            <>
              {currentAttempt ? (
                <div className="rounded-xl border border-line bg-night-2/60 p-4">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-faint">Your answer</p>
                  <p className="mt-2 whitespace-pre-wrap text-sm leading-relaxed text-ivory/90">{currentAttempt.submittedAnswer}</p>
                </div>
              ) : (
                <>
                  <VoicePractice text={question.questionText} onTranscript={(transcript) => setSelected((prev) => (prev ? `${prev} ${transcript}` : transcript))} />
                  <Textarea aria-label="Your answer" value={selected} onChange={(e) => setSelected(e.target.value)}
                    placeholder={question.questionType === "short_text" ? "Write a concise answer with specific detail…" : "Structure your answer. Use Situation, Task, Action, Result where relevant…"}
                    rows={8} maxLength={6000} hint={`${selected.length}/6000 characters`} />
                </>
              )}
              {!currentAttempt && <p className="mt-2 text-[10px] text-faint">Feedback is automated and based on the question rubric and keywords. It is not a professional or AI-certified evaluation.</p>}
            </>
          )}

          {!currentAttempt && (
            <div className="mt-4 flex flex-wrap items-center gap-2">
              <Button onClick={submitAnswer} loading={submitting}><Icon name="check" size={15} /> Submit answer</Button>
              <Button variant="ghost" size="sm" onClick={() => { setIndex(isLast ? index : index + 1); }}>
                Skip for now <Icon name="arrow" size={13} />
              </Button>
            </div>
          )}

          {currentAttempt && (
            <div className="mt-4">
              <FeedbackPanel question={question} feedback={currentAttempt.feedback} score={currentAttempt.score} isMock={mock} />
            </div>
          )}
        </div>
        <div className="flex flex-wrap items-center justify-between gap-3 border-t border-line/70 px-5 py-3.5">
          <div className="flex items-center gap-2">
            <Button variant="secondary" size="sm" disabled={index === 0} onClick={() => setIndex(index - 1)}><Icon name="arrowLeft" size={14} /> Previous</Button>
            <Button variant="ghost" size="sm" onClick={toggleFlag} aria-pressed={flagged.includes(question.id)}>
              <Icon name="flag" size={14} className={flagged.includes(question.id) ? "text-amber" : ""} />
              {flagged.includes(question.id) ? "Flagged" : "Flag"}
            </Button>
          </div>
          <div className="flex items-center gap-2">
            {!isLast && <Button variant="secondary" size="sm" onClick={() => setIndex(index + 1)}>Next <Icon name="arrow" size={14} /></Button>}
            <Button size="sm" onClick={() => setFinishOpen(true)} disabled={answeredCount === 0}>
              <Icon name="flag" size={14} /> Finish session
            </Button>
          </div>
        </div>
      </Card>

      <div className="mt-4 flex flex-wrap gap-1.5" aria-label="Question navigator">
        {session.questions.map((q, i) => (
          <button key={q.id} onClick={() => setIndex(i)} aria-label={`Question ${i + 1}${attemptMap.has(q.id) ? ", answered" : ""}`} aria-current={i === index}
            className={cn("h-7 w-7 rounded-lg border text-[11px] font-semibold transition-colors",
              i === index ? "border-violet bg-violet/20 text-violet-3" : attemptMap.has(q.id) ? "border-mint/30 bg-mint/10 text-mint" : "border-line bg-panel text-faint hover:border-line-bright",
              flagged.includes(q.id) && "ring-1 ring-amber/60")}>
            {i + 1}
          </button>
        ))}
      </div>

      <p className="mt-4 text-center text-[11px] text-faint">Your answers are saved after each submission. Leaving the page does not award XP — only completing the session does.</p>

      <Dialog open={exitOpen} onClose={() => setExitOpen(false)} title="Leave this session?"
        description="Your submitted answers are saved, but no XP or completion credit is granted until you finish. This session stays in progress so you can resume it."
        footer={<>
          <Button variant="secondary" onClick={() => setExitOpen(false)}>Keep practising</Button>
          <Button variant="danger" size="sm" onClick={abandon}>Abandon session</Button>
          <Button variant="ghost" onClick={() => navigate(mock ? "/mock-interview" : "/practice")}>Leave and resume later</Button>
        </>}>
        <Callout tone="amber" title="No XP for unfinished work">XP is awarded only when a session is completed and saved on the server. Abandoned sessions cannot be completed later.</Callout>
      </Dialog>

      <Dialog open={finishOpen} onClose={() => setFinishOpen(false)} title="Finish and score this session?"
        description={answeredCount < session.questionCount ? `You have answered ${answeredCount} of ${session.questionCount} questions. Unanswered questions do not earn credit.` : "All questions have been answered. Submit the session for scoring."}
        footer={<>
          <Button variant="secondary" onClick={() => setFinishOpen(false)}>Keep going</Button>
          <Button onClick={finish} loading={finishing}>Complete session</Button>
        </>}>
        <div className="grid grid-cols-3 gap-2 text-center">
          <div className="rounded-xl border border-line bg-night-2/60 p-3"><p className="text-lg font-bold">{answeredCount}</p><p className="text-[10px] uppercase tracking-wider text-faint">Answered</p></div>
          <div className="rounded-xl border border-line bg-night-2/60 p-3"><p className="text-lg font-bold">{session.questions.length - answeredCount}</p><p className="text-[10px] uppercase tracking-wider text-faint">Skipped</p></div>
          <div className="rounded-xl border border-line bg-night-2/60 p-3"><p className="text-lg font-bold">{secondsToClock(elapsed)}</p><p className="text-[10px] uppercase tracking-wider text-faint">Duration</p></div>
        </div>
      </Dialog>
    </div>
  );
}

export function SummaryView({ session, completion, mock }: { session: Session; completion: Completion | null; mock: boolean }) {
  const report = completion?.report ?? session.report;
  const xp = completion?.xpAwarded ?? 0;
  const score = completion?.score ?? session.score ?? 0;
  return (
    <div className="mx-auto max-w-4xl space-y-5">
      {completion?.levelUp && (
        <div className="animate-rise rounded-2xl border border-violet/50 bg-gradient-to-r from-violet/25 via-violet/10 to-transparent p-5">
          <p className="flex items-center gap-2 text-sm font-bold text-violet-3"><Icon name="sparkles" size={18} /> Level up! You are now level {completion.level}.</p>
        </div>
      )}
      <Card className="overflow-hidden">
        <div className="relative border-b border-line/70 px-6 py-7">
          <div className="absolute inset-0 grid-lines opacity-50" aria-hidden="true" />
          <div className="relative flex flex-col items-center gap-5 sm:flex-row sm:items-center">
            <Ring value={Math.round(score)} size={118} label={mock ? "Mock score" : "Session score"} />
            <div className="text-center sm:text-left">
              <p className="text-[10px] font-bold uppercase tracking-[0.2em] text-violet-2">{mock ? "Mock interview report" : "Session complete"}</p>
              <h1 className="mt-1 text-2xl font-bold text-ivory">{score >= 70 ? "Strong work." : score >= 45 ? "Good progress." : "A useful baseline."}</h1>
              <p className="mt-1 text-sm text-muted">{completion?.alreadyCompleted ? "This session was already scored." : "Your results are saved to your account."} {xp > 0 ? `+${xp} XP earned.` : ""}</p>
              <div className="mt-3 flex flex-wrap justify-center gap-2 sm:justify-start">
                <Badge tone="violet"><Icon name="bolt" size={10} /> {xp} XP</Badge>
                <Badge tone="cyan"><Icon name="check" size={10} /> {completion?.answeredCount ?? session.attempts.length}/{session.questionCount} answered</Badge>
                {completion?.streak && <Badge tone="amber"><Icon name="flame" size={10} /> {completion.streak.current}-day streak</Badge>}
              </div>
            </div>
          </div>
        </div>
        <div className="grid gap-4 p-5 sm:grid-cols-3">
          <div className="rounded-xl border border-line bg-night-2/60 p-3 text-center"><p className="text-xl font-bold">{session.correctCount}</p><p className="text-[10px] uppercase tracking-wider text-faint">Auto-scored correct</p></div>
          <div className="rounded-xl border border-line bg-night-2/60 p-3 text-center"><p className="text-xl font-bold">{Math.round((completion?.durationSeconds ?? session.durationSeconds) / 60)}m</p><p className="text-[10px] uppercase tracking-wider text-faint">Time on session</p></div>
          <div className="rounded-xl border border-line bg-night-2/60 p-3 text-center"><p className="text-xl font-bold">{completion?.totalXp ?? "—"}</p><p className="text-[10px] uppercase tracking-wider text-faint">Total XP</p></div>
        </div>
      </Card>

      {(completion?.rewards?.length ?? 0) > 0 && (
        <Card className="p-5">
          <h2 className="text-sm font-semibold">XP breakdown</h2>
          <ul className="mt-3 space-y-2 text-sm">
            {completion!.rewards!.map((r, i) => <li key={i} className="flex justify-between gap-4 border-b border-line/40 pb-2 text-muted"><span>{r.type}</span><span className="font-semibold text-mint">+{r.amount} XP</span></li>)}
          </ul>
        </Card>
      )}

      {(completion?.newAchievements?.length ?? 0) > 0 && (
        <Card className="p-5">
          <h2 className="flex items-center gap-2 text-sm font-semibold"><Icon name="award" size={16} className="text-amber" /> Achievements unlocked</h2>
          <div className="mt-3 grid gap-2 sm:grid-cols-2">
            {completion!.newAchievements!.map((a) => (
              <div key={a.slug} className="flex items-center gap-3 rounded-xl border border-amber/25 bg-amber/[0.05] p-3">
                <span className="flex h-9 w-9 items-center justify-center rounded-lg bg-amber/10 text-amber"><Icon name={a.iconKey} size={17} /></span>
                <div><p className="text-xs font-semibold text-ivory">{a.name}</p><p className="text-[11px] text-faint">+{a.xpReward} XP</p></div>
              </div>
            ))}
          </div>
        </Card>
      )}

      {report ? (
        <div className="space-y-5">
          <Card className="p-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-sm font-semibold">{mock ? "Interview report" : "Performance report"}</h2>
              <Badge tone="neutral">Automated practice feedback</Badge>
            </div>
            <p className="mt-1 text-xs text-muted">Practice indicator only. It is not a professional assessment or a guarantee of interview performance.</p>
            {report.categoryScores.length > 0 && (
              <div className="mt-4 grid gap-2 sm:grid-cols-2">
                {report.categoryScores.map((c) => (
                  <div key={c.category} className="rounded-xl border border-line bg-night-2/50 p-3">
                    <div className="flex justify-between text-xs"><span className="font-medium text-ivory">{c.category}</span><span className="text-muted">{c.averageScore}/100</span></div>
                    <Progress className="mt-2" value={c.averageScore} tone={c.averageScore >= 70 ? "mint" : c.averageScore >= 45 ? "violet" : "amber"} label={`${c.category} score`} />
                  </div>
                ))}
              </div>
            )}
            <div className="mt-5 grid gap-4 sm:grid-cols-2">
              <div>
                <p className="text-[11px] font-semibold uppercase tracking-wider text-mint">Strong answers</p>
                {report.strongAnswers.length ? <ul className="mt-2 space-y-1.5 text-xs text-muted">{report.strongAnswers.map((s, i) => <li key={i}>• {s.topic} ({s.score}/100)</li>)}</ul> : <p className="mt-2 text-xs text-faint">No answers reached 70 yet. Review the feedback and try again.</p>}
              </div>
              <div>
                <p className="text-[11px] font-semibold uppercase tracking-wider text-amber">Areas to improve</p>
                {report.areasToImprove.length ? <ul className="mt-2 space-y-1.5 text-xs text-muted">{report.areasToImprove.map((s, i) => <li key={i}>• {s.topic} ({s.score}/100)</li>)}</ul> : <p className="mt-2 text-xs text-faint">No weak answers in this session.</p>}
              </div>
            </div>
          </Card>

          {report.modelAnswers.length > 0 && (
            <Card className="p-5">
              <h2 className="text-sm font-semibold">Suggested model answers</h2>
              <p className="mt-1 text-xs text-faint">Adapt these to your real experience. Do not memorise them word for word.</p>
              <div className="mt-4 space-y-4">
                {report.modelAnswers.map((m, i) => (
                  <details key={i} className="group rounded-xl border border-line bg-night-2/50 p-3">
                    <summary className="cursor-pointer list-none text-xs font-medium text-ivory">{m.topic} · {m.question}</summary>
                    <p className="mt-2 whitespace-pre-wrap text-xs leading-relaxed text-muted">{m.modelAnswer}</p>
                  </details>
                ))}
              </div>
            </Card>
          )}

          <Card className="p-5">
            <h2 className="text-sm font-semibold">Recommended next steps</h2>
            <ol className="mt-3 space-y-2 text-sm text-muted">{report.nextSteps.map((s, i) => <li key={i} className="flex gap-2"><span className="text-violet-2">{i + 1}.</span>{s}</li>)}</ol>
          </Card>
        </div>
      ) : (
        <Card className="p-5 text-sm text-muted">No report was generated for this session.</Card>
      )}

      <div className="flex flex-wrap justify-center gap-2 pb-6">
        <Link to="/practice"><Button><Icon name="swords" size={15} /> Practise again</Button></Link>
        <Link to={`/practice/review/${session.id}`}><Button variant="secondary">Review all answers</Button></Link>
        <Link to="/dashboard"><Button variant="ghost">Back to dashboard</Button></Link>
      </div>
    </div>
  );
}

export function TrendPreview({ data }: { data: Array<{ label: string; value: number | null }> }) {
  return <LineChart data={data} label="Accuracy trend" />;
}

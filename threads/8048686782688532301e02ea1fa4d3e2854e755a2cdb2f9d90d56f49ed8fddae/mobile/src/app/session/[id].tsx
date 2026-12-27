import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Alert, KeyboardAvoidingView, Platform, Pressable, ScrollView, StyleSheet, Text, View } from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";
import { useLocalSearchParams, useRouter } from "expo-router";
import {
  Badge, Body, Button, Callout, Caption, Card, Divider, ErrorState, Heading, Input, Loading,
  ProgressBar, Screen,
} from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { rememberCompletion } from "@/lib/session-cache";
import { formatClock } from "@/lib/format";
import { colors, difficultyTones, font, radius, spacing, sessionTypeLabels } from "@/lib/theme";
import type { Attempt, CompleteResponse, Feedback, Question, Session } from "@/lib/types";

/**
 * The session runner.
 *
 * Server-authoritative rules that the UI must respect:
 *  - questions arrive without answers, explanations or rubrics
 *  - each answer is scored and stored immediately (so a killed app keeps progress)
 *  - a session cannot be completed with zero answers
 *  - no ad ever appears on this screen
 */
export default function SessionScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const [session, setSession] = useState<Session | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [index, setIndex] = useState(0);
  const [answers, setAnswers] = useState<Record<string, Attempt>>({});
  const [draft, setDraft] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [feedback, setFeedback] = useState<Feedback | null>(null);
  const [completing, setCompleting] = useState(false);
  const [elapsed, setElapsed] = useState(0);
  const [focus, setFocus] = useState(false);
  const startedAt = useRef(Date.now());
  // Per-question stopwatch for timeSpentSeconds. The visible clock above the
  // question is the session's elapsed time and must keep counting; it used to be
  // reset after every submit, so it read "0:08" on a session that had been open
  // for two minutes and looked broken.
  const questionStartedAt = useRef(Date.now());

  const load = useCallback(async () => {
    if (!id) return;
    setLoading(true);
    try {
      const result = await api.request<{ session: Session }>(`/sessions/${id}`);
      setSession(result.session);
      const existing: Record<string, Attempt> = {};
      for (const attempt of result.session.attempts) existing[attempt.questionId] = attempt;
      setAnswers(existing);
      const firstUnanswered = result.session.questions.findIndex((question) => !existing[question.id]);
      setIndex(firstUnanswered === -1 ? 0 : firstUnanswered);
      setError("");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => { void load(); }, [load]);

  // A visible timer, and an honest record of time spent regardless of the clock.
  useEffect(() => {
    const timer = setInterval(() => setElapsed(Math.floor((Date.now() - startedAt.current) / 1000)), 1000);
    return () => clearInterval(timer);
  }, []);

  const question: Question | undefined = session?.questions[index];
  const answeredCount = useMemo(() => Object.keys(answers).length, [answers]);

  useEffect(() => {
    if (!question) return;
    const attempt = answers[question.id];
    setDraft(attempt?.submittedAnswer ?? "");
    setFeedback(attempt?.feedback ?? null);
    questionStartedAt.current = Date.now();
  }, [index, question, answers]);

  async function submit() {
    if (!session || !question || !draft.trim()) return;
    setSubmitting(true);
    setError("");
    try {
      const result = await api.request<{ attempt: Attempt; alreadySubmitted: boolean }>(
        `/sessions/${session.id}/answer`,
        {
          method: "POST",
          body: {
            questionId: question.id,
            answer: draft.trim(),
            timeSpentSeconds: Math.max(1, Math.round((Date.now() - questionStartedAt.current) / 1000)),
          },
        },
      );
      setAnswers((current) => ({ ...current, [question.id]: result.attempt }));
      setFeedback(result.attempt.feedback);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setSubmitting(false);
    }
  }

  async function toggleFlag() {
    if (!session || !question) return;
    try {
      const result = await api.request<{ flagged: string[] }>(`/sessions/${session.id}/flag`, {
        method: "POST",
        body: { questionId: question.id },
      });
      setSession({ ...session, flagged: result.flagged });
    } catch (err) {
      setError(errorMessage(err));
    }
  }

  async function complete() {
    if (!session) return;
    setCompleting(true);
    setError("");
    try {
      const result = await api.request<CompleteResponse>(`/sessions/${session.id}/complete`, { method: "POST" });
      rememberCompletion(session.id, result.summary);
      router.replace(`/results/${session.id}`);
    } catch (err) {
      setError(errorMessage(err));
      setCompleting(false);
    }
  }

  function confirmExit() {
    Alert.alert(
      "Leave this session?",
      "Your answered questions are already saved. You can resume from the Practice tab later.",
      [
        { text: "Keep going", style: "cancel" },
        { text: "Leave", style: "destructive", onPress: () => router.back() },
      ],
    );
  }

  function confirmComplete() {
    Alert.alert(
      "Finish and submit?",
      "Your answers are scored now and XP is awarded once. Unanswered questions score zero.",
      [
        { text: "Not yet", style: "cancel" },
        { text: "Submit", onPress: () => void complete() },
      ],
    );
  }

  if (loading && !session) return <Screen><Loading label="Preparing your questions…" /></Screen>;
  if (error && !session) return <Screen><ErrorState message={error} onRetry={load} /></Screen>;
  if (!session) return <Screen><ErrorState message="This session could not be loaded." onRetry={load} /></Screen>;

  if (session.status === "completed") {
    return (
      <Screen>
        <Card tone="mint" style={{ gap: spacing.md }}>
          <Badge tone="mint">Already completed</Badge>
          <Heading>This session is closed</Heading>
          <Body muted>Its score, XP and report are final and cannot be resubmitted.</Body>
          <Button label="Open the results" onPress={() => router.replace(`/results/${session.id}`)} fullWidth />
        </Card>
      </Screen>
    );
  }

  if (!question) {
    return (
      <Screen>
        <Card style={{ gap: spacing.md }}>
          <Heading>No questions in this session</Heading>
          <Body muted>Start a new session from the Practice tab.</Body>
          <Button label="Back to practice" onPress={() => router.replace("/(tabs)/practice")} fullWidth />
        </Card>
      </Screen>
    );
  }

  const attempt = answers[question.id];
  const answered = Boolean(attempt);
  const isMcq = question.questionType === "mcq" && question.options.length > 0;

  return (
    <SafeAreaView style={styles.screen} edges={["left", "right"]}>
      <KeyboardAvoidingView behavior={Platform.OS === "ios" ? "padding" : undefined} style={{ flex: 1 }}>
        <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
          <View style={{ gap: spacing.sm }}>
            <View style={styles.rowBetween}>
              <Caption>
                {sessionTypeLabels[session.sessionType] ?? session.sessionType} · Question {index + 1} of {session.questions.length}
              </Caption>
              <Caption>{formatClock(elapsed)} · {answeredCount} answered</Caption>
            </View>
            <ProgressBar percent={((index + 1) / session.questions.length) * 100} />
            <View style={{ flexDirection: "row", gap: spacing.sm, flexWrap: "wrap", alignItems: "center" }}>
              <Badge tone="muted">{question.categoryName}</Badge>
              <Badge tone={difficultyTones[question.difficulty] ?? "muted"}>{question.difficulty}</Badge>
              {question.isPremium ? <Badge tone="amber">Pro</Badge> : null}
              {session.flagged.includes(question.id) ? <Badge tone="rose">Flagged</Badge> : null}
              <View style={{ flex: 1 }} />
              <Pressable
                accessibilityRole="switch"
                accessibilityState={{ checked: focus }}
                onPress={() => setFocus((value) => !value)}
                style={[styles.focusToggle, focus && { borderColor: colors.violet, backgroundColor: "rgba(139,92,246,0.18)" }]}
              >
                <Text style={[styles.focusToggleText, focus && { color: colors.violet3 }]}>Focus mode</Text>
              </Pressable>
            </View>
          </View>

          <Card style={{ gap: spacing.md }}>
            {focus ? (
              <Text style={styles.focusQuestion}>{question.questionText}</Text>
            ) : (
              <Body>{question.questionText}</Body>
            )}
            {question.starterCode ? (
              <View style={styles.codeBlock}>
                <Text style={styles.code}>{question.starterCode}</Text>
              </View>
            ) : null}
            <Caption>{question.topic}</Caption>
          </Card>

          {error ? <Callout tone="rose">{error}</Callout> : null}

          {isMcq ? (
            <View style={{ gap: spacing.sm }}>
              {question.options.map((option) => {
                // Highlight the current pick before submission too, otherwise a tap on an
                // option produces no visible change and the runner looks frozen.
                const chosen = draft === option.key || attempt?.submittedAnswer === option.key;
                const correctKey = feedback?.correct_key;
                const isCorrectOption = answered && correctKey === option.key;
                const isWrongChoice = answered && chosen && correctKey !== option.key;
                return (
                  <Pressable
                    key={option.key}
                    accessibilityRole="radio"
                    accessibilityState={{ selected: chosen }}
                    disabled={answered || submitting}
                    onPress={() => setDraft(option.key)}
                    style={[
                      styles.option,
                      chosen && { borderColor: colors.violet, backgroundColor: "rgba(139,92,246,0.14)" },
                      isCorrectOption && { borderColor: colors.mint, backgroundColor: "rgba(52,211,153,0.14)" },
                      isWrongChoice && { borderColor: colors.rose, backgroundColor: "rgba(251,113,133,0.12)" },
                      answered && !chosen && !isCorrectOption && { opacity: 0.7 },
                    ]}
                  >
                    <Text style={styles.optionKey}>{option.key}</Text>
                    <Text style={styles.optionText}>{option.text}</Text>
                  </Pressable>
                );
              })}
            </View>
          ) : (
            <Input
              label={
                question.questionType === "coding"
                  ? "Your explanation (code is not executed)"
                  : question.questionType === "long_text"
                    ? "Your answer"
                    : "Your answer"
              }
              value={draft}
              onChangeText={setDraft}
              multiline
              editable={!answered}
              placeholder="Write your answer in your own words. Aim for a clear structure and a concrete example."
              hint="Structured, specific answers score higher on the rubric."
            />
          )}

          {answered ? (
            <Card tone="violet" style={{ gap: spacing.sm }}>
              <View style={styles.rowBetween}>
                <Badge tone={attempt!.score >= 70 ? "mint" : attempt!.score >= 40 ? "amber" : "rose"}>
                  Score {Math.round(attempt!.score)}
                </Badge>
                {attempt!.isCorrect !== null ? (
                  <Badge tone={attempt!.isCorrect ? "mint" : "muted"}>{attempt!.isCorrect ? "Correct" : "Incorrect"}</Badge>
                ) : null}
              </View>

              {feedback?.correct_option_text && !attempt?.isCorrect ? (
                <Body muted>Correct answer: {feedback.correct_key} — {feedback.correct_option_text}</Body>
              ) : null}
              {feedback?.explanation ? <Body muted>{feedback.explanation}</Body> : null}

              {feedback?.covered_points?.length ? (
                <View style={{ gap: 2 }}>
                  <Text style={styles.feedbackLabel}>Covered</Text>
                  {feedback.covered_points.map((point) => <Caption key={point}>• {point}</Caption>)}
                </View>
              ) : null}
              {feedback?.missing_points?.length ? (
                <View style={{ gap: 2 }}>
                  <Text style={styles.feedbackLabel}>Could add</Text>
                  {feedback.missing_points.map((point) => <Caption key={point}>• {point}</Caption>)}
                </View>
              ) : null}
              {feedback?.sample_answer ? (
                <View style={{ gap: 2 }}>
                  <Text style={styles.feedbackLabel}>Model answer</Text>
                  <Body muted>{feedback.sample_answer}</Body>
                </View>
              ) : null}
              {feedback?.disclaimer ? <Caption>{feedback.disclaimer}</Caption> : null}
              <Divider />
              <Caption>Submitted answers cannot be changed. Move on when you are ready.</Caption>
            </Card>
          ) : null}

          {!answered ? (
            <Button
              label={isMcq ? "Submit answer" : "Submit written answer"}
              onPress={submit}
              loading={submitting}
              disabled={!draft.trim()}
              fullWidth
            />
          ) : null}

          <View style={styles.navRow}>
            <Button label="Previous" variant="ghost" disabled={index === 0} onPress={() => setIndex((value) => value - 1)} />
            {focus ? null : (
              <Button label={session.flagged.includes(question.id) ? "Unflag" : "Flag"} variant="ghost" onPress={toggleFlag} />
            )}
            <Button
              label="Next"
              variant="ghost"
              disabled={index >= session.questions.length - 1}
              onPress={() => setIndex((value) => value + 1)}
            />
          </View>

          {focus ? (
            <Card style={{ gap: spacing.md }}>
              <View style={styles.rowBetween}>
                <Heading>Focus session</Heading>
                <Badge tone={answeredCount === session.questions.length ? "mint" : "muted"}>
                  {answeredCount}/{session.questions.length}
                </Badge>
              </View>
              <Body muted>Every submitted answer is saved on the server, so leaving this screen never loses work.</Body>
              <ProgressBar percent={(answeredCount / session.questions.length) * 100} tone="mint" />
              <Button
                label={completing ? "Scoring…" : "Finish and submit session"}
                onPress={confirmComplete}
                loading={completing}
                disabled={answeredCount === 0}
                fullWidth
              />
              {answeredCount === 0 ? <Caption>Answer at least one question before submitting — an empty session earns nothing.</Caption> : null}
            </Card>
          ) : (
            <Card style={{ gap: spacing.md }}>
            <Heading>Question navigator</Heading>
            <View style={styles.navGrid}>
              {session.questions.map((item, position) => {
                const done = Boolean(answers[item.id]);
                const flagged = session.flagged.includes(item.id);
                return (
                  <Pressable
                    key={item.id}
                    accessibilityRole="button"
                    accessibilityLabel={`Question ${position + 1}${done ? ", answered" : ", unanswered"}${flagged ? ", flagged" : ""}`}
                    onPress={() => setIndex(position)}
                    style={[
                      styles.navCell,
                      position === index && { borderColor: colors.violet2, borderWidth: 2 },
                      done && { backgroundColor: "rgba(52,211,153,0.18)" },
                      flagged && { borderColor: colors.rose },
                    ]}
                  >
                    <Text style={styles.navCellText}>{position + 1}</Text>
                  </Pressable>
                );
              })}
            </View>
            <Caption>{answeredCount} of {session.questions.length} answered. Unanswered questions score zero on submit.</Caption>
            <Button
              label={completing ? "Scoring…" : "Finish and submit session"}
              onPress={confirmComplete}
              loading={completing}
              disabled={answeredCount === 0}
              fullWidth
            />
            {answeredCount === 0 ? <Caption>Answer at least one question before submitting — an empty session earns nothing.</Caption> : null}
            </Card>
          )}

          {focus ? (
            <Button label="Exit focus mode" variant="secondary" onPress={() => setFocus(false)} fullWidth />
          ) : null}
          <Button label="Leave session" variant="ghost" onPress={confirmExit} fullWidth />
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.night },
  content: { padding: spacing.lg, gap: spacing.lg, paddingBottom: spacing.xxl },
  rowBetween: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
  codeBlock: {
    backgroundColor: colors.night2, borderWidth: 1, borderColor: colors.line, borderRadius: radius.md,
    padding: spacing.md,
  },
  code: { color: colors.violet3, fontFamily: Platform.OS === "ios" ? "Menlo" : "monospace", fontSize: font.small, lineHeight: 20 },
  option: {
    flexDirection: "row", gap: spacing.md, alignItems: "flex-start", borderWidth: 1, borderColor: colors.line,
    backgroundColor: colors.panel, borderRadius: radius.md, padding: spacing.md, minHeight: 56,
  },
  optionKey: { color: colors.violet3, fontWeight: "800", fontSize: font.body, width: 22 },
  optionText: { color: colors.ivory, fontSize: font.body, flex: 1, lineHeight: 21 },
  feedbackLabel: { color: colors.violet2, fontSize: font.small, fontWeight: "700", textTransform: "uppercase", letterSpacing: 0.6 },
  navRow: { flexDirection: "row", justifyContent: "space-between", gap: spacing.sm },
  navGrid: { flexDirection: "row", flexWrap: "wrap", gap: spacing.sm },
  navCell: {
    width: 44, height: 44, borderRadius: radius.sm, borderWidth: 1, borderColor: colors.line,
    alignItems: "center", justifyContent: "center", backgroundColor: colors.panel2,
  },
  navCellText: { color: colors.ivory, fontWeight: "700" },
  focusToggle: {
    minHeight: 36,
    justifyContent: "center",
    paddingHorizontal: spacing.md,
    borderRadius: radius.pill,
    borderWidth: 1,
    borderColor: colors.line,
    backgroundColor: colors.panel2,
  },
  focusToggleText: { color: colors.muted, fontSize: font.small, fontWeight: "700" },
  focusQuestion: {
    color: colors.ivory,
    fontSize: font.title,
    lineHeight: 34,
    fontWeight: "600",
  },
});

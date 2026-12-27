import { useCallback, useEffect, useState } from "react";
import { ScrollView, StyleSheet, Text, View } from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";
import { useLocalSearchParams, useRouter } from "expo-router";
import { Ionicons } from "@expo/vector-icons";
import {
  Badge, Body, Button, Callout, Caption, Card, Divider, ErrorState, Heading, KeyValue,
  Loading, ProgressBar, StatGrid, StatTile,
} from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { formatDuration } from "@/lib/format";
import { actionPlan } from "@/lib/insights";
import { rememberCompletion, takeCompletion } from "@/lib/session-cache";
import { colors, font, spacing, sessionTypeLabels } from "@/lib/theme";
import type { CompleteResponse, Completion, SessionReport } from "@/lib/types";

interface ReviewQuestion {
  id: string;
  topic: string;
  questionText: string;
  questionType: string;
  correctAnswer: string | null;
  explanation: string | null;
  sampleAnswer: string | null;
  yourAnswer: string | null;
  yourScore: number | null;
}

interface ReviewResponse {
  session: {
    id: string;
    score: number | null;
    status: string;
    completedAt: string | null;
    report: SessionReport | null;
    questions: ReviewQuestion[];
  };
}

/**
 * Results screen. Shows the server's score, XP breakdown and report, then the
 * per-question review. There is no advertising anywhere in the app, so nothing
 * competes with the score the user just earned.
 */
export default function ResultsScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const [completion, setCompletion] = useState<Completion | null>(id ? takeCompletion(id) : null);
  const [review, setReview] = useState<ReviewResponse["session"] | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [showReview, setShowReview] = useState(false);

  const load = useCallback(async () => {
    if (!id) return;
    setLoading(true);
    setError("");
    try {
      const reviewData = await api.request<ReviewResponse>(`/sessions/${id}/review`);
      setReview(reviewData.session);
      if (!completion) {
        // Idempotent: a repeat awards nothing, so re-entering history is safe.
        const result = await api.request<CompleteResponse>(`/sessions/${id}/complete`, { method: "POST" });
        rememberCompletion(id, result.summary);
        setCompletion(result.summary);
      }
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [id, completion]);

  useEffect(() => { void load(); }, [load]);

  if (loading && !review) {
    return (
      <SafeAreaView style={styles.screen}><Loading label="Loading your results…" /></SafeAreaView>
    );
  }
  if (error && !review) {
    return (
      <SafeAreaView style={styles.screen}>
        <View style={{ padding: spacing.lg }}>
          <ErrorState message={error} onRetry={load} />
          <Button label="Back home" variant="ghost" onPress={() => router.replace("/(tabs)")} />
        </View>
      </SafeAreaView>
    );
  }

  const report = completion?.report ?? review?.report ?? null;
  const score = completion?.score ?? review?.score ?? 0;
  const questions = review?.questions ?? [];
  const plan = actionPlan(score, report);

  return (
    <SafeAreaView style={styles.screen} edges={["left", "right"]}>
      <ScrollView contentContainerStyle={styles.content}>
        <Card tone={score >= 75 ? "mint" : score >= 45 ? "violet" : "rose"} style={{ gap: spacing.md }}>
          <View style={{ gap: 2 }}>
            <Caption>{sessionTypeLabels[completion?.sessionType ?? ""] ?? "Session"} result</Caption>
            <Text style={styles.bigScore}>{Math.round(score)}%</Text>
            <Body muted>
              {completion
                ? `${completion.correctCount} of ${completion.questionCount} correct · ${formatDuration(completion.durationSeconds)}`
                : `${questions.length} questions reviewed`}
            </Body>
          </View>
          {completion ? (
            <StatGrid>
              <StatTile label="XP earned" value={`+${completion.xpAwarded}`} tone="violet" />
              <StatTile label="Level" value={String(completion.level)} hint={completion.levelUp ? "Level up!" : undefined} tone="amber" />
              <StatTile label="Streak" value={`${completion.streak?.current ?? 0}d`} tone="mint" />
              <StatTile label="Total XP" value={String(completion.totalXp)} tone="cyan" />
            </StatGrid>
          ) : null}
          {completion?.levelUp ? <Callout tone="mint">You levelled up. Progress carries across every session.</Callout> : null}
          {completion?.alreadyCompleted ? (
            <Caption>This session was already scored, so no additional XP was awarded.</Caption>
          ) : null}
        </Card>

        {/*
          Post-session action plan: the same deterministic report data, read as a
          verdict — what held up, what to fix, and the next thing to open. It is
          only shown when a score actually exists, so an empty review can never
          render a fabricated "strong session" headline.
        */}
        {completion || review?.report ? (
          <Card tone={score >= 75 ? "mint" : score >= 45 ? "violet" : "rose"} style={{ gap: spacing.md }}>
            <Badge tone={score >= 75 ? "mint" : score >= 45 ? "violet" : "rose"}>Action plan</Badge>
            <Text style={styles.rowTitle}>{plan.headline}</Text>

            {plan.strengths.length ? (
              <View style={{ gap: 4 }}>
                <Caption>WHAT HELD UP</Caption>
                {plan.strengths.map((item) => (
                  <View key={item} style={styles.planLine}>
                    <Ionicons name="checkmark-circle" size={15} color={colors.mint} />
                    <Body muted style={{ flex: 1 }}>{item}</Body>
                  </View>
                ))}
              </View>
            ) : null}

            <View style={{ gap: 4 }}>
              <Caption>FIX THESE FIRST</Caption>
              {plan.focus.length ? plan.focus.map((item) => (
                <View key={item} style={styles.planLine}>
                  <Ionicons name="alert-circle" size={15} color={colors.coral} />
                  <Body muted style={{ flex: 1 }}>{item}</Body>
                </View>
              )) : <Body muted>Nothing scored below 50% this round — raise the difficulty next time.</Body>}
            </View>

            {plan.nextStep ? (
              <View style={{ gap: 2 }}>
                <Caption>NEXT UP</Caption>
                <Body muted>{plan.nextStep}</Body>
              </View>
            ) : null}
            <Button label="Practise now" variant="secondary" onPress={() => router.push("/(tabs)/practice")} fullWidth />
          </Card>
        ) : null}

        {completion?.rewards?.length ? (
          <Card style={{ gap: spacing.sm }}>
            <Heading>XP breakdown</Heading>
            {completion.rewards.map((reward) => (
              <KeyValue key={reward.type} label={reward.type.replace(/_/g, " ")} value={`+${reward.amount} XP`} />
            ))}
          </Card>
        ) : null}

        {completion?.newAchievements?.length ? (
          <Card tone="amber" style={{ gap: spacing.sm }}>
            <Heading>New achievements</Heading>
            {(completion.newAchievements ?? []).map((achievement) => (
              <View key={achievement.slug} style={{ gap: 2 }}>
                <Text style={styles.rowTitle}>{achievement.name} · +{achievement.xpReward} XP</Text>
                <Caption>{achievement.description}</Caption>
              </View>
            ))}
          </Card>
        ) : null}

        {report ? (
          <>
            <Card style={{ gap: spacing.md }}>
              <Heading>Practice report</Heading>
              <Caption>Generated {report.generatedAt ? new Date(report.generatedAt).toLocaleString("en-IN", { timeZone: "Asia/Kolkata" }) : "—"}</Caption>
              <View style={{ gap: spacing.sm }}>
                <Caption>Answer completeness</Caption>
                <ProgressBar percent={(report.completeness.answered / Math.max(1, report.completeness.total)) * 100} tone="mint" />
                <Caption>{report.completeness.answered} of {report.completeness.total} answered</Caption>
              </View>
              {report.categoryScores.map((entry) => (
                <KeyValue key={entry.category} label={entry.category} value={`${Math.round(entry.averageScore)}% over ${entry.answered}`} />
              ))}
            </Card>

            {report.strongAnswers.length ? (
              <Card style={{ gap: spacing.sm }}>
                <Heading>Strong answers</Heading>
                {report.strongAnswers.map((item) => (
                  <View key={item.question} style={{ gap: 2 }}>
                    <Text style={styles.rowTitle}>{item.topic} · {Math.round(item.score)}%</Text>
                    <Caption numberOfLines={3}>{item.question}</Caption>
                  </View>
                ))}
              </Card>
            ) : null}

            {report.areasToImprove.length ? (
              <Card style={{ gap: spacing.sm }}>
                <Heading>Areas to improve</Heading>
                {report.areasToImprove.map((item) => (
                  <View key={item.question} style={{ gap: 2 }}>
                    <Text style={styles.rowTitle}>{item.topic} · {Math.round(item.score)}%</Text>
                    <Caption numberOfLines={3}>{item.question}</Caption>
                  </View>
                ))}
              </Card>
            ) : null}

            {report.modelAnswers.length ? (
              <Card style={{ gap: spacing.sm }}>
                <Heading>Model answers</Heading>
                {report.modelAnswers.map((item) => (
                  <View key={item.question} style={{ gap: spacing.xs }}>
                    <Badge tone="violet">{item.topic}</Badge>
                    <Caption>{item.question}</Caption>
                    <Text style={styles.modelAnswer}>{item.modelAnswer}</Text>
                    <Caption>Your score: {Math.round(item.yourScore)}%</Caption>
                    <Divider />
                  </View>
                ))}
              </Card>
            ) : null}

            {report.nextSteps.length ? (
              <Card style={{ gap: spacing.sm }}>
                <Heading>Next steps</Heading>
                {report.nextSteps.map((step) => <Body muted key={step}>• {step}</Body>)}
              </Card>
            ) : null}

            <Caption>{report.disclaimer}</Caption>
          </>
        ) : null}

        <Card style={{ gap: spacing.md }}>
          <Heading>Question review</Heading>
          <Caption>Your answer, the score and the reference answer for every question in this session.</Caption>
          <Button
            label={showReview ? "Hide answers" : "Show answers and explanations"}
            variant="secondary"
            onPress={() => setShowReview((value) => !value)}
            fullWidth
          />
          {showReview ? questions.map((question, position) => (
            <View key={question.id} style={{ gap: spacing.xs }}>
              <Text style={styles.rowTitle}>{position + 1}. {question.topic}</Text>
              <Body muted>{question.questionText}</Body>
              <KeyValue label="Your answer" value={question.yourAnswer ?? "Not answered"} />
              <KeyValue label="Score" value={question.yourScore === null ? "0" : String(Math.round(question.yourScore))} />
              {question.correctAnswer ? <KeyValue label="Correct" value={question.correctAnswer} /> : null}
              {question.explanation ? <Caption>{question.explanation}</Caption> : null}
              {question.sampleAnswer ? (
                <View style={{ gap: 2 }}>
                  <Text style={styles.feedbackLabel}>Model answer</Text>
                  <Body muted>{question.sampleAnswer}</Body>
                </View>
              ) : null}
              <Divider />
            </View>
          )) : null}
        </Card>

        <View style={{ gap: spacing.md }}>
          <Button label="Practise again" onPress={() => router.replace("/(tabs)/practice")} fullWidth />
          <Button label="Back to home" variant="secondary" onPress={() => router.replace("/(tabs)")} fullWidth />
          <Button label="View leaderboard" variant="ghost" onPress={() => router.replace("/(tabs)/leaderboard")} fullWidth />
        </View>

        <Caption>Automated feedback is a study aid, not a professional or AI-certified evaluation.</Caption>
      </ScrollView>

    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.night },
  content: { padding: spacing.lg, gap: spacing.lg, paddingBottom: spacing.xxl },
  bigScore: { color: colors.ivory, fontSize: 44, fontWeight: "800" },
  rowTitle: { color: colors.ivory, fontSize: font.body, fontWeight: "700" },
  modelAnswer: { color: colors.violet3, fontSize: font.small, lineHeight: 20 },
  feedbackLabel: { color: colors.violet2, fontSize: font.small, fontWeight: "700", textTransform: "uppercase", letterSpacing: 0.6 },
  planLine: { flexDirection: "row", alignItems: "flex-start", gap: spacing.sm },
});

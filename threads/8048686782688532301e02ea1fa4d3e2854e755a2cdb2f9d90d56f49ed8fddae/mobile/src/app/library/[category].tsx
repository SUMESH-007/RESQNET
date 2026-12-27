import { useState } from "react";
import { ScrollView, StyleSheet, Text, View } from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";
import { useLocalSearchParams, useRouter } from "expo-router";
import {
  Badge, Body, Button, Callout, Caption, Card, Heading, Loading, Screen, SectionHeader,
} from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { colors, difficultyTones, font, spacing, sessionTypeLabels } from "@/lib/theme";
import { useApi } from "@/lib/use-api";

interface LibraryQuestion {
  id: string;
  categoryName: string;
  topic: string;
  questionText: string;
  questionType: string;
  difficulty: string;
  starterCode: string | null;
  isPremium: boolean;
  attempts: number;
  bestScore: number | null;
}

interface LibraryResponse {
  category: string;
  pro: boolean;
  questions: LibraryQuestion[];
  page: number;
  pageSize: number;
  total: number;
}

/**
 * Browse the library without scoring. Answers and sample answers stay hidden
 * until a question has actually been attempted (the API only returns submissions
 * you already made), and premium questions are gated by the server.
 */
export default function LibraryScreen() {
  const { category } = useLocalSearchParams<{ category: string }>();
  const router = useRouter();
  const [page, setPage] = useState(1);
  const { data, loading, error, reload } = useApi<LibraryResponse>(
    category ? `/library/${category}?page=${page}` : null,
  );
  const [openQuestion, setOpenQuestion] = useState<string | null>(null);
  const [detail, setDetail] = useState<{ question: LibraryQuestion; submissions: Array<{ score: number; submittedAnswer: string; createdAt: string }> } | null>(null);
  const [detailError, setDetailError] = useState("");
  const [starting, setStarting] = useState(false);

  async function openDetail(question: LibraryQuestion) {
    setOpenQuestion(question.id);
    setDetail(null);
    setDetailError("");
    try {
      const result = await api.request<{ question: LibraryQuestion; submissions: Array<{ score: number; submittedAnswer: string; createdAt: string }> }>(
        `/library/${category}/${question.id}`,
      );
      setDetail(result);
    } catch (err) {
      setDetailError(errorMessage(err));
    }
  }

  async function practise(topic?: string) {
    setStarting(true);
    try {
      const result = await api.request<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: { sessionType: "practice", categoryId: category, difficulty: "mixed", count: 5, topic: topic ?? null },
      });
      router.push(`/session/${result.session.id}`);
    } catch (err) {
      setDetailError(errorMessage(err));
    } finally {
      setStarting(false);
    }
  }

  if (loading && !data) return <Screen><Loading label="Loading the library…" /></Screen>;
  if (error && !data) return <Screen><Text style={styles.error}>{error}</Text></Screen>;
  if (!data) return null;

  return (
    <Screen>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 22 }}>{data.questions[0]?.categoryName ?? "Library"}</Heading>
        <Body muted>{data.total} questions available{data.pro ? " on your Pro plan" : " on the free plan"}.</Body>
      </View>

      {!data.pro ? (
        <Callout>
          Premium questions are hidden from browsing and blocked by the server on your current plan.
          Arena Pro unlocks the full library.
        </Callout>
      ) : null}

      <Button label="Practise this category" onPress={() => practise()} loading={starting} fullWidth />


      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Questions" subtitle={`Page ${data.page} of ${Math.max(1, Math.ceil(data.total / data.pageSize))}`} />
        {data.questions.map((question) => (
          <View key={question.id} style={{ gap: spacing.sm }}>
            <View style={{ gap: spacing.xs }}>
              <View style={styles.badgeRow}>
                <Badge tone="muted">{question.topic}</Badge>
                <Badge tone={difficultyTones[question.difficulty] ?? "muted"}>{question.difficulty}</Badge>
                <Badge tone="cyan">{sessionTypeLabels[question.questionType] ?? question.questionType}</Badge>
                {question.isPremium ? <Badge tone="amber">Pro</Badge> : null}
              </View>
              <Body>{question.questionText}</Body>
              <Caption>
                {question.attempts > 0
                  ? `Attempted ${question.attempts}× · best ${question.bestScore === null ? "—" : Math.round(question.bestScore)}`
                  : "Not attempted yet"}
              </Caption>
            </View>
            <View style={{ flexDirection: "row", gap: spacing.sm }}>
              <Button label="Details" variant="ghost" onPress={() => openDetail(question)} />
              <Button label="Practise this topic" variant="ghost" onPress={() => practise(question.topic)} />
            </View>
            {openQuestion === question.id ? (
              <Card style={{ gap: spacing.sm }}>
                {detailError ? <Callout tone="rose">{detailError}</Callout> : null}
                {!detail && !detailError ? <Loading label="Loading…" /> : null}
                {detail ? (
                  detail.submissions.length ? (
                    <>
                      <Caption>Your previous submissions</Caption>
                      {detail.submissions.map((submission, position) => (
                        <View key={`${submission.createdAt}-${position}`} style={{ gap: 2 }}>
                          <Text style={styles.rowTitle}>Score {Math.round(submission.score)}</Text>
                          <Caption>{submission.submittedAnswer}</Caption>
                        </View>
                      ))}
                      <Caption>Answers and model answers appear in the results screen after a session.</Caption>
                    </>
                  ) : (
                    <Caption>No submissions yet. Practise this topic and the results screen will show the rubric feedback.</Caption>
                  )
                ) : null}
              </Card>
            ) : null}
          </View>
        ))}
      </Card>

      <View style={styles.pager}>
        <Button label="Previous" variant="ghost" disabled={page <= 1} onPress={() => setPage((value) => Math.max(1, value - 1))} />
        <Button
          label="Next"
          variant="ghost"
          disabled={page * data.pageSize >= data.total}
          onPress={() => setPage((value) => value + 1)}
        />
      </View>
      <Button label="Refresh" variant="ghost" onPress={reload} fullWidth />
    </Screen>
  );
}

const styles = StyleSheet.create({
  badgeRow: { flexDirection: "row", flexWrap: "wrap", gap: spacing.xs },
  rowTitle: { color: colors.ivory, fontSize: font.body, fontWeight: "600" },
  pager: { flexDirection: "row", justifyContent: "space-between", gap: spacing.md },
  error: { color: colors.rose, padding: spacing.lg },
});

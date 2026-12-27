import { useState, type ReactNode } from "react";
import { useRouter } from "expo-router";
import { Alert, RefreshControl, StyleSheet, Text, View } from "react-native";
import {
  Badge, Body, Button, Callout, Caption, Card, Chip, Heading, Screen, SectionHeader, Segmented,
} from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { formatDuration, relativeTime } from "@/lib/format";
import { colors, font, spacing } from "@/lib/theme";
import type { SessionSummary } from "@/lib/types";

type Difficulty = "mixed" | "beginner" | "intermediate" | "advanced";

interface SessionList {
  sessions: SessionSummary[];
  inProgress?: Array<{ id: string; sessionType: string; questionCount: number; startedAt: string; categoryName: string }>;
  total: number;
}

/**
 * Shared setup panel for the arena modes. The server decides which questions are
 * eligible (including premium gating), so the client only ever sends a
 * configuration and receives question ids back.
 */
export function ArenaSetup({
  sessionType,
  title,
  blurb,
  note,
  categoryLabel,
  categoryOptions,
  defaultCategory,
  showDifficulty = true,
  countOptions,
  defaultCount,
  topicOptions,
  history,
  historyLoading,
  onRefreshHistory,
  refreshing,
  headerExtra,
  bonusPlacement = "arena",
}: {
  sessionType: "mock_interview" | "aptitude_test" | "coding" | "communication";
  title: string;
  blurb: string;
  note: string;
  categoryLabel?: string;
  categoryOptions?: Array<{ value: string; label: string }>;
  defaultCategory?: string;
  showDifficulty?: boolean;
  countOptions: number[];
  defaultCount: number;
  topicOptions?: string[];
  history?: SessionList | null;
  historyLoading?: boolean;
  onRefreshHistory?: () => void;
  refreshing?: boolean;
  headerExtra?: ReactNode;
  bonusPlacement?: "home" | "practice" | "arena";
}) {
  const router = useRouter();
  const [category, setCategory] = useState(defaultCategory ?? "");
  const [difficulty, setDifficulty] = useState<Difficulty>("mixed");
  const [count, setCount] = useState(defaultCount);
  const [topic, setTopic] = useState("");
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState("");

  async function start(overrides?: { difficulty?: Difficulty; count?: number }, forceNew = false) {
    // Repeated taps must not pile up duplicate sessions: if this mode already has
    // an unfinished session, offer to resume it instead of silently creating a
    // second one. The server allows multiple sessions; the UI should not.
    const open = history?.inProgress?.[0];
    if (open && !forceNew) {
      Alert.alert(
        "Unfinished session",
        `You already have an unfinished ${open.categoryName} session with ${open.questionCount} questions. Resuming keeps your saved answers.`,
        [
          { text: "Start a new one", style: "destructive", onPress: () => void start(overrides, true) },
          { text: "Resume the open one", onPress: () => router.push(`/session/${open.id}`) },
        ],
      );
      return;
    }
    setStarting(true);
    setError("");
    try {
      const result = await api.request<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: {
          sessionType,
          categoryId: category || null,
          difficulty: (overrides?.difficulty ?? difficulty) === "mixed" ? "mixed" : (overrides?.difficulty ?? difficulty),
          count: overrides?.count ?? count,
          topic: topic || null,
        },
      });
      router.push(`/session/${result.session.id}`);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setStarting(false);
    }
  }

  return (
    <Screen refreshControl={
      onRefreshHistory
        ? <RefreshControl refreshing={Boolean(refreshing)} onRefresh={onRefreshHistory} tintColor={colors.violet2} />
        : undefined
    }>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 24 }}>{title}</Heading>
        <Body muted>{blurb}</Body>
      </View>

      {headerExtra}

      <Card style={{ gap: spacing.lg }}>
        {categoryOptions?.length && categoryLabel ? (
          <View style={{ gap: spacing.sm }}>
            <Caption>{categoryLabel}</Caption>
            <View style={styles.chipRow}>
              {categoryOptions.map((option) => (
                <Chip
                  key={option.value}
                  label={option.label}
                  active={category === option.value}
                  onPress={() => setCategory(option.value)}
                />
              ))}
            </View>
          </View>
        ) : null}

        {showDifficulty ? (
          <View style={{ gap: spacing.sm }}>
            <Caption>Difficulty</Caption>
            <Segmented
              value={difficulty}
              onChange={setDifficulty}
              options={[
                { value: "mixed", label: "Mixed" },
                { value: "beginner", label: "Easy" },
                { value: "intermediate", label: "Medium" },
                { value: "advanced", label: "Hard" },
              ]}
            />
          </View>
        ) : null}

        {topicOptions?.length ? (
          <View style={{ gap: spacing.sm }}>
            <Caption>Topic</Caption>
            <View style={styles.chipRow}>
              <Chip label="All topics" active={!topic} onPress={() => setTopic("")} />
              {topicOptions.map((option) => (
                <Chip key={option} label={option} active={topic === option} onPress={() => setTopic(option)} />
              ))}
            </View>
          </View>
        ) : null}

        <View style={{ gap: spacing.sm }}>
          <Caption>Length: {count} questions</Caption>
          <Segmented
            value={String(count)}
            onChange={(value) => setCount(Number(value))}
            options={countOptions.map((option) => ({ value: String(option), label: String(option) }))}
          />
        </View>

        {error ? <Callout tone="rose">{error}</Callout> : null}
        <Button label="Start session" onPress={() => start()} loading={starting} fullWidth />
        <Caption>{note}</Caption>
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Previous attempts" subtitle="Scores come from the server" />
        {historyLoading ? <Caption>Loading…</Caption> : null}
        {history && history.sessions.length === 0 ? <Caption>No attempts yet.</Caption> : null}
        {(history?.sessions ?? []).slice(0, 6).map((session) => (
          <View key={session.id} style={styles.rowBetween}>
            <View style={{ flex: 1, gap: 2 }}>
              <Text style={styles.rowTitle}>
                {session.status === "completed" ? `${Math.round(session.score ?? 0)}%` : "In progress"} · {session.questionCount} questions
              </Text>
              <Caption>{relativeTime(session.completedAt ?? session.startedAt)} · {formatDuration(session.durationSeconds)}</Caption>
            </View>
            {session.status === "completed"
              ? <Button label="Report" variant="ghost" onPress={() => router.push(`/results/${session.id}`)} />
              : <Button label="Resume" variant="ghost" onPress={() => router.push(`/session/${session.id}`)} />}
          </View>
        ))}
      </Card>

      <Badge tone="muted">{note}</Badge>
    </Screen>
  );
}

const styles = StyleSheet.create({
  chipRow: { flexDirection: "row", flexWrap: "wrap", gap: spacing.sm },
  rowBetween: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
  rowTitle: { color: colors.ivory, fontSize: font.body, fontWeight: "600" },
});

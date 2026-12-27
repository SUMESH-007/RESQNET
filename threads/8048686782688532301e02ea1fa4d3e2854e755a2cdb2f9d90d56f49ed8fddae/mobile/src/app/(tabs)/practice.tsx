import { Ionicons } from "@expo/vector-icons";
import { useEffect, useMemo, useState } from "react";
import { useLocalSearchParams, useRouter } from "expo-router";
import { Pressable, RefreshControl, StyleSheet, Text, View } from "react-native";
import {
  Badge, Body, Button, Callout, Caption, Card, Chip, EmptyState, ErrorState, Heading,
  Input, Loading, Screen, SectionHeader, Segmented, StatGrid, StatTile,
} from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { formatDuration, relativeTime } from "@/lib/format";
import { categoryAccent, estimateMinutes } from "@/lib/practice-catalog";
import { accents, colors, font, radius, spacing } from "@/lib/theme";
import type { Category, SessionSummary } from "@/lib/types";
import { useApi } from "@/lib/use-api";

/** Ionicons glyph per backend iconKey, with a safe fallback. */
const CATEGORY_ICONS: Record<string, string> = {
  users: "people-outline",
  code: "code-slash-outline",
  calculator: "calculator-outline",
  terminal: "terminal-outline",
  message: "chatbubbles-outline",
  brain: "bulb-outline",
  database: "server-outline",
  layers: "layers-outline",
  "file-text": "document-text-outline",
};

type Difficulty = "mixed" | "beginner" | "intermediate" | "advanced";

interface SessionList {
  sessions: SessionSummary[];
  inProgress: Array<{ id: string; sessionType: string; questionCount: number; startedAt: string; categoryName: string }>;
  total: number;
}

export default function PracticeScreen() {
  const params = useLocalSearchParams<{ category?: string; bonus?: string }>();
  const router = useRouter();
  const categories = useApi<{ pro: boolean; categories: Category[] }>("/categories");
  const history = useApi<SessionList>("/sessions?type=practice");
  const [category, setCategory] = useState<string>(params.category ?? "");
  const [difficulty, setDifficulty] = useState<Difficulty>("mixed");
  const [count, setCount] = useState(params.bonus ? 5 : 5);
  const [topic, setTopic] = useState("");
  const [query, setQuery] = useState("");
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState("");

  /**
   * A topic only exists inside the category it belongs to, so changing category
   * has to drop it. Keeping it would send a topic name the new category does not
   * have, the server would match nothing, and the user would be stuck on an empty
   * "no questions match" state with a disabled start button.
   */
  function chooseCategory(next: string) {
    setCategory(next);
    setTopic("");
    setError("");
  }

  useEffect(() => {
    if (params.category) chooseCategory(params.category);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [params.category]);

  const selected = useMemo(
    () => categories.data?.categories.find((item) => item.id === category) ?? null,
    [categories.data, category],
  );

  /** Search covers the category name, description and topic names. */
  const visibleCategories = useMemo(() => {
    const all = categories.data?.categories ?? [];
    const needle = query.trim().toLowerCase();
    if (!needle) return all;
    return all.filter((item) =>
      item.name.toLowerCase().includes(needle)
      || item.description.toLowerCase().includes(needle)
      || item.topics.some((entry) => entry.topic.toLowerCase().includes(needle)));
  }, [categories.data, query]);

  async function start() {
    setStarting(true);
    setError("");
    try {
      const result = await api.request<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: {
          sessionType: "practice",
          categoryId: category || null,
          // The API expects the literal "mixed" here; sending null is a validation
          // error ("Please fix the highlighted fields.") and the session never starts.
          difficulty,
          count,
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

  if (categories.loading && !categories.data) return <Screen><Loading label="Loading categories…" /></Screen>;
  if (categories.error && !categories.data) {
    return <Screen><ErrorState message={categories.error} onRetry={categories.reload} /></Screen>;
  }

  return (
    <Screen refreshControl={
      <RefreshControl
        refreshing={categories.refreshing || history.refreshing}
        onRefresh={() => { void categories.reload(); void history.reload(); }}
        tintColor={colors.violet2}
      />
    }>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 24 }}>Choose your training ground</Heading>
        <Body muted>Every session is scored on the server and saved to your analytics.</Body>
      </View>

      {history.data?.inProgress?.length ? (
        <Card tone="amber" style={{ gap: spacing.md }}>
          <Badge tone="amber">Unfinished session</Badge>
          <Body>{history.data.inProgress[0].categoryName} · {history.data.inProgress[0].questionCount} questions</Body>
          <Button label="Resume" onPress={() => router.push(`/session/${history.data!.inProgress[0].id}`)} />
        </Card>
      ) : null}

      <Card style={{ gap: spacing.lg }}>
        <SectionHeader title="New practice session" subtitle="Pick a category, difficulty and length" />

        <Input
          label="Search categories and topics"
          value={query}
          onChangeText={setQuery}
          placeholder="e.g. joins, puzzles, strengths…"
          hint={query && visibleCategories.length === 0
            ? "Nothing matches that search. Try a shorter word, or clear it."
            : undefined}
        />

        {/*
          "Any category" is a pill, the categories below are cards. Sharing one
          wrapping row made the pill stretch to the height of the tallest card
          and render as a giant circle, so the pill keeps its own row.
        */}
        <View style={styles.chipRow}>
          <Chip label="Any category" active={!category} onPress={() => chooseCategory("")} />
        </View>

        <View style={styles.categoryGrid}>
          {visibleCategories.map((item) => {
            const total = item.freeCount + item.premiumCount;
            const empty = total === 0;
            const accent = accents[categoryAccent(item.id)];
            const active = category === item.id;
            return (
              <Pressable
                key={item.id}
                disabled={empty}
                accessibilityRole="button"
                accessibilityState={{ disabled: empty, selected: active }}
                accessibilityLabel={empty ? `${item.name}, no questions available` : `${item.name}, ${total} questions`}
                onPress={() => chooseCategory(item.id)}
                style={({ pressed }) => [
                  styles.categoryCard,
                  { borderColor: active ? accent.border : colors.line, backgroundColor: active ? accent.fill : colors.panel },
                  empty && { opacity: 0.5 },
                  pressed && !empty && { opacity: 0.85 },
                ]}
              >
                <View style={[styles.categoryIcon, { backgroundColor: accent.fill, borderColor: accent.border }]}>
                  <Ionicons name={(CATEGORY_ICONS[item.iconKey] ?? "layers-outline") as never} size={17} color={accent.tint} />
                </View>
                <View style={{ flex: 1, gap: 2 }}>
                  <Text style={styles.categoryName} numberOfLines={1}>{item.name}</Text>
                  <Caption numberOfLines={2}>
                    {empty
                      ? "No questions available yet"
                      : `${total} questions${item.premiumLockedCount > 0 ? ` · ${item.premiumLockedCount} Pro` : ""}${item.attempted > 0 ? ` · ${item.attempted} attempted` : ""}`}
                  </Caption>
                </View>
                {active ? <Ionicons name="checkmark-circle" size={18} color={accent.tint} /> : null}
              </Pressable>
            );
          })}
        </View>

        {visibleCategories.length === 0 ? (
          <Caption>No category matches “{query}”. Clear the search to see all {categories.data?.categories.length ?? 0}.</Caption>
        ) : null}
        {visibleCategories.some((item) => item.freeCount + item.premiumCount === 0) ? (
          <Caption>Categories with no questions are shown greyed out instead of opening an empty session.</Caption>
        ) : null}

        {selected ? (
          <View style={{ gap: spacing.sm }}>
            <Caption>{selected.description}</Caption>
            <Caption>
              {selected.freeCount} free questions
              {selected.premiumLockedCount > 0 ? ` · ${selected.premiumLockedCount} locked on Arena Pro` : ""}
              {selected.attempted > 0 ? ` · ${selected.attempted} attempted` : ""}
            </Caption>
            {selected.topics.length > 0 ? (
              <View style={styles.chipRow}>
                <Chip label="All topics" active={!topic} onPress={() => { setTopic(""); setError(""); }} />
                {selected.topics.map((item) => (
                  <Chip
                    key={item.topic}
                    label={`${item.topic} (${item.count})`}
                    active={topic === item.topic}
                    onPress={() => { setTopic(item.topic); setError(""); }}
                  />
                ))}
              </View>
            ) : null}
          </View>
        ) : null}

        <View style={{ gap: spacing.sm }}>
          <Caption>Difficulty</Caption>
          <Segmented
            value={difficulty}
            onChange={(value) => { setDifficulty(value); setError(""); }}
            options={[
              { value: "mixed", label: "Mixed" },
              { value: "beginner", label: "Easy" },
              { value: "intermediate", label: "Medium" },
              { value: "advanced", label: "Hard" },
            ]}
          />
        </View>

        <View style={{ gap: spacing.sm }}>
          <Caption>Questions: {count} · about {estimateMinutes(count)} minutes</Caption>
          <Segmented
            value={String(count)}
            onChange={(value) => setCount(Number(value))}
            options={[{ value: "5", label: "5" }, { value: "10", label: "10" }, { value: "15", label: "15" }]}
          />
        </View>

        {error ? <Callout tone="rose">{error}</Callout> : null}
        <Button label={starting ? "Starting…" : `Start ${count}-question session`} onPress={start} loading={starting} fullWidth />
        <Caption>
          Answers are submitted one at a time and saved immediately. Closing the app mid-session keeps
          your progress, and you can resume from here.
        </Caption>
      </Card>


      <Card style={{ gap: spacing.sm }}>
        <SectionHeader
          title="Long-form drills"
          subtitle="Mock interviews, timed aptitude, coding and communication"
        />
        <Button label="Open the Arena" variant="secondary" onPress={() => router.push("/(tabs)/arena")} fullWidth />
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Your practice history" subtitle="Newest first" />
        {history.loading && !history.data ? <Loading label="Loading history…" /> : null}
        {history.data && history.data.sessions.length === 0 ? (
          <EmptyState
            title="No sessions yet"
            message="Pick a category above, or jump straight in with five mixed questions."
            action={<Button label="Start your first session" onPress={start} loading={starting} />}
          />
        ) : null}
        {(history.data?.sessions ?? []).map((session) => (
          <View key={session.id} style={styles.rowBetween}>
            <View style={{ flex: 1, gap: 2 }}>
              <Text style={styles.rowTitle}>{session.categoryName} · {session.difficulty}</Text>
              <Caption>
                {session.status === "completed"
                  ? `${session.correctCount}/${session.questionCount} correct · ${formatDuration(session.durationSeconds)} · ${relativeTime(session.completedAt)}`
                  : `${session.status.replace("_", " ")} · started ${relativeTime(session.startedAt)}`}
              </Caption>
            </View>
            {session.status === "completed" ? (
              <Button label="Review" variant="ghost" onPress={() => router.push(`/results/${session.id}`)} />
            ) : (
              <Button label="Resume" variant="ghost" onPress={() => router.push(`/session/${session.id}`)} />
            )}
          </View>
        ))}
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Question library" subtitle="Browse questions by category" />
        {(categories.data?.categories ?? []).map((item) => (
          <Button
            key={item.id}
            label={`${item.name} · ${item.freeCount + item.premiumCount} questions`}
            variant="secondary"
            onPress={() => router.push(`/library/${item.id}`)}
            fullWidth
          />
        ))}
      </Card>

      <StatGrid>
        <StatTile label="Categories" value={String(categories.data?.categories.length ?? 0)} />
        <StatTile label="Sessions" value={String(history.data?.total ?? 0)} tone="mint" />
      </StatGrid>
    </Screen>
  );
}

const styles = StyleSheet.create({
  chipRow: { flexDirection: "row", flexWrap: "wrap", gap: spacing.sm, alignItems: "flex-start" },
  categoryGrid: { flexDirection: "row", flexWrap: "wrap", gap: spacing.sm, alignItems: "flex-start" },
  categoryCard: {
    flexDirection: "row", alignItems: "center", gap: spacing.sm, flexGrow: 1, flexBasis: 150,
    borderWidth: 1, borderRadius: radius.md, paddingVertical: spacing.sm, paddingHorizontal: spacing.md,
    minHeight: 60,
  },
  categoryIcon: {
    width: 32, height: 32, borderRadius: radius.sm, borderWidth: 1,
    alignItems: "center", justifyContent: "center",
  },
  categoryName: { color: colors.ivory, fontSize: font.small, fontWeight: "700" },
  rowBetween: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
  rowTitle: { color: colors.ivory, fontSize: font.body, fontWeight: "600" },
});

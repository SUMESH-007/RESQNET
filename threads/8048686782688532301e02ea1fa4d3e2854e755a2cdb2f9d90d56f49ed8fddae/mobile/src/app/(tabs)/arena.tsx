import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { RefreshControl, StyleSheet, Text, View } from "react-native";
import { Badge, Body, Button, Caption, Card, EmptyState, Heading, Loading, Screen, SectionHeader } from "@/components/ui";
import { relativeTime } from "@/lib/format";
import { accents, colors, font, radius, spacing, sessionTypeLabels } from "@/lib/theme";
import type { SessionSummary } from "@/lib/types";
import { useApi } from "@/lib/use-api";

interface SessionList {
  sessions: SessionSummary[];
  inProgress: Array<{ id: string; sessionType: string; questionCount: number; startedAt: string; categoryName: string }>;
  total: number;
}

const ARENA_MODES = [
  {
    href: "/arena/mock-interview",
    key: "mock_interview" as const,
    title: "Mock interview",
    icon: "people-outline",
    accent: "violet" as const,
    blurb: "A structured, sequential interview (HR, technical, behavioural or mixed) with a written practice report.",
    detail: "Rubric-based feedback, not a real-time AI interviewer.",
  },
  {
    href: "/arena/aptitude",
    key: "aptitude_test" as const,
    title: "Aptitude arena",
    icon: "timer-outline",
    accent: "amber" as const,
    blurb: "Timed quantitative, logical and verbal aptitude sets with per-topic accuracy.",
    detail: "The timer keeps running while the test is open.",
  },
  {
    href: "/arena/coding",
    key: "coding" as const,
    title: "Coding reasoning",
    icon: "terminal-outline",
    accent: "mint" as const,
    blurb: "Explain your approach, pseudocode and complexity and get rubric feedback on structure.",
    detail: "Code is never executed on the server.",
  },
  {
    href: "/arena/communication",
    key: "communication" as const,
    title: "Communication lab",
    icon: "chatbubbles-outline",
    accent: "coral" as const,
    blurb: "STAR answers, professional email and group-discussion prompts with structure feedback.",
    detail: "Feedback covers structure and coverage, never personality or accent.",
  },
] as const;

export default function ArenaScreen() {
  const router = useRouter();
  const mock = useApi<SessionList>("/sessions?type=mock_interview");
  const aptitude = useApi<SessionList>("/sessions?type=aptitude_test");
  const coding = useApi<SessionList>("/sessions?type=coding");
  const communication = useApi<SessionList>("/sessions?type=communication");

  const loading = mock.loading && aptitude.loading && coding.loading && communication.loading;
  const refreshing = mock.refreshing || aptitude.refreshing || coding.refreshing || communication.refreshing;
  if (loading) return <Screen><Loading label="Loading the arena…" /></Screen>;

  const historyByHref: Record<string, SessionList | null> = {
    "/arena/mock-interview": mock.data,
    "/arena/aptitude": aptitude.data,
    "/arena/coding": coding.data,
    "/arena/communication": communication.data,
  };

  // Every unfinished arena session, newest first, in one place.
  const openSessions = [mock.data, aptitude.data, coding.data, communication.data]
    .flatMap((list) => list?.inProgress ?? [])
    .sort((a, b) => b.startedAt.localeCompare(a.startedAt));

  // Real performance summary across arena modes.
  const completed = [mock.data, aptitude.data, coding.data, communication.data]
    .flatMap((list) => (list?.sessions ?? []).filter((session) => session.status === "completed" && session.score !== null));
  const average = completed.length
    ? Math.round(completed.reduce((sum, session) => sum + (session.score ?? 0), 0) / completed.length)
    : null;
  const best = completed.length ? Math.max(...completed.map((session) => session.score ?? 0)) : null;

  return (
    <Screen refreshControl={
      <RefreshControl
        refreshing={refreshing}
        tintColor={colors.violet2}
        onRefresh={() => { void mock.reload(); void aptitude.reload(); void coding.reload(); void communication.reload(); }}
      />
    }>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 24 }}>The arena</Heading>
        <Body muted>Longer-form drills: more questions in one sitting, a report at the end, and a timer where it matters.</Body>
      </View>

      <Card style={{ gap: spacing.sm }}>
        <Caption>PRACTICE VS ARENA</Caption>
        <Body muted>
          Practice is a quick 5–15 question set you can repeat any time. Arena modes are longer, structured
          drills with their own history and reports. Both are scored on the server and count towards XP.
        </Body>
      </Card>

      {/* One clear home for every unfinished arena session. */}
      {openSessions.length > 0 ? (
        <Card tone="amber" style={{ gap: spacing.md }}>
          <SectionHeader
            title="Continue training"
            subtitle={`${openSessions.length} unfinished ${openSessions.length === 1 ? "session" : "sessions"} · resuming keeps your saved answers`}
          />
          {openSessions.slice(0, 4).map((session) => (
            <View key={session.id} style={styles.rowBetween}>
              <View style={{ flex: 1, gap: 2 }}>
                <Text style={styles.rowTitle}>{sessionTypeLabels[session.sessionType] ?? session.sessionType}</Text>
                <Caption>
                  {session.categoryName} · {session.questionCount} questions · started {relativeTime(session.startedAt)}
                </Caption>
              </View>
              <Button label="Resume" variant="secondary" onPress={() => router.push(`/session/${session.id}`)} />
            </View>
          ))}
        </Card>
      ) : null}

      {completed.length > 0 ? (
        <Card style={styles.summaryRow}>
          <View style={styles.summaryCell}>
            <Text style={styles.summaryValue}>{average}%</Text>
            <Caption>Average arena score</Caption>
          </View>
          <View style={styles.summaryCell}>
            <Text style={[styles.summaryValue, { color: colors.amber }]}>{best}%</Text>
            <Caption>Best arena score</Caption>
          </View>
          <View style={styles.summaryCell}>
            <Text style={[styles.summaryValue, { color: colors.mint }]}>{completed.length}</Text>
            <Caption>Drills completed</Caption>
          </View>
        </Card>
      ) : null}

      {ARENA_MODES.map((mode) => {
        const history = historyByHref[mode.href];
        const finished = (history?.sessions ?? []).filter((session) => session.status === "completed" && session.score !== null);
        const modeAverage = finished.length
          ? Math.round(finished.reduce((sum, session) => sum + (session.score ?? 0), 0) / finished.length)
          : null;
        const open = history?.inProgress?.[0];
        const accent = accents[mode.accent];
        return (
          <Card key={mode.href} style={{ gap: spacing.md }}>
            <View style={{ flexDirection: "row", alignItems: "center", gap: spacing.md }}>
              <View style={[styles.modeIcon, { backgroundColor: accent.fill, borderColor: accent.border }]}>
                <Ionicons name={mode.icon as never} size={19} color={accent.tint} />
              </View>
              <View style={{ flex: 1, gap: 2 }}>
                <Heading>{mode.title}</Heading>
                <Caption>{modeAverage === null ? "Not attempted yet" : `Average ${modeAverage}% over ${finished.length}`}</Caption>
              </View>
              {open ? <Badge tone="amber">Open</Badge> : null}
            </View>
            <Body muted>{mode.blurb}</Body>
            <Caption>{mode.detail}</Caption>
            {(history?.sessions ?? []).slice(0, 2).map((session) => (
              <View key={session.id} style={styles.rowBetween}>
                <Caption>
                  {session.status === "completed"
                    ? `${Math.round(session.score ?? 0)}% · ${session.questionCount} questions · ${relativeTime(session.completedAt)}`
                    : `Unfinished · ${session.questionCount} questions · started ${relativeTime(session.startedAt)}`}
                </Caption>
                <Button
                  label={session.status === "completed" ? "Report" : "Resume"}
                  variant="ghost"
                  onPress={() => router.push(session.status === "completed" ? `/results/${session.id}` : `/session/${session.id}`)}
                />
              </View>
            ))}
            {open ? (
              <Button label={`Resume ${mode.title.toLowerCase()}`} onPress={() => router.push(`/session/${open.id}`)} fullWidth />
            ) : null}
            <Button
              label={open ? "Start another anyway" : `Start ${mode.title.toLowerCase()}`}
              variant={open ? "ghost" : "secondary"}
              onPress={() => router.push(mode.href)}
              fullWidth
            />
          </Card>
        );
      })}

      {completed.length === 0 && openSessions.length === 0 ? (
        <EmptyState
          title="No arena sessions yet"
          message="Pick one mode above. Every drill saves your answers as you go, and the report lands the moment you finish."
          action={<Button label="Start a mock interview" onPress={() => router.push("/arena/mock-interview")} />}
        />
      ) : null}
    </Screen>
  );
}

const styles = StyleSheet.create({
  rowBetween: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
  rowTitle: { color: colors.ivory, fontSize: font.body, fontWeight: "600" },
  modeIcon: {
    width: 40, height: 40, borderRadius: radius.md, borderWidth: 1,
    alignItems: "center", justifyContent: "center",
  },
  summaryRow: { flexDirection: "row", flexWrap: "wrap", gap: spacing.sm, paddingVertical: spacing.md },
  summaryCell: { flexGrow: 1, flexBasis: 90, alignItems: "flex-start", gap: 2 },
  summaryValue: { color: colors.violet3, fontSize: 22, fontWeight: "800" },
});

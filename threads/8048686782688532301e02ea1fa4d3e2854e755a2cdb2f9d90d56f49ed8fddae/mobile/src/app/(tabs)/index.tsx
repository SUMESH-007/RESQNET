import { Ionicons } from "@expo/vector-icons";
import { useRouter } from "expo-router";
import { useState } from "react";
import {
  Pressable, RefreshControl, StyleSheet, Text, useWindowDimensions, View,
} from "react-native";
import { TrendBars } from "@/components/charts";
import {
  Badge, Body, Button, Callout, Caption, Card, EmptyState, ErrorState, Heading, KeyValue, Loading,
  ProgressBar, Screen, SectionHeader,
} from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { formatDuration, percent, relativeTime } from "@/lib/format";
import { personalBests, readinessEntries, trainingPlan, verdictLabels } from "@/lib/insights";
import {
  PRACTICE_ACCENTS, PRACTICE_CATALOG, practiceMeta, practiceTarget, type PracticeEntry,
} from "@/lib/practice-catalog";
import { accents, colors, font, radius, spacing, sessionTypeLabels } from "@/lib/theme";
import type { AnalyticsData, Category, DashboardData, QuestItem, SessionSummary } from "@/lib/types";
import { useApi } from "@/lib/use-api";

/**
 * Home is the command centre: who you are today, what to do next, and the real
 * numbers behind both. Every stat comes from /dashboard or /analytics — the
 * screen never invents a streak, a score or a recommendation, and any section
 * that has nothing true to show stays hidden.
 */
export default function HomeScreen() {
  const { data, loading, refreshing, error, reload } = useApi<DashboardData>("/dashboard");
  const categories = useApi<{ pro: boolean; categories: Category[] }>("/categories");
  const analytics = useApi<AnalyticsData>("/analytics");
  const sessions = useApi<{ sessions: SessionSummary[]; inProgress: Array<{ id: string }>; total: number }>("/sessions");
  const { user } = useAuth();
  const router = useRouter();
  const { width } = useWindowDimensions();
  const [claimMessage, setClaimMessage] = useState("");
  const [startError, setStartError] = useState("");
  const [starting, setStarting] = useState(false);

  if (loading && !data) return <Screen><Loading label="Loading your dashboard…" /></Screen>;
  if (error && !data) return <Screen><ErrorState message={error} onRetry={reload} /></Screen>;
  if (!data) return <Screen><EmptyState title="No dashboard data" message="Pull down to try again." /></Screen>;

  const { totals, readiness, leaderboard, recommendation, inProgress } = data;
  const columns = width >= 720 ? 3 : 2;
  const totalAttempts = data.trend.reduce((sum, point) => sum + point.attempts, 0);
  const questsDone = data.quests.filter((quest) => quest.claimed || quest.completed).length;

  // Coaching inputs: the weakest category with real attempts, then the plan.
  const readinessRows = readinessEntries(analytics.data);
  const weakest = readinessRows.find((entry) => entry.verdict === "needs-work" && !entry.untouched) ?? null;
  const plan = trainingPlan(data, weakest?.id ?? null, weakest?.name ?? null);
  const bests = personalBests(sessions.data?.sessions ?? [], analytics.data);

  async function startPractice() {
    setStartError("");
    if (inProgress) {
      router.push(`/session/${inProgress.id}`);
      return;
    }
    setStarting(true);
    try {
      const result = await api.request<{ session: { id: string } }>("/sessions", {
        method: "POST",
        body: { sessionType: "practice", difficulty: "mixed", count: 5 },
      });
      router.push(`/session/${result.session.id}`);
    } catch (err) {
      setStartError(errorMessage(err));
    } finally {
      setStarting(false);
    }
  }

  async function claimQuest(quest: QuestItem) {
    setClaimMessage("");
    try {
      const result = await api.request<{ xpAwarded: number; alreadyClaimed: boolean }>(`/quests/${quest.id}/claim`, { method: "POST" });
      setClaimMessage(result.alreadyClaimed
        ? "That reward was already claimed for this period."
        : `+${result.xpAwarded} XP claimed.`);
      await reload();
    } catch (err) {
      setClaimMessage(err instanceof Error ? err.message : "Could not claim that reward.");
    }
  }

  function openEntry(entry: PracticeEntry) {
    router.push(practiceTarget(entry) as never);
  }

  return (
    <Screen refreshControl={
      <RefreshControl
        refreshing={refreshing || categories.refreshing || analytics.refreshing}
        onRefresh={() => { void reload(); void categories.reload(); void analytics.reload(); void sessions.reload(); }}
        tintColor={colors.violet2}
      />
    }>
      {/* Hero: greeting, streak, level and the one action that matters. */}
      <View style={styles.hero}>
        <View style={[styles.glow, styles.glowViolet]} pointerEvents="none" />
        <View style={[styles.glow, styles.glowMint]} pointerEvents="none" />
        <View style={styles.heroTop}>
          <View style={{ flex: 1, gap: 3 }}>
            <Text style={styles.eyebrow}>
              {totals.practisedToday
                ? "PRACTISED TODAY · STREAK SAFE"
                : data.isNewUser
                  ? "WELCOME TO THE ARENA"
                  : "READY FOR TODAY'S ROUND"}
            </Text>
            <Heading style={{ fontSize: 26 }}>Hi {data.greetingName}</Heading>
          </View>
          <View style={styles.streakPill} accessibilityLabel={`${totals.streak} day streak`}>
            <Ionicons name="flame" size={13} color={colors.amber} />
            <Text style={styles.streakText}>{totals.streak}d</Text>
          </View>
        </View>

        <View style={{ gap: 6 }}>
          <View style={styles.rowBetween}>
            <Text style={styles.levelText}>Level {totals.level}</Text>
            <Text style={styles.levelMeta}>{totals.levelInto} / {totals.levelNeeded} XP to next level</Text>
          </View>
          <ProgressBar percent={totals.levelPercent} />
        </View>

        <Button
          label={inProgress ? "Resume your session" : "Start practicing"}
          onPress={startPractice}
          loading={starting}
          fullWidth
        />
        <View style={styles.heroFooter}>
          <Caption numberOfLines={1} style={{ flex: 1 }}>
            {inProgress
              ? `${inProgress.categoryName || sessionTypeLabels[inProgress.sessionType] || "Session"} · ${inProgress.questionCount} questions · started ${relativeTime(inProgress.startedAt)}`
              : "5 mixed questions · scored instantly · saved to your progress"}
          </Caption>
          <Pressable accessibilityRole="button" onPress={() => router.push("/practice")}>
            <Text style={styles.linkText}>Choose category</Text>
          </Pressable>
        </View>
        {startError ? <Callout tone="rose">{startError}</Callout> : null}
      </View>

      {/* Today's plan — real steps, each one opens the screen that does it. */}
      <Card style={{ gap: spacing.md }}>
        <SectionHeader
          title="Today's plan"
          subtitle={plan.personalised ? "Built from your own results" : "A starter plan until we have your history"}
          action={<Button label="All quests" variant="ghost" onPress={() => router.push("/quests")} />}
        />
        {plan.steps.map((step) => (
          <View key={step.key} style={styles.planRow}>
            <View style={[styles.planIcon, { backgroundColor: accents.mint.fill, borderColor: accents.mint.border }]}>
              <Ionicons name={step.done ? "checkmark" : "sparkles-outline"} size={15} color={accents.mint.tint} />
            </View>
            <View style={{ flex: 1, gap: 2 }}>
              <Text style={styles.planTitle}>{step.title}</Text>
              <Caption numberOfLines={2}>{step.detail}</Caption>
            </View>
            <Button label={step.done ? "Open" : "Go"} variant="secondary" onPress={() => router.push(step.route as never)} />
          </View>
        ))}
      </Card>

      {/* The six modes. Counts are live from /categories. */}
      <View style={{ gap: spacing.md }}>
        <SectionHeader
          title="Practice"
          subtitle="Pick a mode and start in one tap"
          action={<Button label="See all" variant="ghost" onPress={() => router.push("/practice")} />}
        />
        <View style={styles.grid}>
          {PRACTICE_CATALOG.map((entry) => {
            const meta = practiceMeta(entry, categories.data?.categories ?? null);
            const accent = PRACTICE_ACCENTS[entry.accent];
            const unavailable = meta === null;
            return (
              <Pressable
                key={entry.key}
                accessibilityRole="button"
                accessibilityState={{ disabled: unavailable }}
                accessibilityLabel={unavailable ? `${entry.title}, no questions yet` : `${entry.title}. ${meta}`}
                disabled={unavailable}
                onPress={() => openEntry(entry)}
                style={({ pressed }) => [
                  styles.practiceCard,
                  { flexBasis: columns === 3 ? 200 : 132 },
                  unavailable && { opacity: 0.55 },
                  pressed && !unavailable && { opacity: 0.85 },
                ]}
              >
                <View style={[styles.iconWrap, { backgroundColor: accent.background, borderColor: accent.border }]}>
                  <Ionicons name={entry.icon as never} size={19} color={accent.icon} />
                </View>
                <Text style={styles.cardTitle} numberOfLines={2}>{entry.title}</Text>
                <Text style={styles.cardMeta} numberOfLines={2}>{unavailable ? "No questions yet" : meta}</Text>
              </Pressable>
            );
          })}
        </View>
      </View>

      {/* Compact progress strip: XP, streak, accuracy, readiness. */}
      <Card style={styles.statStrip}>
        <StatCell icon="flash" label="XP" value={String(totals.xp)} tint={colors.violet3} />
        <StatCell icon="flame" label="Streak" value={`${totals.streak}d`} tint={colors.amber} />
        <StatCell icon="checkmark-done" label="Accuracy" value={percent(totals.accuracy)} tint={colors.mint} />
        <StatCell
          icon="speedometer"
          label="Readiness"
          value={readiness.insufficient || totals.readiness === null ? "—" : String(totals.readiness)}
          tint={colors.cyan}
        />
      </Card>
      <Caption style={{ marginTop: -spacing.sm }}>
        {readiness.insufficient
          ? "Readiness needs a few more answered questions before it means anything."
          : readiness.explanation}
      </Caption>
      {/* Readiness map preview: which categories are strong, developing, or thin. */}
      {readinessRows.length > 0 ? (
        <Card style={{ gap: spacing.md }}>
          <SectionHeader
            title="Readiness map"
            subtitle={readiness.insufficient ? "More answers needed before scores are meaningful"
              : "Strengths and gaps from your own answers"}
            action={<Button label="Analytics" variant="ghost" onPress={() => router.push("/analytics")} />}
          />
          {readinessRows.slice(0, 4).map((entry) => (
            <View key={entry.id} style={styles.rowBetween}>
              <Text style={styles.questTitle} numberOfLines={1}>{entry.name}</Text>
              <View style={{ flexDirection: "row", alignItems: "center", gap: spacing.sm }}>
                <Caption>{entry.attempts} answered</Caption>
                <Badge tone={entry.verdict === "strong" ? "mint" : entry.verdict === "developing" ? "cyan"
                  : entry.verdict === "needs-work" ? "rose" : "muted"}>
                  {verdictLabels[entry.verdict]}
                </Badge>
              </View>
            </View>
          ))}
        </Card>
      ) : null}

      {/* Daily challenge: real quest state, one claim per period. */}
      {data.weeklyChallenge || data.quests.length > 0 ? (
        <Card style={{ gap: spacing.md }}>
          <SectionHeader
            title="Challenges"
            subtitle={`${questsDone} of ${data.quests.length} daily complete · rewards land as XP`}
            action={<Button label="All" variant="ghost" onPress={() => router.push("/quests")} />}
          />
          {data.weeklyChallenge ? (
            <View style={{ gap: 6, marginTop: spacing.xs }}>
              <View style={styles.rowBetween}>
                <Badge tone="cyan">Weekly challenge</Badge>
                <Text style={styles.questXp}>+{data.weeklyChallenge.xpReward} XP</Text>
              </View>
              <Text style={styles.questTitle} numberOfLines={2}>{data.weeklyChallenge.title}</Text>
              <ProgressBar
                percent={(data.weeklyChallenge.progress / Math.max(1, data.weeklyChallenge.target)) * 100}
                tone="mint"
              />
              <Caption>{data.weeklyChallenge.progress} / {data.weeklyChallenge.target} this week</Caption>
            </View>
          ) : null}
          {data.quests.slice(0, 3).map((quest) => {
            const pct = (quest.progress / Math.max(1, quest.target)) * 100;
            return (
              <View key={quest.id} style={{ gap: 6 }}>
                <View style={styles.rowBetween}>
                  <Text style={styles.questTitle} numberOfLines={2}>{quest.title}</Text>
                  <Text style={styles.questXp}>+{quest.xpReward} XP</Text>
                </View>
                <ProgressBar percent={pct} tone={quest.completed || quest.claimed ? "mint" : "violet"} />
                <View style={styles.rowBetween}>
                  <Caption>{quest.progress} / {quest.target}</Caption>
                  {quest.claimed ? (
                    <Badge tone="muted">Claimed</Badge>
                  ) : quest.completed ? (
                    <Button label="Claim reward" variant="secondary" onPress={() => claimQuest(quest)} />
                  ) : (
                    <Caption>In progress</Caption>
                  )}
                </View>
              </View>
            );
          })}
          {claimMessage ? <Callout tone="mint">{claimMessage}</Callout> : null}
        </Card>
      ) : null}

      {recommendation && !inProgress ? (
        <Card tone="violet" style={{ gap: spacing.sm }}>
          <Badge>Recommended next</Badge>
          <Text style={styles.cardTitle}>{recommendation.categoryName}</Text>
          <Body muted>{recommendation.reason}</Body>
          <Button
            label={`Practice ${recommendation.suggestedCount} questions`}
            variant="secondary"
            onPress={() => router.push({ pathname: "/practice", params: { category: recommendation.categoryId } })}
          />
        </Card>
      ) : null}

      {/* Recent sessions, plus the milestone worth celebrating. */}
      <Card style={{ gap: spacing.md }}>
        <SectionHeader
          title="Recent sessions"
          subtitle="Scores are stored per session"
          action={<Button label="Analytics" variant="ghost" onPress={() => router.push("/analytics")} />}
        />
        {data.recentSessions.length === 0 ? (
          <EmptyState
            title="No sessions yet"
            message="Your first five questions take about three minutes. Every answer becomes part of your progress and readiness score."
            action={<Button label="Start your first session" onPress={startPractice} loading={starting} />}
          />
        ) : (
          data.recentSessions.slice(0, 4).map((session) => (
            <View key={session.id} style={styles.rowBetween}>
              <View style={{ flex: 1, gap: 2 }}>
                <Text style={styles.questTitle} numberOfLines={1}>
                  {sessionTypeLabels[session.sessionType] ?? session.sessionType} · {session.categoryName}
                </Text>
                <Caption>
                  {session.correctCount}/{session.questionCount} correct · {formatDuration(session.durationSeconds)} · {relativeTime(session.completedAt)}
                </Caption>
              </View>
              <Text style={styles.score}>{session.score === null ? "—" : `${Math.round(session.score)}%`}</Text>
            </View>
          ))
        )}

        {bests.bestScore !== null || bests.longestStreak ? (
          <View style={{ gap: spacing.sm, marginTop: spacing.xs }}>
            <Caption>PERSONAL BESTS</Caption>
            {bests.bestScore !== null ? (
              <View style={styles.bestRow}>
                <View style={[styles.bestIcon, { backgroundColor: "rgba(255,180,84,0.14)", borderColor: "rgba(255,180,84,0.34)" }]}>
                  <Ionicons name="trophy-outline" size={15} color={colors.amber} />
                </View>
                <Body>Best recent session {Math.round(bests.bestScore)}%{bests.bestScoreCategory ? ` · ${bests.bestScoreCategory}` : ""}</Body>
              </View>
            ) : null}
            {bests.longestStreak ? (
              <View style={styles.bestRow}>
                <View style={[styles.bestIcon, { backgroundColor: "rgba(56,224,192,0.14)", borderColor: "rgba(56,224,192,0.34)" }]}>
                  <Ionicons name="flame-outline" size={15} color={colors.mint} />
                </View>
                <Body>Longest streak {bests.longestStreak} days</Body>
              </View>
            ) : null}
            {bests.improving === true ? (
              <Caption>Your recent answers are trending up against your earlier sessions.</Caption>
            ) : bests.improving === false ? (
              <Caption>Recent accuracy is below your earlier average — a repeat of your weakest set usually fixes it.</Caption>
            ) : null}
          </View>
        ) : null}
      </Card>

      {totalAttempts === 0 ? null : (
        <Card style={{ gap: spacing.md }}>
          <SectionHeader title="Progress" subtitle="Answers over the last two weeks" />
          <TrendBars data={data.trend.map((point) => ({ label: point.label, value: point.attempts }))} />
          <View style={{ gap: 2 }}>
            <KeyValue label="Sessions completed" value={String(totals.sessionsCompleted)} />
            <KeyValue label="Questions answered" value={String(totals.questionsAnswered)} />
            <KeyValue label="Best streak" value={`${totals.bestStreak} days`} />
            <KeyValue label="Coverage" value={`${Math.round(readiness.components.coverage * 100)}% of categories`} />
          </View>
        </Card>
      )}

      <Card style={{ gap: spacing.md }}>
        <SectionHeader
          title="Leaderboard"
          subtitle="This week · valid XP only"
          action={<Button label="Full board" variant="ghost" onPress={() => router.push("/(tabs)/leaderboard")} />}
        />
        {leaderboard.entries.length === 0 ? (
          <Caption>No public entries yet this week. Finish a session to appear here.</Caption>
        ) : (
          leaderboard.entries.slice(0, 3).map((entry) => (
            <View key={`${entry.rank}-${entry.displayName}`} style={styles.rowBetween}>
              <Text style={styles.questTitle} numberOfLines={1}>#{entry.rank} {entry.displayName}{entry.isYou ? " (you)" : ""}</Text>
              <Text style={styles.questXp}>{entry.xp} XP</Text>
            </View>
          ))
        )}
        {leaderboard.you ? <Caption>Your rank this week: #{leaderboard.you.rank} · {leaderboard.you.xp} XP</Caption> : null}
        {leaderboard.visibility === "private" ? (
          <Caption>Your profile is private, so you are not listed. Change that in Profile and settings.</Caption>
        ) : null}
      </Card>

      {data.recentAchievements.length > 0 ? (
        <Card style={{ gap: spacing.md }}>
          <SectionHeader
            title="Recent achievements"
            action={<Button label="All" variant="ghost" onPress={() => router.push("/achievements")} />}
          />
          {data.recentAchievements.slice(0, 3).map((achievement) => (
            <View key={achievement.slug} style={{ gap: 2 }}>
              <Text style={styles.questTitle}>{achievement.name}</Text>
              <Caption>{achievement.description} · unlocked {relativeTime(achievement.unlockedAt)}</Caption>
            </View>
          ))}
        </Card>
      ) : null}

      {data.announcements.length > 0 ? (
        <Card style={{ gap: spacing.md }}>
          <SectionHeader title="Announcements" />
          {data.announcements.map((announcement) => (
            <View key={announcement.title} style={{ gap: 2 }}>
              <Text style={styles.questTitle}>{announcement.title}</Text>
              <Caption>{announcement.body}</Caption>
              <Caption>{relativeTime(announcement.publishedAt)}</Caption>
            </View>
          ))}
        </Card>
      ) : null}

      {data.premium ? <Badge tone="amber">Arena Pro · ad-free</Badge> : null}
      <Caption numberOfLines={1}>{user?.email}</Caption>
    </Screen>
  );
}

function StatCell({ icon, label, value, tint }: { icon: string; label: string; value: string; tint: string }) {
  return (
    <View style={styles.statCell}>
      <View style={styles.statLabelRow}>
        <Ionicons name={icon as never} size={11} color={colors.faint} />
        <Text style={styles.statLabel}>{label}</Text>
      </View>
      <Text style={[styles.statValue, { color: tint }]} numberOfLines={1}>{value}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  hero: {
    borderRadius: radius.xl,
    borderWidth: 1,
    borderColor: "rgba(139,92,246,0.45)",
    backgroundColor: colors.panel,
    padding: spacing.lg,
    gap: spacing.md,
    overflow: "hidden",
  },
  glow: { position: "absolute", borderRadius: 999 },
  glowViolet: { width: 220, height: 220, top: -120, right: -70, backgroundColor: "rgba(139,92,246,0.28)" },
  glowMint: { width: 170, height: 170, bottom: -110, left: -50, backgroundColor: "rgba(56,224,192,0.12)" },
  heroTop: { flexDirection: "row", alignItems: "flex-start", gap: spacing.md },
  eyebrow: { color: colors.violet3, fontSize: font.tiny, fontWeight: "700", letterSpacing: 1 },
  streakPill: {
    flexDirection: "row", alignItems: "center", gap: 4,
    paddingHorizontal: 10, paddingVertical: 5, borderRadius: radius.pill,
    backgroundColor: "rgba(255,180,84,0.14)", borderWidth: 1, borderColor: "rgba(255,180,84,0.32)",
  },
  streakText: { color: colors.amber, fontSize: font.small, fontWeight: "800" },
  heroFooter: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.sm },
  linkText: { color: colors.violet3, fontSize: font.small, fontWeight: "700" },
  planRow: { flexDirection: "row", alignItems: "center", gap: spacing.md },
  planIcon: { width: 32, height: 32, borderRadius: radius.sm, borderWidth: 1, alignItems: "center", justifyContent: "center" },
  planTitle: { color: colors.ivory, fontSize: font.body, fontWeight: "700" },
  grid: { flexDirection: "row", flexWrap: "wrap", gap: spacing.md },
  practiceCard: {
    flexGrow: 1,
    borderRadius: radius.lg,
    borderWidth: 1,
    borderColor: colors.line,
    backgroundColor: colors.panel,
    padding: spacing.md,
    gap: spacing.sm,
    minHeight: 116,
  },
  iconWrap: {
    width: 38, height: 38, borderRadius: radius.md, borderWidth: 1,
    alignItems: "center", justifyContent: "center",
  },
  cardTitle: { color: colors.ivory, fontSize: font.body, fontWeight: "700" },
  cardMeta: { color: colors.muted, fontSize: font.tiny, lineHeight: 15 },
  statStrip: {
    flexDirection: "row", flexWrap: "wrap", gap: spacing.sm,
    paddingVertical: spacing.md, paddingHorizontal: spacing.md,
  },
  statCell: { flexGrow: 1, flexBasis: 70, gap: 2 },
  statLabelRow: { flexDirection: "row", alignItems: "center", gap: 4 },
  statLabel: { color: colors.faint, fontSize: 10, textTransform: "uppercase", letterSpacing: 0.5 },
  statValue: { fontSize: 19, fontWeight: "800" },
  rowBetween: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
  levelText: { color: colors.ivory, fontSize: font.heading, fontWeight: "700" },
  levelMeta: { color: colors.muted, fontSize: font.tiny },
  questTitle: { color: colors.ivory, fontSize: font.body, fontWeight: "600", flexShrink: 1 },
  questXp: { color: colors.violet3, fontSize: font.small, fontWeight: "700" },
  score: { color: colors.mint, fontSize: font.heading, fontWeight: "800" },
  bestRow: { flexDirection: "row", alignItems: "center", gap: spacing.md },
  bestIcon: { width: 30, height: 30, borderRadius: radius.sm, borderWidth: 1, alignItems: "center", justifyContent: "center" },
});

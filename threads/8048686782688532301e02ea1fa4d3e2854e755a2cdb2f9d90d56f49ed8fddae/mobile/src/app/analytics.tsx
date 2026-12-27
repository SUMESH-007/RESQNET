import { RefreshControl, StyleSheet, Text, View } from "react-native";
import { HBar, StreakStrip, TrendBars } from "@/components/charts";
import {
  Badge, Body, Callout, Caption, Card, Heading, KeyValue, Loading, ProgressBar, Screen,
  SectionHeader, StatGrid, StatTile,
} from "@/components/ui";
import { formatDuration, percent, relativeTime, titleCase } from "@/lib/format";
import { readinessEntries, verdictLabels } from "@/lib/insights";
import { colors, font, spacing } from "@/lib/theme";
import type { AnalyticsData } from "@/lib/types";
import { useApi } from "@/lib/use-api";

export default function AnalyticsScreen() {
  const { data, loading, refreshing, error, reload } = useApi<AnalyticsData>("/analytics");

  if (loading && !data) return <Screen><Loading label="Crunching your numbers…" /></Screen>;
  if (error && !data) return <Screen><Callout tone="rose">{error}</Callout></Screen>;
  if (!data) return null;

  const { totals, readiness, improvement } = data;
  // Topic-level map from the same deterministic rules Home uses.
  const readinessRows = readinessEntries(data);
  const weakRows = readinessRows.filter((row) => row.verdict === "needs-work");
  const thinRows = readinessRows.filter((row) => row.verdict === "not-enough-data");

  return (
    <Screen refreshControl={<RefreshControl refreshing={refreshing} onRefresh={reload} tintColor={colors.violet2} />}>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 24 }}>Progress analytics</Heading>
        <Body muted>Every figure below is computed from your stored answers and sessions.</Body>
      </View>

      <StatGrid>
        <StatTile label="Questions answered" value={String(totals.questionsAnswered)} />
        <StatTile label="Accuracy" value={percent(totals.accuracy)} tone="cyan" />
        <StatTile label="Sessions completed" value={String(totals.sessionsCompleted)} tone="mint" />
        <StatTile label="Time practised" value={formatDuration(totals.durationSeconds)} tone="amber" />
      </StatGrid>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Readiness indicator" subtitle={readiness.insufficient ? "Not enough data yet" : "Weighted preparation indicator"} />
        {readiness.score === null ? (
          <Callout tone="amber">
            We do not show a readiness number until there is enough real data. {readiness.explanation}
          </Callout>
        ) : (
          <>
            <Text style={styles.bigNumber}>{readiness.score}</Text>
            <ProgressBar percent={readiness.score} />
          </>
        )}
        <View style={{ gap: 4 }}>
          <KeyValue label="Accuracy component" value={percent(readiness.components.accuracy)} />
          <KeyValue label="Coverage" value={percent(readiness.components.coverage * 100)} />
          <KeyValue label="Consistency" value={percent(readiness.components.consistency * 100)} />
          <KeyValue label="Recent form" value={percent(readiness.components.recent)} />
        </View>
        {Object.keys(data.readinessWeights ?? {}).length ? (
          <Caption>
            Weights: {Object.entries(data.readinessWeights).map(([key, value]) => `${titleCase(key)} ${Math.round(value * 100)}%`).join(" · ")}
          </Caption>
        ) : null}
        <Caption>{data.note}</Caption>
      </Card>

      {readinessRows.length ? (
        <Card style={{ gap: spacing.md }}>
          <SectionHeader
            title="Interview readiness map"
            subtitle="Category by category, from your own answers"
          />
          <Caption>
            A category needs at least 5 answered questions before it earns a verdict — anything
            thinner is shown as “Not enough data” instead of a made-up score.
          </Caption>
          {readinessRows.map((row) => (
            <View key={row.id} style={styles.readyRow}>
              <View style={{ flex: 1, gap: 2 }}>
                <Text style={styles.rowTitle}>{row.name}</Text>
                <Caption>
                  {row.untouched
                    ? "Not practised yet"
                    : `${row.attempts} answered · ${row.accuracy === null ? "no accuracy yet" : `${Math.round(row.accuracy)}% accuracy`}`}
                </Caption>
              </View>
              <Badge tone={row.verdict === "strong" ? "mint"
                : row.verdict === "developing" ? "cyan"
                  : row.verdict === "needs-work" ? "rose" : "muted"}>
                {verdictLabels[row.verdict]}
              </Badge>
            </View>
          ))}
          {weakRows.length ? (
            <Callout tone="rose">
              Weakest right now: {weakRows.slice(0, 3).map((row) => row.name).join(", ")}. A short focused
              set there moves your readiness the most.
            </Callout>
          ) : null}
          {thinRows.length ? (
            <Caption>
              {thinRows.length} {thinRows.length === 1 ? "category needs" : "categories need"} more answers
              before they can be judged.
            </Caption>
          ) : null}
        </Card>
      ) : null}

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Activity" subtitle="Answers per day, last 14 days" />
        <TrendBars data={data.trend.map((point) => ({ label: point.label, value: point.attempts }))} />
        <SectionHeader title="Practice days" subtitle="Last 30 days (IST)" />
        <StreakStrip days={data.streakHistory} />
        <KeyValue label="Current streak" value={`${totals.currentStreak} days`} />
        <KeyValue label="Longest streak" value={`${totals.longestStreak} days`} />
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Category accuracy" subtitle={`${totals.categoriesPractised} of ${totals.categoriesAvailable} categories practised`} />
        {data.categories.filter((category) => category.attempts > 0).length === 0
          ? <Caption>No category data yet.</Caption>
          : data.categories
            .filter((category) => category.attempts > 0)
            .map((category) => (
              <HBar
                key={category.id}
                label={`${category.name} (${category.attempts})`}
                value={category.accuracy ?? 0}
                max={100}
                tone={(category.accuracy ?? 0) >= 70 ? "mint" : (category.accuracy ?? 0) >= 45 ? "amber" : "violet"}
              />
            ))}
        {data.strongest ? <KeyValue label="Strongest" value={data.strongest.name} /> : null}
        {data.weakest && data.weakest.id !== data.strongest?.id ? <KeyValue label="Needs work" value={data.weakest.name} /> : null}
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Recent form" subtitle="Accuracy this week against last week" />
        {improvement.insufficient ? (
          <Caption>Not enough recent data to compare weeks yet.</Caption>
        ) : (
          <>
            <KeyValue label="This week" value={percent(improvement.recentAccuracy)} />
            <KeyValue label="Previous week" value={percent(improvement.previousAccuracy)} />
            <KeyValue
              label="Change"
              value={improvement.delta === null ? "—" : `${improvement.delta > 0 ? "+" : ""}${improvement.delta} points`}
            />
            {improvement.delta !== null ? (
              <Badge tone={improvement.delta >= 0 ? "mint" : "rose"}>
                {improvement.delta >= 0 ? "Improving" : "Slipping"}
              </Badge>
            ) : null}
            <Caption>{improvement.recentAttempts} answers this week · {improvement.previousAttempts} the week before</Caption>
          </>
        )}
      </Card>


      <Card style={{ gap: spacing.sm }}>
        <SectionHeader title="XP ledger" subtitle="Most recent valid entries" />
        {data.xpHistory.length === 0 ? <Caption>No XP yet.</Caption> : null}
        {data.xpHistory.map((entry, index) => (
          <View key={`${entry.createdAt}-${index}`} style={styles.rowBetween}>
            <Text style={styles.rowTitle}>{titleCase(entry.eventType)}</Text>
            <Caption>{relativeTime(entry.createdAt)} · +{entry.amount} XP</Caption>
          </View>
        ))}
        <Caption>Invalidated entries are excluded from every total on this screen.</Caption>
      </Card>
    </Screen>
  );
}

const styles = StyleSheet.create({
  bigNumber: { color: colors.violet3, fontSize: 44, fontWeight: "800" },
  rowBetween: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
  rowTitle: { color: colors.ivory, fontSize: font.small, fontWeight: "600" },
  readyRow: {
    flexDirection: "row", alignItems: "center", gap: spacing.md,
    paddingVertical: spacing.sm, paddingHorizontal: spacing.sm,
    borderRadius: 12, backgroundColor: colors.panel2, borderWidth: 1, borderColor: colors.line,
  },
});

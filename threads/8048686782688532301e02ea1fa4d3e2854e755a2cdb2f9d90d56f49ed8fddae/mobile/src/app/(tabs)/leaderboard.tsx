import { useState } from "react";
import { useRouter } from "expo-router";
import { RefreshControl, StyleSheet, Text, View } from "react-native";
import {
  Badge, Body, Button, Callout, Caption, Card, EmptyState, ErrorState, Heading, Loading,
  Screen, Segmented, StatGrid, StatTile,
} from "@/components/ui";
import { colors, font, radius, spacing } from "@/lib/theme";
import type { LeaderboardEntry } from "@/lib/types";
import { useApi } from "@/lib/use-api";

interface LeaderboardResponse {
  period: "weekly" | "all";
  entries: LeaderboardEntry[];
  you: { rank: number; xp: number } | null;
  visibility: "public" | "private";
  page: number;
  pageSize: number;
  total: number;
  note: string;
}

export default function LeaderboardScreen() {
  const router = useRouter();
  const [period, setPeriod] = useState<"weekly" | "all">("weekly");
  const [page, setPage] = useState(1);
  const { data, loading, refreshing, error, reload } = useApi<LeaderboardResponse>(`/leaderboard?period=${period}&page=${page}`);

  return (
    <Screen refreshControl={<RefreshControl refreshing={refreshing} onRefresh={reload} tintColor={colors.violet2} />}>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 24 }}>Leaderboard</Heading>
        <Body muted>Ranked by valid XP from the server-side ledger. Only public display names, level, XP and badge counts appear.</Body>
      </View>

      <Segmented
        value={period}
        onChange={(value) => { setPeriod(value); setPage(1); }}
        options={[{ value: "weekly", label: "This week" }, { value: "all", label: "All time" }]}
      />

      {loading && !data ? <Loading label="Loading rankings…" /> : null}
      {error && !data ? <ErrorState message={error} onRetry={reload} /> : null}

      {data ? (
        <>
          <StatGrid>
            <StatTile label="Your rank" value={data.you ? `#${data.you.rank}` : "—"} hint={data.you ? `${data.you.xp} XP` : "Not ranked"} tone="amber" />
            <StatTile label="Players ranked" value={String(data.total)} tone="cyan" />
          </StatGrid>

          {data.visibility === "private" ? (
            <Callout tone="amber">
              Your profile is private, so you are not listed and your XP is not shared. You can change this
              in Profile and settings.
            </Callout>
          ) : null}

          {data.entries.length === 0 ? (
            <EmptyState
              title="No entries yet"
              message="Nobody has earned XP in this period. Complete a session to appear here once your profile is public."
              action={<Button label="Go to practice" variant="secondary" onPress={() => router.push("/(tabs)/practice")} />}
            />
          ) : (
            <>
              {/* Podium: the top three get a distinct treatment instead of the
                  same row as everyone else, so the board reads at a glance. */}
              <View style={styles.podium}>
                {data.entries.slice(0, 3).map((entry, position) => (
                  <View
                    key={`podium-${data.period}-${entry.rank}-${entry.displayName}`}
                    style={[
                      styles.podiumCard,
                      entry.isYou && styles.youRow,
                      { flexGrow: position === 0 ? 1.2 : 1 },
                    ]}
                  >
                    <Text style={[styles.podiumRank, entry.rank === 1 && { color: colors.amber }]}>
                      {entry.rank === 1 ? "1st" : entry.rank === 2 ? "2nd" : "3rd"}
                    </Text>
                    <Text style={styles.podiumName} numberOfLines={1}>
                      {entry.displayName}{entry.isYou ? " · you" : ""}
                    </Text>
                    <Text style={styles.podiumXp}>{entry.xp} XP</Text>
                    <Caption numberOfLines={1}>Lv {entry.level} · {entry.achievements} badges</Caption>
                    {entry.isYou ? <Badge tone="violet">You</Badge> : null}
                  </View>
                ))}
              </View>

              <Card style={{ gap: spacing.sm }}>
                {data.entries.slice(3).length === 0 ? (
                  <Caption>No other players on this board yet — you are the whole top three so far.</Caption>
                ) : null}
                {data.entries.slice(3).map((entry) => (
                  <View key={`${data.period}-${entry.rank}-${entry.displayName}`} style={[styles.row, entry.isYou && styles.youRow]}>
                    <Text style={[styles.rank, entry.rank <= 3 && { color: colors.amber }]}>#{entry.rank}</Text>
                    <View style={{ flex: 1, gap: 2 }}>
                      <Text style={styles.name}>{entry.displayName}{entry.isYou ? " · you" : ""}</Text>
                      <Caption>Level {entry.level} · {entry.achievements} badges</Caption>
                    </View>
                    <Text style={styles.xp}>{entry.xp} XP</Text>
                  </View>
                ))}
              </Card>

              {data.total === 1 ? (
                <Callout tone="cyan">
                  You are the only public entry this period. Ranks reset every week, so a second player
                  is all it takes to make this board competitive — keep practising in the meantime.
                </Callout>
              ) : null}
            </>
          )}

          <View style={styles.pager}>
            <Button label="Previous" variant="ghost" disabled={page <= 1} onPress={() => setPage((value) => Math.max(1, value - 1))} />
            <Caption>Page {page} of {Math.max(1, Math.ceil(data.total / data.pageSize))}</Caption>
            <Button
              label="Next"
              variant="ghost"
              disabled={page * data.pageSize >= data.total}
              onPress={() => setPage((value) => value + 1)}
            />
          </View>

          <Caption>{data.note}</Caption>
          {/* Honest limitation: the API computes ranks from the XP ledger on every
              request and stores no rank history, so there is no real movement to show. */}
          <Badge tone="muted">No rank history is stored, so no trend arrows are shown</Badge>
        </>
      ) : null}

      <Badge tone="muted">Email addresses and account ids are never shown</Badge>

    </Screen>
  );
}

const styles = StyleSheet.create({
  podium: { flexDirection: "row", alignItems: "stretch", gap: spacing.sm },
  podiumCard: {
    flex: 1, gap: 3, padding: spacing.md, borderRadius: radius.lg,
    backgroundColor: colors.panel2, borderWidth: 1, borderColor: colors.line,
    alignItems: "flex-start",
  },
  podiumRank: { color: colors.violet3, fontSize: 22, fontWeight: "800" },
  podiumName: { color: colors.ivory, fontSize: font.small, fontWeight: "700", alignSelf: "stretch" },
  podiumXp: { color: colors.mint, fontSize: font.small, fontWeight: "800" },
  row: {
    flexDirection: "row", alignItems: "center", gap: spacing.md, paddingVertical: spacing.sm,
    paddingHorizontal: spacing.sm, borderRadius: 12,
  },
  youRow: { backgroundColor: "rgba(139,92,246,0.12)", borderWidth: 1, borderColor: "rgba(139,92,246,0.35)" },
  rank: { color: colors.muted, fontSize: font.body, fontWeight: "800", width: 44 },
  name: { color: colors.ivory, fontSize: font.body, fontWeight: "600" },
  xp: { color: colors.violet3, fontSize: font.body, fontWeight: "700" },
  pager: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
});

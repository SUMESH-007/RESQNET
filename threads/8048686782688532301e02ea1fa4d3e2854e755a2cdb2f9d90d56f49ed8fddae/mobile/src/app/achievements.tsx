import { RefreshControl, StyleSheet, Text, View } from "react-native";
import {
  Badge, Body, Callout, Caption, Card, Heading, Loading, ProgressBar, Screen, SectionHeader, StatGrid, StatTile,
} from "@/components/ui";
import { colors, font, spacing } from "@/lib/theme";
import type { AchievementItem } from "@/lib/types";
import { useApi } from "@/lib/use-api";
import { formatDate } from "@/lib/format";

export default function AchievementsScreen() {
  const { data, loading, refreshing, error, reload } = useApi<{ achievements: AchievementItem[]; unlockedCount: number }>("/achievements");

  if (loading && !data) return <Screen><Loading label="Loading achievements…" /></Screen>;
  if (error && !data) return <Screen><Callout tone="rose">{error}</Callout></Screen>;

  const achievements = data?.achievements ?? [];
  const unlocked = achievements.filter((item) => item.unlockedAt);

  return (
    <Screen refreshControl={<RefreshControl refreshing={refreshing} onRefresh={reload} tintColor={colors.violet2} />}>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 24 }}>Achievements</Heading>
        <Body muted>Unlocked once, backed by stored records — never granted by the client.</Body>
      </View>

      <StatGrid>
        <StatTile label="Unlocked" value={`${data?.unlockedCount ?? 0}`} hint={`of ${achievements.length}`} tone="amber" />
        <StatTile label="XP from badges" value={String(unlocked.reduce((sum, item) => sum + item.xpReward, 0))} tone="mint" />
      </StatGrid>

      <Card style={{ gap: spacing.lg }}>
        <SectionHeader title="All achievements" subtitle="Progress updates as you practise" />
        {achievements.map((achievement) => (
          <View key={achievement.id} style={{ gap: spacing.sm }}>
            <View style={styles.rowBetween}>
              <Text style={styles.title}>{achievement.name}</Text>
              {achievement.unlockedAt ? <Badge tone="mint">Unlocked</Badge> : <Badge tone="muted">Locked</Badge>}
            </View>
            <Caption>{achievement.description}</Caption>
            <ProgressBar percent={(achievement.current / Math.max(1, achievement.target)) * 100} tone={achievement.unlockedAt ? "mint" : "violet"} />
            <View style={styles.rowBetween}>
              <Caption>{achievement.progressLabel}</Caption>
              <Caption>
                {achievement.unlockedAt
                  ? `Unlocked ${formatDate(achievement.unlockedAt)}`
                  : `+${achievement.xpReward} XP when unlocked`}
              </Caption>
            </View>
          </View>
        ))}
      </Card>

    </Screen>
  );
}

const styles = StyleSheet.create({
  rowBetween: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
  title: { color: colors.ivory, fontSize: font.body, fontWeight: "700", flexShrink: 1 },
});

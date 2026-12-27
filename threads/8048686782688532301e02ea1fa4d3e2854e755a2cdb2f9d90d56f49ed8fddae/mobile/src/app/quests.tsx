import { useState } from "react";
import { RefreshControl, StyleSheet, Text, View } from "react-native";
import {
  Badge, Body, Button, Callout, Caption, Card, Heading, Loading, ProgressBar, Screen, SectionHeader,
} from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { colors, font, spacing } from "@/lib/theme";
import type { QuestItem } from "@/lib/types";
import { useApi } from "@/lib/use-api";

interface QuestResponse {
  quests: QuestItem[];
  dailyResets: string;
  weekStart: string;
  note: string;
}

export default function QuestsScreen() {
  const { data, loading, refreshing, error, reload } = useApi<QuestResponse>("/quests");
  const [message, setMessage] = useState("");
  const [claiming, setClaiming] = useState<string | null>(null);

  if (loading && !data) return <Screen><Loading label="Loading quests…" /></Screen>;
  if (error && !data) return <Screen><Callout tone="rose">{error}</Callout></Screen>;

  const daily = (data?.quests ?? []).filter((quest) => quest.type === "daily");
  const weekly = (data?.quests ?? []).filter((quest) => quest.type === "weekly");

  async function claim(quest: QuestItem) {
    setClaiming(quest.id);
    setMessage("");
    try {
      const result = await api.request<{ xpAwarded: number; alreadyClaimed: boolean; newAchievements?: Array<{ name: string }> }>(
        `/quests/${quest.id}/claim`,
        { method: "POST" },
      );
      const unlocked = result.newAchievements?.length ? ` Achievement unlocked: ${result.newAchievements.map((a) => a.name).join(", ")}.` : "";
      setMessage(result.alreadyClaimed
        ? "Already claimed for this period — rewards are granted once."
        : `+${result.xpAwarded} XP added to your ledger.${unlocked}`);
      await reload();
    } catch (err) {
      setMessage(errorMessage(err));
    } finally {
      setClaiming(null);
    }
  }

  return (
    <Screen refreshControl={<RefreshControl refreshing={refreshing} onRefresh={reload} tintColor={colors.violet2} />}>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 24 }}>Quests and challenges</Heading>
        <Body muted>{data?.note}</Body>
      </View>

      {message ? <Callout tone="mint">{message}</Callout> : null}

      {[{ label: "Daily quests", items: daily, hint: `Resets ${data?.dailyResets ?? "tomorrow"}` },
        { label: "Weekly challenge", items: weekly, hint: `Week of ${data?.weekStart ?? "this week"}` }].map((group) => (
        <Card key={group.label} style={{ gap: spacing.md }}>
          <SectionHeader title={group.label} subtitle={group.hint} />
          {group.items.length === 0 ? <Caption>Nothing active in this period.</Caption> : null}
          {group.items.map((quest) => (
            <View key={quest.id} style={{ gap: spacing.sm }}>
              <View style={styles.rowBetween}>
                <Text style={styles.title}>{quest.title}</Text>
                <Text style={styles.xp}>+{quest.xpReward} XP</Text>
              </View>
              {quest.description ? <Caption>{quest.description}</Caption> : null}
              <ProgressBar percent={(quest.progress / Math.max(1, quest.target)) * 100} tone={quest.completed ? "mint" : "violet"} />
              <View style={styles.rowBetween}>
                <Caption>{quest.progress} / {quest.target} · {quest.period}</Caption>
                {quest.claimed
                  ? <Badge tone="muted">Claimed</Badge>
                  : (
                    <Button
                      label={quest.completed ? "Claim reward" : "In progress"}
                      variant={quest.completed ? "secondary" : "ghost"}
                      disabled={!quest.completed}
                      loading={claiming === quest.id}
                      onPress={() => claim(quest)}
                    />
                  )}
              </View>
            </View>
          ))}
        </Card>
      ))}

      <Caption>
        Quest progress is calculated from your stored answers and completed sessions. Claiming a reward
        twice is impossible: the server records the claim against the period.
      </Caption>
    </Screen>
  );
}

const styles = StyleSheet.create({
  rowBetween: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: spacing.md },
  title: { color: colors.ivory, fontSize: font.body, fontWeight: "600", flexShrink: 1 },
  xp: { color: colors.violet3, fontSize: font.small, fontWeight: "700" },
});

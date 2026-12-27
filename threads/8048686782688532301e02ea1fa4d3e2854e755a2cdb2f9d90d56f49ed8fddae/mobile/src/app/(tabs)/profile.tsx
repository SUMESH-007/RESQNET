import { Alert, RefreshControl, StyleSheet, Text, View } from "react-native";
import { useRouter } from "expo-router";
import {
  Badge, Body, Button, Callout, Caption, Card, Divider, ErrorState, Heading, KeyValue,
  Loading, ProgressBar, Screen, SectionHeader, StatGrid, StatTile,
} from "@/components/ui";
import { useAuth } from "@/lib/auth";
import { formatDate, initials } from "@/lib/format";
import { colors, font, spacing } from "@/lib/theme";
import type { Profile } from "@/lib/types";
import { useApi } from "@/lib/use-api";

export default function ProfileScreen() {
  const router = useRouter();
  const { user, premium, signOut, reload } = useAuth();
  const { data, loading, refreshing, error, reload: reloadProfile } = useApi<{ profile: Profile }>("/profile");

  if (loading && !data) return <Screen><Loading label="Loading your profile…" /></Screen>;
  if (error && !data) return <Screen><ErrorState message={error} onRetry={reloadProfile} /></Screen>;

  const profile = data?.profile;

  function confirmSignOut() {
    Alert.alert("Sign out?", "Your session token is removed from this device and revoked on the server.", [
      { text: "Cancel", style: "cancel" },
      {
        text: "Sign out",
        style: "destructive",
        onPress: async () => {
          await signOut();
          router.replace("/login");
        },
      },
    ]);
  }

  return (
    <Screen refreshControl={
      <RefreshControl
        refreshing={refreshing}
        tintColor={colors.violet2}
        onRefresh={() => { void reloadProfile(); void reload(); }}
      />
    }>
      <Card tone="violet" style={{ gap: spacing.md }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: spacing.md }}>
          <View style={styles.avatar}>
            <Text style={styles.avatarText}>{initials(profile?.displayName ?? user?.displayName ?? "IA")}</Text>
          </View>
          <View style={{ flex: 1, gap: 2 }}>
            <Heading>{profile?.displayName ?? user?.displayName ?? "Student"}</Heading>
            <Caption>{profile?.email ?? user?.email}</Caption>
            <View style={{ flexDirection: "row", gap: spacing.sm, marginTop: 4 }}>
              {premium ? <Badge tone="amber">Arena Pro</Badge> : <Badge tone="muted">Free plan</Badge>}
              {profile?.emailVerified ? <Badge tone="mint">Email verified</Badge> : <Badge tone="rose">Email unverified</Badge>}
              {profile?.role === "admin" ? <Badge tone="cyan">Admin</Badge> : null}
            </View>
          </View>
        </View>

        {profile ? (
          <View style={{ gap: spacing.sm }}>
            <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
              <Text style={styles.levelLabel}>Level {profile.level}</Text>
              <Text style={styles.levelMeta}>{profile.levelProgress.into} / {profile.levelProgress.needed} XP</Text>
            </View>
            <ProgressBar percent={profile.levelProgress.percent} />
          </View>
        ) : null}

        <StatGrid>
          <StatTile label="Total XP" value={String(profile?.xp ?? 0)} />
          <StatTile label="Streak" value={`${profile?.streak.current ?? 0}d`} hint={`Best ${profile?.streak.longest ?? 0}d`} tone="mint" />
        </StatGrid>
      </Card>

      {!profile?.emailVerified ? (
        <Callout tone="amber">
          Your email is not verified. Email delivery is not configured in this build, so a verification
          link cannot be sent yet — your account and results work normally either way.
        </Callout>
      ) : null}

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Progress" subtitle="Everything is computed from your saved records" />
        <Button label="Progress analytics" variant="secondary" onPress={() => router.push("/analytics")} fullWidth />
        <Button label="Quests and challenges" variant="secondary" onPress={() => router.push("/quests")} fullWidth />
        <Button label="Achievements" variant="secondary" onPress={() => router.push("/achievements")} fullWidth />
        <Button label="Question library" variant="secondary" onPress={() => router.push("/(tabs)/practice")} fullWidth />
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Account" />
        <KeyValue label="Member since" value={formatDate(profile?.createdAt)} />
        <KeyValue label="Leaderboard" value={profile?.leaderboardVisibility === "private" ? "Private" : "Public"} />
        <KeyValue label="Target role" value={profile?.targetRole ?? "Not set"} />
        <KeyValue label="Preparation goal" value={profile?.preparationGoal ?? "Not set"} />
        <KeyValue label="Preferred categories" value={profile?.preferredCategories?.length ? profile.preferredCategories.join(", ") : "Not set"} />
        <Divider />
        <Button label="Profile and settings" variant="secondary" onPress={() => router.push("/settings")} fullWidth />
        <Button label="Arena Pro" variant="secondary" onPress={() => router.push("/subscribe")} fullWidth />
        <Button label="Help and support" variant="secondary" onPress={() => router.push("/support")} fullWidth />
        <Button label="Privacy" variant="ghost" onPress={() => router.push("/privacy")} fullWidth />
      </Card>

      {profile?.subscription?.status && profile.subscription.plan_id === "pro" ? (
        <Card style={{ gap: spacing.sm }}>
          <SectionHeader title="Subscription" subtitle={profile.subscription.name ?? "Arena Pro"} />
          <KeyValue label="Status" value={profile.subscription.status} />
          <KeyValue label="Renews" value={formatDate(profile.subscription.current_period_end)} />
        </Card>
      ) : null}

      <Button label="Sign out" variant="danger" onPress={confirmSignOut} fullWidth />
      <Caption>
        Signing out revokes the session on the server and deletes the token from this device's keystore.
      </Caption>
    </Screen>
  );
}

const styles = StyleSheet.create({
  avatar: {
    width: 56, height: 56, borderRadius: 28, backgroundColor: colors.panel3,
    alignItems: "center", justifyContent: "center", borderWidth: 1, borderColor: colors.lineBright,
  },
  avatarText: { color: colors.violet3, fontSize: 20, fontWeight: "800" },
  levelLabel: { color: colors.ivory, fontSize: font.heading, fontWeight: "700" },
  levelMeta: { color: colors.muted, fontSize: font.small },
});

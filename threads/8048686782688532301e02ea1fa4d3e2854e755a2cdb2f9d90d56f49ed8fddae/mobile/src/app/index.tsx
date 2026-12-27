import { Redirect, useRouter } from "expo-router";
import { ActivityIndicator, StyleSheet, Text, View } from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";
import { Body, Button, Card, Caption, Title } from "@/components/ui";
import { useAuth } from "@/lib/auth";
import { colors, font, spacing } from "@/lib/theme";

/**
 * Welcome screen. Shown only to signed-out users; a restored session goes
 * straight to the tabs, and an account that has not finished onboarding is sent
 * there first.
 */
export default function WelcomeScreen() {
  const { user, restoring } = useAuth();
  const router = useRouter();

  if (restoring) {
    return (
      <View style={styles.centered}>
        <ActivityIndicator color={colors.violet2} />
        <Text style={styles.loadingText}>Restoring your session…</Text>
      </View>
    );
  }

  if (user) {
    return <Redirect href={user.onboardingCompleted ? "/(tabs)" : "/onboarding"} />;
  }

  return (
    <SafeAreaView style={styles.screen}>
      <View style={styles.content}>
        <View style={styles.brandBlock}>
          <Text style={styles.eyebrow}>Interview Arena</Text>
          <Title>Practise interviews. Track real readiness.</Title>
          <Body muted>
            Nine categories of original practice questions, mock interviews, aptitude and
            communication drills — scored on the server, saved to your account, with XP,
            streaks and quests that reflect what you actually did.
          </Body>
        </View>

        <Card tone="violet" style={{ gap: spacing.sm }}>
          <Text style={styles.cardTitle}>Honest by design</Text>
          <Body muted>
            Automated feedback is a study aid, not a professional or AI-certified evaluation.
            Answers, explanations and sample answers are revealed only after you submit.
          </Body>
        </Card>

        <View style={styles.actions}>
          <Button label="Create a free account" onPress={() => router.push("/signup")} fullWidth />
          <Button label="I already have an account" variant="secondary" onPress={() => router.push("/login")} fullWidth />
          <Caption style={{ textAlign: "center" }}>
            Create a free account to start. Arena Pro unlocks every practice screen;
billing runs through Google Play and you can cancel any time.
          </Caption>
        </View>
      </View>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.night },
  centered: { flex: 1, alignItems: "center", justifyContent: "center", backgroundColor: colors.night, gap: spacing.md },
  loadingText: { color: colors.muted, fontSize: font.small },
  content: { flex: 1, padding: spacing.lg, gap: spacing.lg, justifyContent: "center" },
  brandBlock: { gap: spacing.sm },
  eyebrow: { color: colors.violet2, fontSize: font.small, fontWeight: "700", letterSpacing: 1.4, textTransform: "uppercase" },
  cardTitle: { color: colors.ivory, fontSize: font.heading, fontWeight: "700" },
  actions: { gap: spacing.md, marginTop: spacing.md },
});

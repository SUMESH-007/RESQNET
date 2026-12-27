import { useEffect, useState } from "react";
import { KeyboardAvoidingView, Platform, ScrollView, StyleSheet, Text, View } from "react-native";
import { Redirect, useRouter } from "expo-router";
import { SafeAreaView } from "react-native-safe-area-context";
import { Body, Button, Callout, Caption, Card, Chip, Input, ProgressBar, Title } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Category } from "@/lib/types";
import { colors, font, spacing } from "@/lib/theme";

const EDUCATION = ["School", "Undergraduate", "Postgraduate", "Bootcamp / self-taught"];
const EXPERIENCE = ["No experience", "0–1 years", "1–3 years", "3+ years"];
const GOALS = ["First internship", "Campus placement", "Switch companies", "Interview practice"];

/**
 * Onboarding is required once (the server records `onboarding_completed`). It is
 * three short steps with a skip, because a long form at signup loses users.
 */
export default function OnboardingScreen() {
  const { user, restoring, reload } = useAuth();
  const router = useRouter();
  const [step, setStep] = useState(0);
  const [displayName, setDisplayName] = useState(user?.displayName ?? "");
  const [educationLevel, setEducation] = useState("");
  const [targetRole, setTargetRole] = useState("");
  const [experienceLevel, setExperience] = useState("");
  const [preparationGoal, setGoal] = useState("");
  const [categories, setCategories] = useState<Category[]>([]);
  const [selected, setSelected] = useState<string[]>([]);
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    api.request<{ categories: Category[] }>("/categories")
      .then((result) => setCategories(result.categories))
      .catch(() => setCategories([]));
  }, []);

  if (restoring) {
    return (
      <SafeAreaView style={styles.screen}>
        <View style={styles.centered}><Caption>Loading…</Caption></View>
      </SafeAreaView>
    );
  }
  if (!user) return <Redirect href="/login" />;
  if (user.onboardingCompleted && step === 0) return <Redirect href="/(tabs)" />;

  async function finish(skipped: boolean) {
    setSaving(true);
    setError("");
    try {
      await api.request("/profile/onboarding", {
        method: "POST",
        body: {
          ...(skipped ? { skipped: true } : {
            displayName: displayName.trim() || undefined,
            educationLevel: educationLevel || undefined,
            targetRole: targetRole.trim() || undefined,
            experienceLevel: experienceLevel || undefined,
            preparationGoal: preparationGoal || undefined,
            preferredCategories: selected,
          }),
        },
      });
      await reload();
      router.replace("/(tabs)");
    } catch (err) {
      setError(errorMessage(err));
      setSaving(false);
    }
  }

  function toggle(slug: string) {
    setSelected((current) => current.includes(slug)
      ? current.filter((item) => item !== slug)
      : [...current, slug].slice(0, 5));
  }

  return (
    <SafeAreaView style={styles.screen}>
      <KeyboardAvoidingView behavior={Platform.OS === "ios" ? "padding" : undefined} style={{ flex: 1 }}>
        <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
          <View style={{ gap: spacing.sm }}>
            <Caption>Step {step + 1} of 3</Caption>
            <ProgressBar percent={((step + 1) / 3) * 100} />
            <Title>{step === 0 ? "Let's set up your arena" : step === 1 ? "Where are you now?" : "What should we focus on?"}</Title>
            <Body muted>
              {step === 0
                ? "Your name appears on the leaderboard if your profile is public. You can change all of this later."
                : step === 1
                  ? "This tailors the questions and mock interviews we suggest. Nothing here is shared publicly."
                  : "Pick up to five categories. You can practise anything at any time."}
            </Body>
          </View>

          {error ? <Callout tone="rose">{error}</Callout> : null}

          <Card style={{ gap: spacing.lg }}>
            {step === 0 ? (
              <Input
                label="Display name"
                value={displayName}
                onChangeText={setDisplayName}
                autoCapitalize="words"
                maxLength={40}
                placeholder="How should we address you?"
              />
            ) : null}

            {step === 1 ? (
              <>
                <Text style={styles.groupLabel}>Education</Text>
                <View style={styles.chipRow}>
                  {EDUCATION.map((option) => (
                    <Chip key={option} label={option} active={educationLevel === option} onPress={() => setEducation(option)} />
                  ))}
                </View>
                <Input label="Target role" value={targetRole} onChangeText={setTargetRole} placeholder="Frontend developer" />
                <Text style={styles.groupLabel}>Experience</Text>
                <View style={styles.chipRow}>
                  {EXPERIENCE.map((option) => (
                    <Chip key={option} label={option} active={experienceLevel === option} onPress={() => setExperience(option)} />
                  ))}
                </View>
                <Text style={styles.groupLabel}>Goal</Text>
                <View style={styles.chipRow}>
                  {GOALS.map((option) => (
                    <Chip key={option} label={option} active={preparationGoal === option} onPress={() => setGoal(option)} />
                  ))}
                </View>
              </>
            ) : null}

            {step === 2 ? (
              <>
                <View style={styles.chipRow}>
                  {categories.map((category) => (
                    <Chip
                      key={category.id}
                      label={category.name}
                      active={selected.includes(category.slug)}
                      onPress={() => toggle(category.slug)}
                    />
                  ))}
                </View>
                {categories.length === 0 ? <Caption>Categories could not be loaded. You can pick them later in settings.</Caption> : null}
              </>
            ) : null}
          </Card>

          <View style={{ gap: spacing.md }}>
            {step < 2 ? (
              <Button label="Continue" onPress={() => setStep((value) => value + 1)} fullWidth disabled={step === 0 && displayName.trim().length < 2} />
            ) : (
              <Button label="Start practising" onPress={() => finish(false)} loading={saving} fullWidth />
            )}
            <View style={styles.footerRow}>
              {step > 0 ? <Button label="Back" variant="ghost" onPress={() => setStep((value) => value - 1)} /> : null}
              <Button label="Skip for now" variant="ghost" onPress={() => finish(true)} disabled={saving} />
            </View>
          </View>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.night },
  centered: { flex: 1, alignItems: "center", justifyContent: "center" },
  content: { padding: spacing.lg, gap: spacing.lg, paddingBottom: spacing.xxl },
  groupLabel: { color: colors.muted, fontSize: font.small, fontWeight: "600" },
  chipRow: { flexDirection: "row", flexWrap: "wrap", gap: spacing.sm },
  footerRow: { flexDirection: "row", justifyContent: "space-between", gap: spacing.md },
});

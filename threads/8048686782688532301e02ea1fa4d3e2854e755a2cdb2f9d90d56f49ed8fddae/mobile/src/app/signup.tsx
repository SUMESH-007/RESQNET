import { useState } from "react";
import { Image, KeyboardAvoidingView, Platform, ScrollView, StyleSheet, Text, View } from "react-native";
import { Link, Redirect, useRouter } from "expo-router";
import { SafeAreaView } from "react-native-safe-area-context";
import { Body, Button, Callout, Caption, Card, Input, Title } from "@/components/ui";
import { GoogleSignInButton, OrDivider } from "@/components/google-signin-button";
import { ApiError, api } from "@/lib/api";
import { errorMessage, useAuth } from "@/lib/auth";
import { googleAvailability, googleUnavailableNote, isGoogleCancellation } from "@/lib/google-auth";
import { colors, font, spacing } from "@/lib/theme";

export default function SignupScreen() {
  const { user, signUp, signInWithGoogle } = useAuth();
  const router = useRouter();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [error, setError] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(false);
  const [googleLoading, setGoogleLoading] = useState(false);
  const [devToken, setDevToken] = useState<string | null>(null);

  if (user) return <Redirect href={user.onboardingCompleted ? "/(tabs)" : "/onboarding"} />;

  const google = googleAvailability();
  const googleNote = googleUnavailableNote(google);

  async function continueWithGoogle() {
    setGoogleLoading(true);
    setError("");
    setFields({});
    try {
      // The Worker creates the account from Google's verified claims, so the app
      // never asks for a password or email confirmation on this path.
      const nextUser = await signInWithGoogle();
      router.replace(nextUser.onboardingCompleted ? "/(tabs)" : "/onboarding");
    } catch (err) {
      if (isGoogleCancellation(err)) return;
      setError(errorMessage(err));
    } finally {
      setGoogleLoading(false);
    }
  }

  async function submit() {
    setLoading(true);
    setError("");
    setFields({});
    try {
      const result = await signUp({ email: email.trim(), password, displayName: displayName.trim() });
      // Development builds have no email delivery configured, so the server
      // returns the verification token and the app can finish verification
      // immediately. Production never returns it.
      if (result.devVerificationToken) {
        try {
          // Authenticated call: the signup response already stored the token pair,
          // and an authenticated request is what keeps the browser-only CSRF Origin
          // rule from blocking a native client.
          await api.request("/auth/verify-email", {
            method: "POST",
            body: { token: result.devVerificationToken },
          });
        } catch { /* verification can be retried later from settings */ }
        setDevToken(result.devVerificationToken);
      }
      router.replace("/onboarding");
    } catch (err) {
      setError(errorMessage(err));
      if (err instanceof ApiError && err.fields) setFields(err.fields);
    } finally {
      setLoading(false);
    }
  }

  return (
    <SafeAreaView style={styles.screen} edges={["left", "right", "bottom"]}>
      <KeyboardAvoidingView behavior={Platform.OS === "ios" ? "padding" : undefined} style={{ flex: 1 }}>
        <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
          <View style={styles.brand}>
            <Image
              source={require("../../assets/images/logo-mark.png")}
              style={styles.brandMark}
              resizeMode="contain"
              accessibilityIgnoresInvertColors
            />
            <Text style={styles.brandName}>Interview Arena</Text>
          </View>
          <Title>Create your account</Title>
          <Body muted>Free account, XP, streaks and analytics. Billing is handled entirely by Google Play — this app never sees your card details.</Body>

          <Card style={{ gap: spacing.lg }}>
            {error ? <Callout tone="rose">{error}</Callout> : null}
            <GoogleSignInButton
              onPress={() => void continueWithGoogle()}
              loading={googleLoading}
              disabled={google !== "ready"}
            />
            {googleNote ? <Caption>{googleNote}</Caption> : null}
            <OrDivider label="or sign up with email" />
            {devToken ? (
              <Callout tone="amber">
                Development build: email delivery is not configured, so the verification token
                was returned by the API and applied automatically.
              </Callout>
            ) : null}
            <Input
              label="Display name"
              value={displayName}
              onChangeText={setDisplayName}
              autoCapitalize="words"
              autoComplete="name"
              maxLength={40}
              placeholder="How should we address you?"
              error={fields.displayName}
              hint="Shown on leaderboards if your profile is public."
            />
            <Input
              label="Email"
              value={email}
              onChangeText={setEmail}
              keyboardType="email-address"
              autoComplete="email"
              placeholder="you@example.com"
              error={fields.email}
            />
            <Input
              label="Password"
              value={password}
              onChangeText={setPassword}
              secureTextEntry
              autoComplete="password"
              placeholder="At least 8 characters"
              error={fields.password}
              hint="Use 8+ characters with at least one letter and one number."
            />
            <Button label="Create account" onPress={submit} loading={loading} disabled={googleLoading} fullWidth />
          </Card>

          <View style={styles.footer}>
            <Caption>Already registered?</Caption>
            <Link href="/login" style={styles.link}>Log in instead</Link>
          </View>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.night },
  content: { padding: spacing.lg, gap: spacing.lg },
  brand: { flexDirection: "row", alignItems: "center", gap: spacing.sm, alignSelf: "center", marginTop: spacing.sm },
  brandMark: { width: 30, height: 30 },
  brandName: { color: colors.ivory, fontSize: font.heading, fontWeight: "700", letterSpacing: 0.4 },
  link: { color: colors.violet2, fontSize: font.small, fontWeight: "600", textAlign: "center" },
  footer: { flexDirection: "row", gap: spacing.xs, justifyContent: "center", alignItems: "center" },
});

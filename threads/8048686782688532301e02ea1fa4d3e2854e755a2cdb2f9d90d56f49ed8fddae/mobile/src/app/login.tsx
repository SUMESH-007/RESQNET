import { useState } from "react";
import { Image, KeyboardAvoidingView, Platform, ScrollView, StyleSheet, Text, View } from "react-native";
import { Link, Redirect, useRouter } from "expo-router";
import { SafeAreaView } from "react-native-safe-area-context";
import { Body, Button, Callout, Caption, Card, Input, Title } from "@/components/ui";
import { GoogleSignInButton, OrDivider } from "@/components/google-signin-button";
import { ApiError } from "@/lib/api";
import { errorMessage, useAuth } from "@/lib/auth";
import { API_BASE_URL } from "@/lib/api";
import { googleAvailability, googleUnavailableNote, isGoogleCancellation } from "@/lib/google-auth";
import { colors, font, spacing } from "@/lib/theme";

export default function LoginScreen() {
  const { user, signIn, signInWithGoogle } = useAuth();
  const router = useRouter();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(false);
  const [googleLoading, setGoogleLoading] = useState(false);

  if (user) return <Redirect href={user.onboardingCompleted ? "/(tabs)" : "/onboarding"} />;

  const google = googleAvailability();
  const googleNote = googleUnavailableNote(google);

  async function continueWithGoogle() {
    setGoogleLoading(true);
    setError("");
    setFields({});
    try {
      const nextUser = await signInWithGoogle();
      router.replace(nextUser.onboardingCompleted ? "/(tabs)" : "/onboarding");
    } catch (err) {
      // Dismissing the account picker is a normal outcome, not an error.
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
      await signIn(email.trim(), password);
      router.replace("/(tabs)");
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
          <Title>Welcome back</Title>
          <Body muted>Continue building your interview readiness.</Body>

          <Card style={{ gap: spacing.lg }}>
            {error ? <Callout tone="rose">{error}</Callout> : null}
            <GoogleSignInButton
              onPress={() => void continueWithGoogle()}
              loading={googleLoading}
              disabled={google !== "ready"}
            />
            {googleNote ? <Caption>{googleNote}</Caption> : null}
            <OrDivider label="or sign in with email" />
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
              placeholder="Your password"
              error={fields.password}
            />
            <Button label="Log in" onPress={submit} loading={loading} disabled={googleLoading} fullWidth />
            <Link href="/forgot-password" style={styles.link}>Forgot your password?</Link>
          </Card>

          <View style={styles.footer}>
            <Caption>New here?</Caption>
            <Link href="/signup" style={styles.link}>Create a free account</Link>
          </View>

          <Caption>
            Connected to {API_BASE_URL}. Your password is sent only to that server, and the
            session token is stored in the Android keystore.
          </Caption>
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

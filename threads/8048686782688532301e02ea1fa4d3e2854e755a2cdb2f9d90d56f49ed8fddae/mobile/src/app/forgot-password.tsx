import { useState } from "react";
import { KeyboardAvoidingView, Platform, ScrollView, StyleSheet } from "react-native";
import { useRouter } from "expo-router";
import { SafeAreaView } from "react-native-safe-area-context";
import { Body, Button, Callout, Caption, Card, Input, Title } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { colors, spacing } from "@/lib/theme";

/**
 * Two-step reset using the same single-use tokens as the web app.
 *
 * In production the token is delivered by email (not configured) and the app only
 * collects the new password. In development the API returns a dev token so the
 * flow can be completed on a device without an email provider.
 */
export default function ForgotPasswordScreen() {
  const router = useRouter();
  const [step, setStep] = useState<"request" | "reset">("request");
  const [email, setEmail] = useState("");
  const [token, setToken] = useState("");
  const [password, setPassword] = useState("");
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  async function request() {
    setLoading(true);
    setError("");
    try {
      const result = await api.request<{ message: string; devResetToken?: string }>("/auth/forgot-password", {
        method: "POST",
        body: { email: email.trim() },
        anonymous: true,
      });
      setMessage(result.message);
      if (result.devResetToken) {
        setToken(result.devResetToken);
        setMessage("Development build: the reset token was returned by the API and filled in for you.");
      }
      setStep("reset");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setLoading(false);
    }
  }

  async function reset() {
    setLoading(true);
    setError("");
    try {
      await api.request("/auth/reset-password", {
        method: "POST",
        body: { token, password },
        anonymous: true,
      });
      router.replace("/login");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setLoading(false);
    }
  }

  return (
    <SafeAreaView style={styles.screen} edges={["left", "right", "bottom"]}>
      <KeyboardAvoidingView behavior={Platform.OS === "ios" ? "padding" : undefined} style={{ flex: 1 }}>
        <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
          <Title>{step === "request" ? "Reset your password" : "Choose a new password"}</Title>
          <Body muted>
            {step === "request"
              ? "Enter the email on your account and we will create a single-use reset link."
              : "Reset links expire after one hour and can be used once. Every other device is signed out."}
          </Body>

          <Card style={{ gap: spacing.lg }}>
            {error ? <Callout tone="rose">{error}</Callout> : null}
            {message ? <Callout tone="mint">{message}</Callout> : null}
            {step === "request" ? (
              <>
                <Input label="Email" value={email} onChangeText={setEmail} keyboardType="email-address" placeholder="you@example.com" />
                <Button label="Create reset link" onPress={request} loading={loading} fullWidth />
              </>
            ) : (
              <>
                <Input label="Reset token" value={token} onChangeText={setToken} placeholder="Paste the token from your email" />
                <Input
                  label="New password"
                  value={password}
                  onChangeText={setPassword}
                  secureTextEntry
                  placeholder="At least 8 characters"
                  hint="Use 8+ characters with at least one letter and one number."
                />
                <Button label="Set new password" onPress={reset} loading={loading} fullWidth />
                <Button label="Start over" variant="ghost" onPress={() => { setStep("request"); setError(""); }} fullWidth />
              </>
            )}
          </Card>

          <Caption>Email delivery is not configured in this build, so no message is actually sent.</Caption>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.night },
  content: { padding: spacing.lg, gap: spacing.lg },
});

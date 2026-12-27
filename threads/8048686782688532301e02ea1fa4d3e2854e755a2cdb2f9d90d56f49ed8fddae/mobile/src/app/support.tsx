import { useState } from "react";
import { KeyboardAvoidingView, Platform, ScrollView, StyleSheet, Text, View } from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";
import { useRouter } from "expo-router";
import { Body, Button, Callout, Caption, Card, Heading, Input, Screen, SectionHeader } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { colors, font, spacing } from "@/lib/theme";

const FAQ = [
  {
    question: "Why did my session score zero XP?",
    answer: "XP is granted by the server for completed sessions with at least one answer. Abandoned or empty sessions award nothing, and a session is only scored once.",
  },
  {
    question: "How is a written answer scored?",
    answer: "Against a rubric of key points, plus length and structure checks. Covered and missing points are shown after you submit. It is a study aid, not a certified evaluation.",
  },
  {
    question: "Does the app run my code?",
    answer: "No. Coding exercises are graded on the reasoning you describe. No code is executed on a server.",
  },
  {
    question: "How do I hide from the leaderboard?",
    answer: "Profile and settings → Leaderboard visibility → Private. Your display name and XP are then excluded from public rankings.",
  },
  {
    question: "Why can I not subscribe?",
    answer: "Payments are not enabled on this deployment. Checkout returns an error and takes no money, and the app cannot grant Pro access by itself.",
  },
];

export default function SupportScreen() {
  const { user } = useAuth();
  const router = useRouter();
  const [email, setEmail] = useState(user?.email ?? "");
  const [subject, setSubject] = useState("");
  const [message, setMessage] = useState("");
  const [state, setState] = useState<"idle" | "sending" | "sent">("idle");
  const [error, setError] = useState("");

  async function submit() {
    setError("");
    setState("sending");
    try {
      await api.request<{ message: string }>("/support", {
        method: "POST",
        body: { email: email.trim(), subject: subject.trim(), message: message.trim() },
      });
      setState("sent");
      setSubject("");
      setMessage("");
    } catch (err) {
      setError(errorMessage(err));
      setState("idle");
    }
  }

  return (
    <SafeAreaView style={styles.screen} edges={["left", "right"]}>
      <KeyboardAvoidingView behavior={Platform.OS === "ios" ? "padding" : undefined} style={{ flex: 1 }}>
        <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
          <View style={{ gap: spacing.xs }}>
            <Heading style={{ fontSize: 24 }}>Help and support</Heading>
            <Body muted>Acceptance-tested behaviour, honest answers to common questions, and a form that reaches a human.</Body>
          </View>

          {state === "sent" ? (
            <Callout tone="mint">
              Your message was recorded. Replies are manual — email delivery is not configured in this build,
              so watch for a response through the address you supplied.
            </Callout>
          ) : null}
          {error ? <Callout tone="rose">{error}</Callout> : null}

          <Card style={{ gap: spacing.lg }}>
            <SectionHeader title="Send a message" subtitle="Stored on the server with your account if you are signed in" />
            <Input label="Email" value={email} onChangeText={setEmail} keyboardType="email-address" placeholder="you@example.com" />
            <Input label="Subject" value={subject} onChangeText={setSubject} maxLength={120} placeholder="Scoring question" />
            <Input
              label="Message"
              value={message}
              onChangeText={setMessage}
              multiline
              maxLength={4000}
              placeholder="Tell us what happened, with the session or question id if you have it."
            />
            <Button
              label="Submit request"
              onPress={submit}
              loading={state === "sending"}
              disabled={!email || subject.trim().length < 3 || message.trim().length < 20}
              fullWidth
            />
            <Caption>The form requires a valid email, a subject of at least 3 characters and a message of at least 20.</Caption>
          </Card>

          <Card style={{ gap: spacing.md }}>
            <SectionHeader title="Common questions" />
            {FAQ.map((item) => (
              <View key={item.question} style={{ gap: 2 }}>
                <Text style={styles.question}>{item.question}</Text>
                <Caption>{item.answer}</Caption>
              </View>
            ))}
          </Card>

          <Card style={{ gap: spacing.sm }}>
            <SectionHeader title="Report a question" subtitle="From inside a session" />
            <Caption>
              Use the report action in the session runner if a question looks wrong. Reports are reviewed in
              the admin console; they never change your score automatically.
            </Caption>
            <Button label="Back to practice" variant="ghost" onPress={() => router.replace("/(tabs)/practice")} fullWidth />
          </Card>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.night },
  content: { padding: spacing.lg, gap: spacing.lg, paddingBottom: spacing.xxl },
  question: { color: colors.ivory, fontSize: font.body, fontWeight: "600" },
});

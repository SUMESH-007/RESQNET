import { useState } from "react";
import { View } from "react-native";
import { Badge, Body, Button, Card, Caption, Chip, Heading, SectionHeader } from "@/components/ui";
import { ArenaSetup } from "@/components/arena-setup";
import { useApi } from "@/lib/use-api";
import { useRouter } from "expo-router";
import type { SessionSummary } from "@/lib/types";

const STAR = [
  "Situation — set the scene in one sentence.",
  "Task — state what you specifically had to do.",
  "Action — describe what you did, using 'I' rather than 'we'.",
  "Result — give the outcome, with a number if you honestly have one.",
];

/**
 * Communication practice: written prompts, STAR structure guidance and a
 * spoken-style checklist. Speech input is optional and announced before use —
 * nothing is recorded without the user starting it.
 */
export default function CommunicationScreen() {
  const router = useRouter();
  const history = useApi<{ sessions: SessionSummary[]; total: number }>("/sessions?type=communication");
  const [checks, setChecks] = useState<number[]>([]);

  function toggle(index: number) {
    setChecks((current) => current.includes(index)
      ? current.filter((item) => item !== index)
      : [...current, index]);
  }

  return (
    <ArenaSetup
      sessionType="communication"
      title="Communication lab"
      blurb="Practice structured answers: STAR stories, professional email, group discussion prompts and a short spoken run-through."
      note="Feedback covers structure and coverage. It does not judge accent, personality or confidence, and no recording leaves your device."
      countOptions={[3, 5, 8]}
      defaultCount={3}
      history={history.data}
      historyLoading={history.loading}
      refreshing={history.refreshing}
      onRefreshHistory={history.reload}
      headerExtra={
        <>
          <Card style={{ gap: 8 }}>
            <SectionHeader title="Answer with STAR" subtitle="Structure is most of the score for behavioural answers" />
            {STAR.map((step) => <Body muted key={step}>• {step}</Body>)}
            <Caption>Sample answers are shown after you submit, never before.</Caption>
          </Card>

          <Card style={{ gap: 8 }}>
            <SectionHeader title="Speaking checklist" subtitle="Prepare out loud before a session" />
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
              {[
                "Practised out loud",
                "Gave a concrete example",
                "Kept it under two minutes",
                "Named a measurable result",
                "Avoided unexplained jargon",
              ].map((item, index) => (
                <Chip key={item} label={item} active={checks.includes(index)} onPress={() => toggle(index)} />
              ))}
            </View>
            <Caption>
              This checklist is local to your device and is not sent to the server. Spoken practice uses your
              phone's keyboard or your own voice — nothing is recorded by Interview Arena.
            </Caption>
            <Badge tone="muted">{checks.length} of 5 ticked</Badge>
          </Card>

          <Card style={{ gap: 8 }}>
            <Heading>Already rehearsed something?</Heading>
            <Caption>Jump straight into a session or review a previous report.</Caption>
            <Button label="Review a past report" variant="secondary" onPress={() => router.push("/(tabs)/arena")} fullWidth />
          </Card>
        </>
      }
    />
  );
}

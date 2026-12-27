import { Card, Caption, Heading } from "@/components/ui";
import { ArenaSetup } from "@/components/arena-setup";
import { useApi } from "@/lib/use-api";
import type { SessionSummary } from "@/lib/types";

const INTERVIEW_TYPES = [
  { value: "hr-interview", label: "HR round" },
  { value: "technical-interview", label: "Technical" },
  { value: "resume-based", label: "Resume based" },
  { value: "communication", label: "Behavioural / communication" },
];

export default function MockInterviewScreen() {
  const history = useApi<{ sessions: SessionSummary[]; total: number }>("/sessions?type=mock_interview");

  const completed = (history.data?.sessions ?? []).filter((session) => session.status === "completed");
  const average = completed.length
    ? Math.round(completed.reduce((sum, session) => sum + (session.score ?? 0), 0) / completed.length)
    : null;

  return (
    <ArenaSetup
      sessionType="mock_interview"
      title="Mock interview"
      blurb="A structured, sequential interview with a written practice report. Pick the round you want to rehearse."
      note="Feedback is rubric-based and arrives at the end. There is no real-time AI interviewer, and no claim is made about emotion, accent or personality."
      categoryLabel="Interview type"
      categoryOptions={INTERVIEW_TYPES}
      defaultCategory="hr-interview"
      countOptions={[3, 5, 8, 10]}
      defaultCount={5}
      history={history.data}
      historyLoading={history.loading}
      refreshing={history.refreshing}
      onRefreshHistory={history.reload}
      headerExtra={
        <Card style={{ gap: 4 }}>
          <Heading>Your mock history</Heading>
          <Caption>
            {completed.length
              ? `${completed.length} completed · average score ${average}%`
              : "No completed mock interviews yet."}
          </Caption>
          <Caption>Sessions run 3–10 questions. Longer sets are closer to a real interview pace.</Caption>
        </Card>
      }
    />
  );
}

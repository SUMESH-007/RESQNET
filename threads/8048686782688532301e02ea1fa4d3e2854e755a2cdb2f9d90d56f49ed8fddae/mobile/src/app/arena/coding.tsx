import { Callout, Card, Caption, Heading } from "@/components/ui";
import { ArenaSetup } from "@/components/arena-setup";
import { useApi } from "@/lib/use-api";
import type { SessionSummary } from "@/lib/types";

export default function CodingScreen() {
  const history = useApi<{ sessions: SessionSummary[]; total: number }>("/sessions?type=coding");

  return (
    <ArenaSetup
      sessionType="coding"
      title="Coding reasoning"
      blurb="Explain how you would solve a programming problem and get rubric feedback on your approach, edge cases and complexity."
      note="Interview Arena does not execute code. You write an explanation or pseudocode, and the rubric assesses reasoning — never runtime behaviour."
      showDifficulty
      countOptions={[3, 5, 8]}
      defaultCount={3}
      history={history.data}
      historyLoading={history.loading}
      refreshing={history.refreshing}
      onRefreshHistory={history.reload}
      headerExtra={
        <>
          <Callout tone="amber">
            Code is not run on a server in this app. There is no sandbox, no compiler and no hidden
            execution — the feedback you receive is about the reasoning you describe.
          </Callout>
          <Card style={{ gap: 4 }}>
            <Heading>How scoring works</Heading>
            <Caption>Coding answers are graded against a rubric of key points: correct approach, edge cases, complexity and clarity.</Caption>
            <Caption>Complexity claims are not verified by running your code, so state your reasoning explicitly.</Caption>
          </Card>
        </>
      }
    />
  );
}

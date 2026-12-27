import { Card, Caption, Heading, StatGrid, StatTile } from "@/components/ui";
import { HBar } from "@/components/charts";
import { ArenaSetup } from "@/components/arena-setup";
import { useApi } from "@/lib/use-api";
import type { SessionSummary } from "@/lib/types";

interface AptitudeResponse {
  topics: Array<{ topic: string; attempts: number; correct: number; accuracy: number | null; averageScore: number | null }>;
  sessions: Array<{ id: string; score: number | null; correctCount: number; questionCount: number; startedAt: string; completedAt: string | null; status: string; durationSeconds: number }>;
}

export default function AptitudeScreen() {
  const aptitude = useApi<AptitudeResponse>("/aptitude");
  const history = useApi<{ sessions: SessionSummary[]; total: number }>("/sessions?type=aptitude_test");

  const topics = aptitude.data?.topics ?? [];
  const practised = topics.filter((topic) => topic.attempts > 0);
  const weakest = practised.slice().sort((a, b) => (a.accuracy ?? 0) - (b.accuracy ?? 0))[0];

  return (
    <ArenaSetup
      sessionType="aptitude_test"
      title="Aptitude arena"
      blurb="Timed practice for quantitative, logical and verbal aptitude rounds, with per-topic accuracy."
      note="Your timer keeps running while the test is open. Answers are scored immediately, so you cannot change them later."
      showDifficulty
      countOptions={[5, 10, 15]}
      defaultCount={10}
      topicOptions={topics.map((topic) => topic.topic)}
      history={history.data}
      historyLoading={history.loading}
      refreshing={history.loading || aptitude.loading}
      onRefreshHistory={() => { void history.reload(); void aptitude.reload(); }}
      headerExtra={
        <Card style={{ gap: 8 }}>
          <Heading>Topic accuracy</Heading>
          {practised.length === 0 ? (
            <Caption>No aptitude attempts recorded yet. Your per-topic accuracy appears here after your first test.</Caption>
          ) : (
            <>
              <StatGrid>
                <StatTile label="Topics practised" value={String(practised.length)} hint={`of ${topics.length}`} />
                <StatTile
                  label="Weakest topic"
                  value={weakest ? `${weakest.accuracy ?? 0}%` : "—"}
                  hint={weakest?.topic}
                  tone="rose"
                />
              </StatGrid>
              {practised.map((topic) => (
                <HBar
                  key={topic.topic}
                  label={`${topic.topic} (${topic.attempts} answered)`}
                  value={topic.accuracy ?? 0}
                  max={100}
                  tone={(topic.accuracy ?? 0) >= 70 ? "mint" : (topic.accuracy ?? 0) >= 45 ? "amber" : "violet"}
                />
              ))}
            </>
          )}
        </Card>
      }
    />
  );
}

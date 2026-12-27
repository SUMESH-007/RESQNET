import { Link } from "react-router-dom";
import { useApi, useSeo, formatDate } from "../lib/hooks";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Card, EmptyState, PageSkeleton, Progress } from "../components/ui";
import { Icon } from "../components/icons";

interface Achievement {
  id: string; slug: string; name: string; description: string; iconKey: string; xpReward: number;
  current: number; target: number; progressLabel: string; unlockedAt: string | null;
}

export default function Achievements() {
  useSeo({ title: "Achievements — Interview Arena", description: "Track badges unlocked from verified practice activity.", noindex: true });
  const { data, loading, error, reload } = useApi<{ achievements: Achievement[]; unlockedCount: number }>("/achievements");

  if (loading) return <PageSkeleton />;
  if (error) return <Card className="p-6 text-sm text-rose">{error}</Card>;
  const achievements = data?.achievements ?? [];
  const unlocked = achievements.filter((a) => a.unlockedAt);

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Achievements" title="Proof of the work you put in"
        description={`${unlocked.length} of ${achievements.length} badges unlocked. Requirements are calculated from your saved practice records and awarded only once.`}
        actions={<Link to="/practice"><Button><Icon name="swords" size={15} /> Keep practising</Button></Link>} />

      <Card className="p-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div><p className="text-xs text-muted">Collection progress</p><p className="mt-1 text-2xl font-bold">{unlocked.length}<span className="text-sm font-normal text-faint">/{achievements.length}</span></p></div>
          <div className="flex -space-x-2">
            {achievements.slice(0, 8).map((a) => (
              <span key={a.id} className={`flex h-9 w-9 items-center justify-center rounded-full border-2 border-panel ${a.unlockedAt ? "bg-amber/20 text-amber" : "bg-white/5 text-faint"}`} title={a.name}><Icon name={a.iconKey} size={14} /></span>
            ))}
          </div>
        </div>
        <Progress className="mt-4" value={unlocked.length} max={Math.max(1, achievements.length)} tone="amber" label="Achievements unlocked" />
      </Card>

      {achievements.length ? (
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {achievements.map((a) => {
            const done = Boolean(a.unlockedAt);
            return (
              <Card key={a.id} className={`relative overflow-hidden p-5 ${done ? "border-amber/30" : "opacity-90"}`}>
                {done && <div className="absolute right-3 top-3"><Badge tone="mint"><Icon name="check" size={10} /> Unlocked</Badge></div>}
                <span className={`flex h-12 w-12 items-center justify-center rounded-2xl ${done ? "bg-gradient-to-br from-amber/25 to-amber/5 text-amber shadow-[0_0_24px_-8px_rgba(251,191,36,0.6)]" : "bg-white/5 text-faint"}`}>
                  <Icon name={a.iconKey} size={22} />
                </span>
                <h2 className="mt-3 text-sm font-semibold text-ivory">{a.name}</h2>
                <p className="mt-1 text-[11px] leading-relaxed text-muted">{a.description}</p>
                <div className="mt-3 flex items-center justify-between text-[10px] text-faint"><span>{a.progressLabel}</span><span className="font-semibold text-amber">+{a.xpReward} XP</span></div>
                {!done && <Progress className="mt-1.5" value={a.current} max={a.target} tone="violet" label={`${a.name} progress`} />}
                {done && <p className="mt-2 text-[10px] text-mint">Unlocked {formatDate(a.unlockedAt)}</p>}
              </Card>
            );
          })}
        </div>
      ) : <EmptyState icon="award" title="No achievements configured" description="Achievements will appear when available." />}

      <Card className="p-5">
        <h2 className="text-sm font-semibold">How badges are evaluated</h2>
        <p className="mt-2 text-xs leading-relaxed text-muted">The server checks your persisted attempts, completed sessions, category coverage, accuracy, streak and level after qualifying activity. A unique database constraint prevents duplicate awards, and each badge’s XP is recorded once in the ledger.</p>
      </Card>

      <div className="text-center"><button onClick={reload} className="inline-flex items-center gap-1.5 text-[11px] text-faint hover:text-muted"><Icon name="refresh" size={12} /> Refresh achievements</button></div>
    </div>
  );
}

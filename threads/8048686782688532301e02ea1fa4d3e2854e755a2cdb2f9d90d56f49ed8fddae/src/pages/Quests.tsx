import { useState } from "react";
import { Link } from "react-router-dom";
import { api, errorMessage } from "../lib/api";
import { useApi, useSeo } from "../lib/hooks";
import type { QuestItem } from "../lib/types";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, EmptyState, PageSkeleton, Progress, useToast } from "../components/ui";
import { Icon } from "../components/icons";

interface QuestResponse {
  quests: QuestItem[];
  dailyResets: string;
  weekStart: string;
  note: string;
}

export default function Quests() {
  useSeo({ title: "Daily Quests — Interview Arena", description: "Complete rotating daily quests and the weekly challenge to earn XP.", noindex: true });
  const { data, loading, error, reload } = useApi<QuestResponse>("/quests");
  const toast = useToast();
  const [claiming, setClaiming] = useState<string | null>(null);

  async function claim(q: QuestItem) {
    setClaiming(q.id);
    try {
      const result = await api<{ xpAwarded: number; alreadyClaimed: boolean; newAchievements?: Array<{ name: string }> }>(`/quests/${q.id}/claim`, { method: "POST" });
      if (result.alreadyClaimed) toast("This quest reward was already claimed for the period.", "info");
      else {
        toast(`+${result.xpAwarded} XP claimed!`, "success");
        if (result.newAchievements?.length) toast(`Achievement unlocked: ${result.newAchievements.map((a) => a.name).join(", ")}`, "success");
      }
      reload();
    } catch (err) { toast(errorMessage(err), "error"); }
    finally { setClaiming(null); }
  }

  if (loading) return <PageSkeleton />;
  if (error || !data) return <Card className="p-6 text-sm text-rose">{error ?? "Quests could not be loaded."}</Card>;
  const daily = data.quests.filter((q) => q.type === "daily");
  const weekly = data.quests.filter((q) => q.type === "weekly");

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Quest board" title="Small wins, every day"
        description="Quests rotate daily and weekly. Progress is calculated from persisted attempts and completed sessions. Rewards are granted once per period."
        actions={<Link to="/practice"><Button><Icon name="swords" size={15} /> Practise now</Button></Link>} />

      <div className="grid gap-3 sm:grid-cols-3">
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Daily reset</p><p className="mt-1 text-sm font-semibold">{new Date(data.dailyResets).toLocaleDateString("en-IN", { weekday: "short", day: "numeric", month: "short", timeZone: "Asia/Kolkata" })}</p><p className="text-[10px] text-faint">Midnight IST</p></div>
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Week starting</p><p className="mt-1 text-sm font-semibold">{new Date(`${data.weekStart}T00:00:00+05:30`).toLocaleDateString("en-IN", { day: "numeric", month: "short", timeZone: "Asia/Kolkata" })}</p><p className="text-[10px] text-faint">Monday, IST</p></div>
        <div className="surface rounded-xl p-4"><p className="text-[10px] uppercase tracking-wider text-faint">Daily quests</p><p className="mt-1 text-xl font-bold">{daily.filter((q) => q.completed).length}/{daily.length}</p><p className="text-[10px] text-faint">completed today</p></div>
      </div>

      <div>
        <div className="mb-3 flex items-center gap-2"><Icon name="quest" size={16} className="text-violet-2" /><h2 className="text-sm font-semibold">Daily quests</h2><Badge tone="violet">Rotates daily</Badge></div>
        <div className="grid gap-3 md:grid-cols-2">
          {daily.map((q) => <QuestCard key={q.id} quest={q} onClaim={() => claim(q)} claiming={claiming === q.id} />)}
        </div>
        {!daily.length && <Card><EmptyState icon="quest" title="No daily quests today" description="The quest board rotates at midnight IST. Try again tomorrow." /></Card>}
      </div>

      <div>
        <div className="mb-3 flex items-center gap-2"><Icon name="trophy" size={16} className="text-amber" /><h2 className="text-sm font-semibold">Weekly challenge</h2><Badge tone="amber">One per week</Badge></div>
        <div className="grid gap-3 md:grid-cols-2">
          {weekly.map((q) => <QuestCard key={q.id} quest={q} onClaim={() => claim(q)} claiming={claiming === q.id} weekly />)}
        </div>
        {!weekly.length && <Card><EmptyState icon="trophy" title="No weekly challenge" description="Check back next week." /></Card>}
      </div>

      <Callout tone="violet" title="Fair play">
        {data.note} Progress is recalculated on the server from your own attempts and completed sessions. Editing the page or repeating a claim request cannot grant extra XP. Abandoned sessions never count.
      </Callout>
    </div>
  );
}

function QuestCard({ quest, onClaim, claiming, weekly = false }: { quest: QuestItem; onClaim: () => void; claiming: boolean; weekly?: boolean }) {
  const pct = quest.target ? Math.round((quest.progress / quest.target) * 100) : 0;
  return (
    <Card className={`p-5 ${quest.completed && !quest.claimed ? "border-violet/40" : ""}`}>
      <div className="flex items-start gap-3">
        <span className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-xl ${quest.claimed ? "bg-mint/10 text-mint" : quest.completed ? "bg-violet/15 text-violet-2" : "bg-white/5 text-faint"}`}>
          <Icon name={quest.claimed ? "check" : weekly ? "trophy" : "quest"} size={18} />
        </span>
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2"><p className="text-sm font-semibold text-ivory">{quest.title}</p>{quest.claimed && <Badge tone="mint">Claimed</Badge>}</div>
          <p className="mt-0.5 text-[11px] leading-relaxed text-muted">{quest.description ?? `Complete ${quest.target} to earn XP.`}</p>
          <div className="mt-3"><Progress value={quest.progress} max={quest.target} tone={quest.completed ? "mint" : "violet"} label={quest.title} /></div>
          <div className="mt-1.5 flex items-center justify-between text-[10px] text-faint"><span>{quest.progress}/{quest.target} · {pct}%</span><span className="font-semibold text-amber">+{quest.xpReward} XP</span></div>
          <div className="mt-3">
            {quest.claimed ? <span className="text-[11px] text-mint">Reward already claimed for this period.</span>
              : quest.completed ? <Button size="sm" onClick={onClaim} loading={claiming}>Claim +{quest.xpReward} XP</Button>
                : <span className="text-[11px] text-faint">Keep practising to complete this quest.</span>}
          </div>
        </div>
      </div>
    </Card>
  );
}

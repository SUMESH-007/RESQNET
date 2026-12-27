import { useState } from "react";
import { Link } from "react-router-dom";
import { useApi, useSeo } from "../lib/hooks";
import type { LeaderboardEntry } from "../lib/types";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, EmptyState, PageSkeleton, Tabs } from "../components/ui";
import { Icon } from "../components/icons";
import { useAuth } from "../lib/auth";

interface LeaderboardResponse {
  period: "weekly" | "all";
  entries: LeaderboardEntry[];
  page: number;
  pageSize: number;
  total: number;
  you: { rank: number; xp: number } | null;
  visibility: "public" | "private";
  note: string;
}

export default function Leaderboard() {
  useSeo({ title: "Leaderboard — Interview Arena", description: "Weekly and all-time rankings from verified XP.", noindex: true });
  const [period, setPeriod] = useState<"weekly" | "all">("weekly");
  const [page, setPage] = useState(1);
  const { data, loading, error, reload } = useApi<LeaderboardResponse>(`/leaderboard?period=${period}&page=${page}`, [period, page]);
  const { user } = useAuth();

  function changePeriod(next: "weekly" | "all") { setPeriod(next); setPage(1); }

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Leaderboard" title="Fair competition, real effort"
        description="Ranked only by valid XP in the selected period. No fake competitors, no exposed emails or account IDs."
        actions={<Tabs tabs={[{ value: "weekly", label: "This week" }, { value: "all", label: "All time" }]} value={period} onChange={changePeriod} label="Leaderboard period" />} />

      {data?.visibility === "private" && (
        <Callout tone="amber" title="Your profile is private">
          You are excluded from public rankings. You can still see the board. <Link to="/profile" className="underline">Change leaderboard visibility</Link>.
        </Callout>
      )}

      <div className="grid gap-4 lg:grid-cols-[1.7fr_1fr]">
        <Card className="overflow-hidden">
          <div className="flex items-center justify-between border-b border-line/60 px-5 py-4">
            <div><h2 className="text-sm font-semibold">{period === "weekly" ? "Weekly XP" : "All-time XP"}</h2><p className="text-[11px] text-faint">Ties break by earlier reward, then display name.</p></div>
            <Badge tone="violet">{data?.total ?? 0} ranked</Badge>
          </div>
          {loading ? <div className="p-5"><PageSkeleton /></div> : error ? <div className="p-5 text-sm text-rose">{error}</div> : data?.entries.length ? (
            <>
              <div className="divide-y divide-line/40">
                {data.entries.map((e) => (
                  <div key={`${e.rank}-${e.displayName}`} className={`flex items-center gap-3 px-5 py-3.5 ${e.isYou ? "bg-violet/[0.08]" : ""}`}>
                    <span className={`flex h-7 w-7 shrink-0 items-center justify-center rounded-lg text-xs font-bold ${e.rank === 1 ? "bg-amber/15 text-amber" : e.rank === 2 ? "bg-white/10 text-ivory" : e.rank === 3 ? "bg-[#b45309]/15 text-[#f59e0b]" : "bg-white/[0.04] text-faint"}`}>{e.rank}</span>
                    <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-violet/30 to-[#4f46e5]/20 text-[11px] font-bold text-violet-3">{e.displayName.slice(0, 1).toUpperCase()}</span>
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-xs font-semibold text-ivory">{e.displayName}{e.isYou && <span className="ml-1.5 text-[10px] font-normal text-violet-2">(you)</span>}</p>
                      <p className="text-[10px] text-faint">Level {e.level} · {e.achievements} badge{e.achievements === 1 ? "" : "s"}</p>
                    </div>
                    <div className="shrink-0 text-right"><p className="text-sm font-bold text-ivory">{e.xp.toLocaleString("en-IN")}</p><p className="text-[9px] uppercase tracking-wider text-faint">XP</p></div>
                  </div>
                ))}
              </div>
              <div className="flex items-center justify-between border-t border-line/60 px-5 py-3">
                <span className="text-[11px] text-faint">Page {data.page} · {data.total} players</span>
                <div className="flex gap-2">
                  <Button size="sm" variant="secondary" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>Previous</Button>
                  <Button size="sm" variant="secondary" disabled={page * data.pageSize >= data.total} onClick={() => setPage((p) => p + 1)}>Next</Button>
                </div>
              </div>
            </>
          ) : <EmptyState icon="trophy" title="No ranked players yet" description="Rankings appear once players earn valid XP in this period. Complete a practice session to enter." action={<Link to="/practice"><Button size="sm">Start practising</Button></Link>} />}
        </Card>

        <div className="space-y-4">
          <Card className="p-5">
            <h2 className="text-sm font-semibold">Your standing</h2>
            {data?.you ? (
              <div className="mt-4 flex items-center gap-4">
                <div className="flex h-16 w-16 items-center justify-center rounded-2xl border border-violet/30 bg-violet/10"><span className="text-2xl font-bold text-ivory">#{data.you.rank}</span></div>
                <div><p className="text-sm font-semibold text-ivory">{user?.displayName}</p><p className="text-xs text-faint">{data.you.xp.toLocaleString("en-IN")} XP this {period === "weekly" ? "week" : "time"}</p></div>
              </div>
            ) : (
              <p className="mt-2 text-xs leading-relaxed text-muted">{data?.visibility === "private" ? "Your profile is private. Turn on public visibility to appear in rankings." : "You have not earned XP in this period yet. Finish a session to enter the board."}</p>
            )}
            <Link to="/profile" className="mt-4 inline-flex text-[11px] font-semibold text-violet-2 hover:text-violet-3">Privacy settings →</Link>
          </Card>

          <Card className="p-5">
            <h2 className="flex items-center gap-2 text-sm font-semibold"><Icon name="shield" size={15} className="text-cyan" /> How ranking works</h2>
            <ul className="mt-3 space-y-2 text-[11px] leading-relaxed text-muted">
              <li>• Only valid, server-recorded XP ledger entries count.</li>
              <li>• Suspended and private profiles are excluded.</li>
              <li>• Invalid or reversed rewards do not count.</li>
              <li>• Ties break by the earlier reward, then display name.</li>
              <li>• XP and ranks cannot be edited by users.</li>
            </ul>
          </Card>

          {data?.note && <Callout tone="cyan">{data.note}</Callout>}
          <button onClick={reload} className="mx-auto flex items-center gap-1.5 text-[11px] text-faint hover:text-muted"><Icon name="refresh" size={12} /> Refresh board</button>
        </div>
      </div>
    </div>
  );
}

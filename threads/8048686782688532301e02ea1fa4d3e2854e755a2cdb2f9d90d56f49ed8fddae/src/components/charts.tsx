import { cn } from "./ui";

export function LineChart({ data, height = 180, label }: { data: Array<{ label: string; value: number | null }>; height?: number; label: string }) {
  const width = 560;
  const padding = { top: 14, right: 12, bottom: 26, left: 30 };
  const points = data.map((d, i) => ({
    ...d,
    x: padding.left + (i * (width - padding.left - padding.right)) / Math.max(1, data.length - 1),
    y: d.value === null ? null : padding.top + (1 - d.value / 100) * (height - padding.top - padding.bottom),
  }));
  const valid = points.filter((p) => p.y !== null) as Array<{ x: number; y: number; label: string; value: number }>;
  const path = valid.map((p, i) => `${i === 0 ? "M" : "L"} ${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(" ");
  const area = valid.length > 1 ? `${path} L ${valid[valid.length - 1].x} ${height - padding.bottom} L ${valid[0].x} ${height - padding.bottom} Z` : "";
  const summary = data.map((d) => `${d.label}: ${d.value ?? "no data"}`).join(", ");
  return (
    <div role="img" aria-label={`${label}. ${summary}`} className="w-full">
      <svg viewBox={`0 0 ${width} ${height}`} className="w-full" preserveAspectRatio="none">
        <defs>
          <linearGradient id="chartFill" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#8b5cf6" stopOpacity="0.35" />
            <stop offset="100%" stopColor="#8b5cf6" stopOpacity="0" />
          </linearGradient>
        </defs>
        {[0, 25, 50, 75, 100].map((v) => {
          const y = padding.top + (1 - v / 100) * (height - padding.top - padding.bottom);
          return <g key={v}><line x1={padding.left} x2={width - padding.right} y1={y} y2={y} stroke="#232d52" strokeDasharray="3 5" /><text x={4} y={y + 3} fill="#6e7899" fontSize="9">{v}</text></g>;
        })}
        {area && <path d={area} fill="url(#chartFill)" />}
        {path && <path d={path} fill="none" stroke="#a78bfa" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" />}
        {valid.map((p, i) => <circle key={i} cx={p.x} cy={p.y} r="3" fill="#0d1328" stroke="#c4b5fd" strokeWidth="2" />)}
        {points.map((p, i) => (
          <text key={i} x={p.x} y={height - 8} textAnchor="middle" fill="#6e7899" fontSize="9">{p.label}</text>
        ))}
      </svg>
    </div>
  );
}

export function CategoryBars({ data }: { data: Array<{ name: string; attempts: number; accuracy: number | null; avgScore: number | null }> }) {
  const accessible = data.map((d) => `${d.name}: ${d.attempts} attempts, ${d.accuracy === null ? "no accuracy yet" : `${d.accuracy}% accuracy`}`).join("; ");
  return (
    <div className="space-y-3.5" role="img" aria-label={`Category performance. ${accessible}`}>
      {data.map((d) => {
        const width = d.avgScore ?? 0;
        return (
          <div key={d.name}>
            <div className="mb-1 flex items-baseline justify-between gap-3 text-xs">
              <span className="truncate font-medium text-ivory/90">{d.name}</span>
              <span className="shrink-0 text-faint">{d.attempts ? `${d.avgScore ?? 0}/100 · ${d.attempts} attempts` : "Not practised"}</span>
            </div>
            <div className="h-2 overflow-hidden rounded-full bg-white/[0.06]">
              <div className={cn("h-full rounded-full transition-all duration-700", width >= 70 ? "bg-gradient-to-r from-mint to-[#6ee7b7]" : width >= 45 ? "bg-gradient-to-r from-violet to-violet-2" : "bg-gradient-to-r from-rose to-[#fda4af]")}
                style={{ width: `${Math.max(2, width)}%` }} />
            </div>
          </div>
        );
      })}
    </div>
  );
}

export function StreakHeatmap({ days }: { days: Array<{ date: string; active: boolean }> }) {
  const active = days.filter((d) => d.active).length;
  return (
    <div role="img" aria-label={`Activity over the last ${days.length} days. ${active} active days.`}>
      <div className="grid grid-cols-[repeat(auto-fill,minmax(14px,1fr))] gap-1.5">
        {days.map((d) => (
          <span key={d.date} title={`${d.date}: ${d.active ? "practised" : "no practice"}`}
            className={cn("aspect-square rounded-[4px] border", d.active ? "border-violet/50 bg-violet/70 shadow-[0_0_8px_rgba(139,92,246,0.35)]" : "border-white/5 bg-white/[0.035]")} />
        ))}
      </div>
      <div className="mt-2 flex items-center justify-between text-[10px] text-faint"><span>30 days ago</span><span>{active} active day{active === 1 ? "" : "s"}</span><span>Today</span></div>
    </div>
  );
}

export function Ring({ value, size = 104, label }: { value: number | null; size?: number; label: string }) {
  const r = (size - 12) / 2;
  const circumference = 2 * Math.PI * r;
  const pct = value === null ? 0 : Math.max(0, Math.min(100, value));
  return (
    <div className="relative inline-flex items-center justify-center" style={{ width: size, height: size }} role="img" aria-label={`${label}: ${value === null ? "not enough data" : `${value} out of 100`}`}>
      <svg width={size} height={size} className="-rotate-90">
        <circle cx={size / 2} cy={size / 2} r={r} stroke="rgba(255,255,255,0.07)" strokeWidth="8" fill="none" />
        <circle cx={size / 2} cy={size / 2} r={r} stroke="url(#ringGrad)" strokeWidth="8" fill="none" strokeLinecap="round"
          strokeDasharray={circumference} strokeDashoffset={circumference - (pct / 100) * circumference} className="transition-all duration-1000" />
        <defs>
          <linearGradient id="ringGrad" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0%" stopColor="#22d3ee" /><stop offset="100%" stopColor="#8b5cf6" />
          </linearGradient>
        </defs>
      </svg>
      <div className="absolute text-center">
        <p className="text-xl font-bold text-ivory">{value === null ? "—" : value}</p>
        <p className="text-[9px] uppercase tracking-wider text-faint">{label}</p>
      </div>
    </div>
  );
}

import { Link } from "react-router-dom";
import { Badge, Button, Card, Logo } from "../components/ui";
import { Icon } from "../components/icons";
import { useSeo } from "../lib/hooks";

const categories = [
  { name: "HR Interview", icon: "users", copy: "Behavioural questions, self-introduction and STAR answers." },
  { name: "Technical Interview", icon: "code", copy: "Core concepts, debugging scenarios and role fundamentals." },
  { name: "Aptitude", icon: "calculator", copy: "Quant, data interpretation and timed practice tests." },
  { name: "Coding", icon: "terminal", copy: "Output prediction, algorithms and pseudocode reasoning." },
  { name: "Communication", icon: "message", copy: "Introductions, email writing and workplace scenarios." },
  { name: "Logical Reasoning", icon: "brain", copy: "Series, syllogisms, direction sense and puzzles." },
  { name: "SQL & Databases", icon: "database", copy: "Queries, joins, keys and schema design questions." },
  { name: "CS Fundamentals", icon: "layers", copy: "OS, networking, DSA and OOP fundamentals." },
  { name: "Resume-Based", icon: "file", copy: "Practice explaining your projects and academic record." },
];

const faqs = [
  { q: "Is Interview Arena free to use?", a: "Yes. You can create an account, practise free questions, complete daily quests, earn XP and view basic readiness analytics at no cost. A premium plan is planned, but payments are not live yet." },
  { q: "Does it use AI to judge my answers?", a: "No paid AI service is required or silently called. Multiple-choice answers are scored exactly. Written answers use transparent rubric keywords and length checks, clearly labelled as automated practice feedback, not a professional evaluation." },
  { q: "Can I practise coding problems?", a: "Yes, through reasoning exercises: output prediction, pseudocode, complexity questions and written explanations. Code is not executed on our servers in this MVP. The interface is designed so a secure sandbox can be added later." },
  { q: "How is XP awarded?", a: "The server awards XP for verified completed activity such as correct auto-scored answers and completed sessions. A unique ledger prevents duplicate claims. Refreshing a page or replaying a request does not grant extra XP." },
  { q: "How does the leaderboard work?", a: "Weekly and all-time rankings use valid XP ledger entries. Only public display names, level, XP and badge counts are shown. Email addresses and account IDs are never exposed, and you can opt out in your profile." },
  { q: "Does the readiness score guarantee a job?", a: "No. Readiness is a preparation indicator calculated from your accuracy, category coverage, consistency and recent performance. It is not a prediction or guarantee of placement." },
  { q: "Is my practice history private?", a: "Practice sessions, answers and analytics are visible only to your account. The leaderboard exposes only an approved public display name and aggregate XP unless you opt out." },
  { q: "What if I have not done an internship?", a: "That is common. The resume-based and HR practice paths help you build honest answers around projects, coursework and self-study. Sample answers should be adapted to your real experience, never invented." },
];

export default function Landing() {
  useSeo({
    title: "Interview Arena — Gamified placement preparation for students",
    description: "Train hard. Interview smarter. Practise HR, technical, aptitude, coding and communication questions, earn XP, build streaks and track your interview readiness.",
    path: "/",
  });
  return (
    <div className="overflow-hidden">
      {/* Hero */}
      <section className="relative">
        <div className="absolute inset-0 grid-lines" aria-hidden="true" />
        <div className="absolute left-1/2 top-0 -z-10 h-[520px] w-[900px] -translate-x-1/2 rounded-full bg-violet/20 blur-[140px]" aria-hidden="true" />
        <div className="relative mx-auto max-w-6xl px-4 pb-16 pt-16 sm:px-6 sm:pt-24">
          <div className="mx-auto max-w-3xl text-center">
            <div className="mb-6 inline-flex items-center gap-2 rounded-full border border-violet/30 bg-violet/[0.08] px-3 py-1.5 text-[11px] font-medium text-violet-3">
              <span className="h-1.5 w-1.5 rounded-full bg-cyan shadow-[0_0_8px_rgba(34,211,238,0.9)]" />
              Placement preparation, turned into a game
            </div>
            <h1 className="text-4xl font-extrabold leading-[1.08] tracking-tight sm:text-6xl">
              Train Hard. Interview Smarter. <span className="text-gradient">Get Placement Ready.</span>
            </h1>
            <p className="mx-auto mt-6 max-w-2xl text-base leading-relaxed text-muted sm:text-lg">
              Turn interview preparation into a game. Practise real questions, earn XP, challenge yourself and build the confidence to succeed.
            </p>
            <div className="mt-8 flex flex-col justify-center gap-3 sm:flex-row">
              <Link to="/signup"><Button size="lg" className="w-full sm:w-auto">Start Practising Free <Icon name="arrow" size={17} /></Button></Link>
              <a href="#categories"><Button size="lg" variant="secondary" className="w-full sm:w-auto">Explore the Arena</Button></a>
            </div>
            <p className="mt-4 text-xs text-faint">No credit card. Original practice content. Payments stay off until configured.</p>
          </div>

          {/* Product preview */}
          <div className="relative mx-auto mt-14 max-w-4xl">
            <div className="absolute -inset-4 rounded-[2rem] bg-gradient-to-r from-violet/25 via-transparent to-cyan/15 blur-2xl" aria-hidden="true" />
            <Card className="glow-violet relative overflow-hidden p-3 sm:p-4">
              <div className="flex items-center gap-2 border-b border-line/60 px-2 pb-3">
                <span className="flex gap-1.5"><span className="h-2 w-2 rounded-full bg-rose/70" /><span className="h-2 w-2 rounded-full bg-amber/70" /><span className="h-2 w-2 rounded-full bg-mint/70" /></span>
                <span className="mx-auto rounded-md border border-line bg-night px-3 py-1 text-[10px] text-faint">interviewarena.app/dashboard</span>
                <Badge tone="amber">Sample preview</Badge>
              </div>
              <div className="grid gap-3 pt-3 sm:grid-cols-[1fr_1.6fr]">
                <div className="space-y-3">
                  <div className="rounded-xl border border-line bg-night-2/70 p-4">
                    <div className="flex items-center gap-3">
                      <Logo compact />
                      <div>
                        <p className="text-[11px] font-semibold text-ivory">Level 7 · Arena Challenger</p>
                        <div className="mt-1 h-1.5 w-28 overflow-hidden rounded-full bg-white/10"><div className="h-full w-2/3 rounded-full bg-gradient-to-r from-violet to-cyan" /></div>
                      </div>
                    </div>
                    <div className="mt-3 grid grid-cols-3 gap-2 text-center">
                      {[["1,720", "Total XP"], ["12", "Day streak"], ["84", "Accuracy"]].map(([v, l]) => (
                        <div key={l}><p className="text-sm font-bold text-ivory">{v}</p><p className="text-[9px] uppercase tracking-wider text-faint">{l}</p></div>
                      ))}
                    </div>
                  </div>
                  <div className="rounded-xl border border-violet/30 bg-violet/[0.07] p-4">
                    <p className="text-[10px] font-bold uppercase tracking-wider text-violet-2">Daily quest</p>
                    <p className="mt-1 text-xs font-semibold text-ivory">Numbers Warm-Up</p>
                    <p className="text-[10px] text-muted">Answer 5 aptitude questions</p>
                    <div className="mt-2 h-1.5 overflow-hidden rounded-full bg-white/10"><div className="h-full w-3/5 rounded-full bg-gradient-to-r from-violet to-violet-2" /></div>
                    <p className="mt-1 text-[9px] text-faint">3 / 5 · +25 XP</p>
                  </div>
                  <div className="hidden rounded-xl border border-line bg-night-2/70 p-4 sm:block">
                    <p className="text-[10px] font-bold uppercase tracking-wider text-faint">Readiness</p>
                    <div className="mt-1 flex items-end gap-2"><p className="text-2xl font-bold text-ivory">76</p><p className="pb-1 text-[9px] text-mint">preparation indicator</p></div>
                    <div className="mt-2 h-1.5 overflow-hidden rounded-full bg-white/10"><div className="h-full w-[76%] rounded-full bg-gradient-to-r from-cyan to-violet" /></div>
                  </div>
                </div>
                <div className="rounded-xl border border-line bg-night-2/70 p-4">
                  <div className="flex items-center justify-between">
                    <div><p className="text-xs font-semibold text-ivory">Today&apos;s focus</p><p className="text-[10px] text-faint">Recommended next challenge</p></div>
                    <Badge tone="cyan">Aptitude</Badge>
                  </div>
                  <div className="mt-3 rounded-lg border border-line bg-night p-3">
                    <p className="text-[11px] leading-relaxed text-ivory/90">A pipe fills a tank in 6 hours and another drains it in 9 hours. If both are open, how long will the tank take to fill?</p>
                    <div className="mt-2 grid grid-cols-2 gap-1.5">
                      {["15 hours", "18 hours", "12 hours", "10 hours"].map((o, i) => (
                        <span key={o} className={`rounded-md border px-2 py-1 text-[9px] ${i === 1 ? "border-mint/40 bg-mint/10 text-mint" : "border-line text-muted"}`}>{String.fromCharCode(65 + i)}. {o}</span>
                      ))}
                    </div>
                    <p className="mt-2 text-[9px] text-mint">+10 XP for a correct answer</p>
                  </div>
                  <div className="mt-3">
                    <div className="flex items-center justify-between text-[10px]"><span className="text-muted">Weekly accuracy</span><span className="text-ivory">78%</span></div>
                    <svg viewBox="0 0 320 64" className="mt-1 w-full" aria-hidden="true">
                      <defs><linearGradient id="previewFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#8b5cf6" stopOpacity=".35" /><stop offset="100%" stopColor="#8b5cf6" stopOpacity="0" /></linearGradient></defs>
                      <path d="M0 50 L45 44 L90 47 L135 32 L180 36 L225 22 L270 26 L320 12 L320 64 L0 64Z" fill="url(#previewFill)" />
                      <path d="M0 50 L45 44 L90 47 L135 32 L180 36 L225 22 L270 26 L320 12" fill="none" stroke="#a78bfa" strokeWidth="2" />
                    </svg>
                  </div>
                  <div className="mt-2 grid grid-cols-2 gap-2">
                    <div className="rounded-lg border border-line bg-night p-2"><p className="text-[9px] text-faint">Streak</p><p className="text-xs font-semibold text-amber">🔥 12 days</p></div>
                    <div className="rounded-lg border border-line bg-night p-2"><p className="text-[9px] text-faint">Badges</p><p className="text-xs font-semibold text-violet-3">4 unlocked</p></div>
                  </div>
                </div>
              </div>
              <p className="px-2 pt-3 text-center text-[10px] text-faint">Illustrative sample data only. Your dashboard shows your own persisted results.</p>
            </Card>
          </div>

          <div className="mx-auto mt-10 grid max-w-3xl grid-cols-2 gap-4 text-center sm:grid-cols-4">
            {[["9", "Practice categories"], ["3", "Difficulty levels"], ["Daily", "Quests and streaks"], ["Free", "To start"]].map(([v, l]) => (
              <div key={l}><p className="text-xl font-bold text-ivory">{v}</p><p className="text-[11px] text-faint">{l}</p></div>
            ))}
          </div>
        </div>
      </section>

      {/* How it works */}
      <section id="how-it-works" className="border-t border-white/[0.06] py-20">
        <div className="mx-auto max-w-6xl px-4 sm:px-6">
          <SectionIntro eyebrow="How it works" title="A focused loop, not a content dump" copy="Every session turns practice into visible progress you can act on." />
          <div className="mt-10 grid gap-4 md:grid-cols-3">
            {[
              { n: "01", icon: "target", title: "Pick your arena", copy: "Choose a category, difficulty and session length. New users get a recommended starting point based on their goals." },
              { n: "02", icon: "swords", title: "Practise under pressure", copy: "Answer one question at a time, flag tricky ones, and review explanations and suggested answers immediately." },
              { n: "03", icon: "chart", title: "Turn attempts into insight", copy: "Earn XP, extend your streak, unlock badges and see which categories need the next session." },
            ].map((step) => (
              <Card key={step.n} className="relative overflow-hidden p-6">
                <span className="absolute right-5 top-4 text-4xl font-black text-white/[0.04]">{step.n}</span>
                <span className="flex h-11 w-11 items-center justify-center rounded-xl border border-violet/30 bg-violet/10 text-violet-2"><Icon name={step.icon} size={21} /></span>
                <h3 className="mt-4 text-lg font-semibold">{step.title}</h3>
                <p className="mt-2 text-sm leading-relaxed text-muted">{step.copy}</p>
              </Card>
            ))}
          </div>
        </div>
      </section>

      {/* Categories */}
      <section id="categories" className="border-t border-white/[0.06] py-20">
        <div className="mx-auto max-w-6xl px-4 sm:px-6">
          <SectionIntro eyebrow="Practice categories" title="The full placement toolkit" copy="Filter by topic, difficulty and target role. Start with the areas your next interview will actually test." />
          <div className="mt-10 grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            {categories.map((cat) => (
              <div key={cat.name} className="group surface rounded-xl p-5 transition-colors hover:border-violet/40">
                <div className="flex items-center gap-3">
                  <span className="flex h-9 w-9 items-center justify-center rounded-lg bg-violet/10 text-violet-2"><Icon name={cat.icon} size={17} /></span>
                  <h3 className="text-sm font-semibold">{cat.name}</h3>
                </div>
                <p className="mt-2.5 text-xs leading-relaxed text-muted">{cat.copy}</p>
              </div>
            ))}
          </div>
          <div className="mt-6 text-center"><Link to="/signup" className="inline-flex items-center gap-1.5 text-sm font-semibold text-violet-2 hover:text-violet-3">Unlock all practice modes free <Icon name="arrow" size={15} /></Link></div>
        </div>
      </section>

      {/* Gamification */}
      <section className="border-t border-white/[0.06] py-20">
        <div className="mx-auto grid max-w-6xl gap-12 px-4 sm:px-6 lg:grid-cols-2 lg:items-center">
          <div>
            <p className="text-[10px] font-bold uppercase tracking-[0.22em] text-violet-2">XP, streaks and achievements</p>
            <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">Make consistency the habit.</h2>
            <p className="mt-4 text-sm leading-relaxed text-muted">Progress is earned through verified practice, not page views. XP is recorded in a server-side ledger with duplicate protection, so rewards stay fair.</p>
            <div className="mt-6 space-y-3">
              {[
                { icon: "bolt", title: "Level up with every verified session", copy: "Earn XP for correct auto-scored answers and completed practice. Levels and progress bars update from your real total." },
                { icon: "flame", title: "Build a daily streak", copy: "Streaks count consecutive Indian Standard Time days with at least one completed practice session. Opening the dashboard does not count." },
                { icon: "award", title: "Unlock achievements once", copy: "First Victory, Seven-Day Streak, Accuracy Master and more. Requirements are evaluated from persisted records, not client claims." },
              ].map((item) => (
                <div key={item.title} className="flex gap-3 rounded-xl border border-line/70 bg-panel/40 p-4">
                  <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg bg-amber/10 text-amber"><Icon name={item.icon} size={17} /></span>
                  <div><p className="text-sm font-semibold">{item.title}</p><p className="mt-1 text-xs leading-relaxed text-muted">{item.copy}</p></div>
                </div>
              ))}
            </div>
          </div>
          <Card className="p-5">
            <div className="flex items-center justify-between"><p className="text-sm font-semibold">Weekly leaderboard</p><Badge tone="violet">Sample preview</Badge></div>
            <p className="mt-1 text-[11px] text-faint">Ranked by valid XP earned this week</p>
            <div className="mt-4 space-y-1.5">
              {[
                ["1", "Aarav", "Level 12", "1,240"],
                ["2", "Meera", "Level 10", "1,105"],
                ["3", "Rohan", "Level 9", "980"],
                ["4", "You", "Level 7", "875"],
                ["5", "Ishita", "Level 7", "820"],
              ].map(([rank, name, level, xp], i) => (
                <div key={name} className={`flex items-center gap-3 rounded-lg border px-3 py-2 ${i === 3 ? "border-violet/40 bg-violet/10" : "border-line/60 bg-night-2/50"}`}>
                  <span className={`w-5 text-center text-xs font-bold ${rank === "1" ? "text-amber" : "text-faint"}`}>{rank}</span>
                  <span className="flex h-7 w-7 items-center justify-center rounded-full bg-violet/20 text-[10px] font-bold text-violet-3">{name[0]}</span>
                  <div className="min-w-0 flex-1"><p className="truncate text-xs font-medium text-ivory">{name}</p><p className="text-[9px] text-faint">{level}</p></div>
                  <span className="text-xs font-semibold text-ivory">{xp} XP</span>
                </div>
              ))}
            </div>
            <p className="mt-3 text-[10px] leading-relaxed text-faint">Illustrative sample data. Real rankings use only eligible XP from verified activity. Emails and IDs are never shown.</p>
          </Card>
        </div>
      </section>

      {/* Analytics preview */}
      <section className="border-t border-white/[0.06] py-20">
        <div className="mx-auto max-w-6xl px-4 sm:px-6">
          <div className="grid gap-8 lg:grid-cols-[1fr_1.1fr] lg:items-center">
            <Card className="order-2 p-5 lg:order-1">
              <div className="flex items-center justify-between"><p className="text-sm font-semibold">Readiness analytics</p><Badge tone="amber">Sample preview</Badge></div>
              <div className="mt-4 flex items-center gap-5">
                <div className="relative flex h-28 w-28 shrink-0 items-center justify-center">
                  <svg className="h-28 w-28 -rotate-90" viewBox="0 0 120 120" aria-hidden="true">
                    <circle cx="60" cy="60" r="50" stroke="rgba(255,255,255,.07)" strokeWidth="9" fill="none" />
                    <circle cx="60" cy="60" r="50" stroke="url(#previewRing)" strokeWidth="9" fill="none" strokeLinecap="round" strokeDasharray="314" strokeDashoffset="78" />
                    <defs><linearGradient id="previewRing" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stopColor="#22d3ee" /><stop offset="100%" stopColor="#8b5cf6" /></linearGradient></defs>
                  </svg>
                  <div className="absolute text-center"><p className="text-2xl font-bold">76</p><p className="text-[9px] uppercase tracking-wider text-faint">Readiness</p></div>
                </div>
                <div className="flex-1 space-y-2.5">
                  {[["Accuracy", "82%", 82], ["Category coverage", "67%", 67], ["Consistency", "71%", 71], ["Recent performance", "79%", 79]].map(([label, val, width]) => (
                    <div key={String(label)}>
                      <div className="flex justify-between text-[10px]"><span className="text-muted">{label}</span><span className="text-ivory">{val}</span></div>
                      <div className="mt-0.5 h-1.5 overflow-hidden rounded-full bg-white/[0.06]"><div className="h-full rounded-full bg-gradient-to-r from-violet to-cyan" style={{ width: `${width}%` }} /></div>
                    </div>
                  ))}
                </div>
              </div>
              <p className="mt-4 text-[10px] leading-relaxed text-faint">Preparation indicator only, using a documented weighting. Not a prediction or guarantee of placement. Your real score appears only when enough data exists.</p>
            </Card>
            <div className="order-1 lg:order-2">
              <p className="text-[10px] font-bold uppercase tracking-[0.22em] text-cyan">Readiness analytics</p>
              <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">Know what to practise next.</h2>
              <p className="mt-4 text-sm leading-relaxed text-muted">See your accuracy over time, category-wise scores, strongest and weakest areas, session duration and streak history. Every number comes from your saved practice records.</p>
              <ul className="mt-5 space-y-2 text-sm text-muted">
                {["Category-level weakness detection", "Weekly practice and accuracy trend", "Transparent readiness formula", "Honest “not enough data yet” states"].map((item) => (
                  <li key={item} className="flex items-start gap-2"><Icon name="check" size={15} className="mt-0.5 shrink-0 text-mint" /> {item}</li>
                ))}
              </ul>
            </div>
          </div>
        </div>
      </section>

      {/* Pricing */}
      <section id="pricing" className="border-t border-white/[0.06] py-20">
        <div className="mx-auto max-w-5xl px-4 sm:px-6">
          <SectionIntro eyebrow="Plans" title="Start free. Upgrade when it helps." copy="Core practice, account security and your existing results are never locked behind a paywall." />
          <div className="mt-10 grid gap-4 md:grid-cols-2">
            <Card className="p-6">
              <Badge tone="neutral">Free</Badge>
              <p className="mt-3 text-3xl font-bold">₹0</p>
              <p className="text-xs text-faint">forever</p>
              <ul className="mt-5 space-y-2 text-sm text-muted">
                {["Selected practice questions", "Daily quests and weekly challenge", "XP, levels and streaks", "Basic readiness analytics", "Weekly leaderboard", "Mock interview practice (limited)"].map((f) => (
                  <li key={f} className="flex gap-2"><Icon name="check" size={15} className="mt-px shrink-0 text-mint" /> {f}</li>
                ))}
              </ul>
              <Link to="/signup" className="mt-6 block"><Button variant="secondary" className="w-full">Create free account</Button></Link>
            </Card>
            <Card className="glow-violet relative overflow-hidden p-6">
              <div className="absolute right-0 top-0 rounded-bl-xl bg-violet/20 px-3 py-1 text-[9px] font-bold uppercase tracking-wider text-violet-3">Planned</div>
              <Badge tone="violet">Arena Pro</Badge>
              <p className="mt-3 text-3xl font-bold">₹199 <span className="text-sm font-normal text-faint">/month</span></p>
              <p className="text-xs text-faint">Proposed launch price · configurable</p>
              <ul className="mt-5 space-y-2 text-sm text-muted">
                {["Full practice library including premium questions", "More mock interview sessions", "Advanced analytics and extended history", "Custom practice plans", "Premium challenge packs"].map((f) => (
                  <li key={f} className="flex gap-2"><Icon name="check" size={15} className="mt-px shrink-0 text-violet-2" /> {f}</li>
                ))}
              </ul>
              <Link to="/billing" className="mt-6 block"><Button variant="outline" className="w-full">View plan status</Button></Link>
              <p className="mt-3 text-center text-[10px] text-faint">Payments are coming soon. No payment can be taken today.</p>
            </Card>
          </div>
        </div>
      </section>

      {/* FAQ */}
      <section className="border-t border-white/[0.06] py-20">
        <div className="mx-auto max-w-3xl px-4 sm:px-6">
          <SectionIntro eyebrow="FAQ" title="Straight answers" copy="Clarity matters more than marketing promises." />
          <div className="mt-8 divide-y divide-line/60 rounded-2xl border border-line/70 bg-panel/40">
            {faqs.map((faq) => (
              <details key={faq.q} className="group px-5 py-4">
                <summary className="flex cursor-pointer list-none items-center justify-between gap-4 text-sm font-medium text-ivory">
                  {faq.q}
                  <span className="shrink-0 text-faint transition-transform group-open:rotate-45"><Icon name="close" size={14} className="rotate-45" /></span>
                </summary>
                <p className="mt-2.5 text-xs leading-relaxed text-muted">{faq.a}</p>
              </details>
            ))}
          </div>
        </div>
      </section>

      {/* Final CTA */}
      <section className="border-t border-white/[0.06] py-20">
        <div className="mx-auto max-w-4xl px-4 sm:px-6">
          <div className="relative overflow-hidden rounded-3xl border border-violet/30 bg-gradient-to-br from-violet/20 via-panel to-cyan/[0.06] p-8 text-center sm:p-12">
            <div className="absolute inset-0 grid-lines opacity-40" aria-hidden="true" />
            <div className="relative">
              <p className="text-[10px] font-bold uppercase tracking-[0.22em] text-violet-3">Your next interview starts here</p>
              <h2 className="mx-auto mt-3 max-w-2xl text-3xl font-bold tracking-tight sm:text-4xl">Build the confidence that comes from reps.</h2>
              <p className="mx-auto mt-3 max-w-xl text-sm leading-relaxed text-muted">Create a free account, complete a first session, and see your streak, XP and readiness start from real data.</p>
              <div className="mt-7 flex flex-col justify-center gap-3 sm:flex-row">
                <Link to="/signup"><Button size="lg">Start Today&apos;s Challenge <Icon name="arrow" size={17} /></Button></Link>
                <Link to="/login"><Button size="lg" variant="secondary">I already have an account</Button></Link>
              </div>
              <p className="mt-4 text-[10px] text-faint">Independent preparation tool. No placement guarantees. Sample answers should be adapted to your real experience.</p>
            </div>
          </div>
        </div>
      </section>
    </div>
  );
}

function SectionIntro({ eyebrow, title, copy }: { eyebrow: string; title: string; copy: string }) {
  return (
    <div className="max-w-2xl">
      <p className="text-[10px] font-bold uppercase tracking-[0.22em] text-violet-2">{eyebrow}</p>
      <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">{title}</h2>
      <p className="mt-3 text-sm leading-relaxed text-muted">{copy}</p>
    </div>
  );
}

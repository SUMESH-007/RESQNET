import { useEffect, useRef, useState } from "react";
import { Link, NavLink, Outlet, useLocation, useNavigate } from "react-router-dom";
import { useAuth } from "../lib/auth";
import { Avatar, Badge, Logo, cn } from "./ui";
import { Icon } from "./icons";

const mainNav = [
  { to: "/dashboard", label: "Dashboard", icon: "dashboard" },
  { to: "/practice", label: "Practice Arena", icon: "swords" },
  { to: "/mock-interview", label: "Mock Interviews", icon: "mic" },
  { to: "/coding", label: "Coding Challenges", icon: "terminal" },
  { to: "/aptitude", label: "Aptitude Arena", icon: "calculator" },
  { to: "/communication", label: "Communication Lab", icon: "message" },
];
const progressNav = [
  { to: "/quests", label: "Daily Quests", icon: "quest" },
  { to: "/leaderboard", label: "Leaderboard", icon: "trophy" },
  { to: "/achievements", label: "Achievements", icon: "award" },
  { to: "/analytics", label: "Progress Analytics", icon: "chart" },
];
const accountNav = [
  { to: "/profile", label: "Profile & Settings", icon: "user" },
  { to: "/billing", label: "Subscription & Billing", icon: "card" },
  { to: "/help", label: "Help & Support", icon: "help" },
];

function NavSection({ title, items, onNavigate }: { title: string; items: typeof mainNav; onNavigate: () => void }) {
  return (
    <div>
      <p className="mb-2 px-3 text-[10px] font-bold uppercase tracking-[0.18em] text-faint">{title}</p>
      <nav className="space-y-0.5" aria-label={title}>
        {items.map((item) => (
          <NavLink key={item.to} to={item.to} onClick={onNavigate}
            className={({ isActive }) => cn(
              "flex items-center gap-2.5 rounded-lg px-3 py-2 text-[13px] font-medium transition-colors",
              isActive ? "bg-violet/15 text-violet-3 shadow-[inset_2px_0_0_0_#8b5cf6]" : "text-muted hover:bg-white/[0.04] hover:text-ivory",
            )}>
            <Icon name={item.icon} size={16} />
            {item.label}
          </NavLink>
        ))}
      </nav>
    </div>
  );
}

export function AppLayout() {
  const { user, logout } = useAuth();
  const [open, setOpen] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const location = useLocation();
  const navigate = useNavigate();
  const menuRef = useRef<HTMLDivElement>(null);

  useEffect(() => { setOpen(false); setMenuOpen(false); }, [location.pathname]);
  useEffect(() => {
    const handler = (e: MouseEvent) => { if (menuRef.current && !menuRef.current.contains(e.target as Node)) setMenuOpen(false); };
    document.addEventListener("mousedown", handler);
    return () => document.removeEventListener("mousedown", handler);
  }, []);

  async function handleLogout() {
    await logout();
    navigate("/");
  }

  const sidebar = (
    <div className="flex h-full flex-col gap-6 overflow-y-auto px-3 pb-5 pt-5">
      <div className="px-2"><Logo /></div>
      <div className="space-y-6">
        <NavSection title="Train" items={mainNav} onNavigate={() => setOpen(false)} />
        <NavSection title="Progress" items={progressNav} onNavigate={() => setOpen(false)} />
        <NavSection title="Account" items={accountNav} onNavigate={() => setOpen(false)} />
        {user?.role === "admin" && (
          <div>
            <p className="mb-2 px-3 text-[10px] font-bold uppercase tracking-[0.18em] text-faint">Operations</p>
            <NavLink to="/admin" onClick={() => setOpen(false)}
              className={({ isActive }) => cn("flex items-center gap-2.5 rounded-lg px-3 py-2 text-[13px] font-medium", isActive ? "bg-cyan/10 text-cyan" : "text-muted hover:bg-white/[0.04] hover:text-ivory")}>
              <Icon name="shield" size={16} /> Admin
            </NavLink>
          </div>
        )}
      </div>
      <div className="mt-auto rounded-xl border border-violet/25 bg-gradient-to-br from-violet/15 to-transparent p-3">
        <div className="flex items-center gap-2 text-xs font-semibold text-violet-3"><Icon name="bolt" size={14} /> Arena Pro</div>
        <p className="mt-1.5 text-[11px] leading-relaxed text-muted">More practice and deeper analytics are planned. Payments are not live yet.</p>
        <Link to="/billing" className="mt-2.5 inline-flex text-[11px] font-semibold text-violet-2 hover:text-violet-3">See plans →</Link>
      </div>
    </div>
  );

  return (
    <div className="min-h-screen">
      <aside className="fixed inset-y-0 left-0 z-30 hidden w-60 border-r border-line/60 bg-night-2/80 backdrop-blur-xl lg:block">
        {sidebar}
      </aside>
      {open && (
        <div className="fixed inset-0 z-50 lg:hidden">
          <div className="absolute inset-0 bg-night/80 backdrop-blur-sm" onClick={() => setOpen(false)} aria-hidden="true" />
          <aside className="animate-fade absolute inset-y-0 left-0 w-72 border-r border-line bg-night-2 shadow-2xl">
            <button onClick={() => setOpen(false)} className="absolute right-3 top-4 rounded-lg p-2 text-muted hover:bg-white/5" aria-label="Close navigation"><Icon name="close" size={18} /></button>
            {sidebar}
          </aside>
        </div>
      )}
      <div className="lg:pl-60">
        <header className="sticky top-0 z-20 border-b border-line/60 bg-night/80 backdrop-blur-xl">
          <div className="flex h-14 items-center gap-3 px-4 sm:px-6">
            <button onClick={() => setOpen(true)} className="rounded-lg p-1.5 text-muted hover:bg-white/5 hover:text-ivory lg:hidden" aria-label="Open navigation"><Icon name="menu" size={20} /></button>
            <Link to="/dashboard" className="lg:hidden"><Logo compact /></Link>
            <div className="hidden items-center gap-2 text-xs text-muted sm:flex">
              <span className="h-1.5 w-1.5 rounded-full bg-mint shadow-[0_0_8px_rgba(52,211,153,0.8)]" />
              Practice mode · India (IST)
            </div>
            <div className="ml-auto flex items-center gap-2">
              <Link to="/practice" className="hidden items-center gap-1.5 rounded-lg border border-violet/30 bg-violet/10 px-3 py-1.5 text-xs font-semibold text-violet-3 hover:bg-violet/20 sm:inline-flex">
                <Icon name="play" size={13} /> Start practising
              </Link>
              <div className="relative" ref={menuRef}>
                <button onClick={() => setMenuOpen((v) => !v)} className="flex items-center gap-2 rounded-full border border-line bg-panel/80 p-1 pr-2.5 text-xs font-medium text-ivory hover:border-line-bright" aria-haspopup="menu" aria-expanded={menuOpen}>
                  <Avatar name={user?.displayName ?? "Arena Player"} size={26} />
                  <span className="hidden max-w-28 truncate sm:block">{user?.displayName}</span>
                  <Icon name="arrow" size={12} className="rotate-90 text-faint" />
                </button>
                {menuOpen && (
                  <div role="menu" className="surface animate-rise absolute right-0 mt-2 w-56 rounded-xl p-1.5 shadow-2xl">
                    <div className="border-b border-line/60 px-3 py-2">
                      <p className="truncate text-xs font-semibold text-ivory">{user?.displayName}</p>
                      <p className="truncate text-[11px] text-faint">{user?.email}</p>
                    </div>
                    <Link role="menuitem" to="/profile" className="mt-1 flex items-center gap-2 rounded-lg px-3 py-2 text-xs text-muted hover:bg-white/5 hover:text-ivory"><Icon name="user" size={14} /> Profile and settings</Link>
                    <Link role="menuitem" to="/profile#security" className="flex items-center gap-2 rounded-lg px-3 py-2 text-xs text-muted hover:bg-white/5 hover:text-ivory"><Icon name="shield" size={14} /> Account security</Link>
                    {user?.role === "admin" && <Link role="menuitem" to="/admin" className="flex items-center gap-2 rounded-lg px-3 py-2 text-xs text-cyan hover:bg-cyan/10"><Icon name="shield" size={14} /> Admin dashboard</Link>}
                    <button role="menuitem" onClick={handleLogout} className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-xs text-muted hover:bg-rose/10 hover:text-rose"><Icon name="logout" size={14} /> Sign out</button>
                  </div>
                )}
              </div>
            </div>
          </div>
        </header>
        {!user?.emailVerified && (
          <div className="border-b border-amber/25 bg-amber/[0.07] px-4 py-2 text-center text-[11px] text-amber sm:px-6">
            Your email is not verified yet. <Link to="/verify-email" className="font-semibold underline underline-offset-2">Verify your email</Link> to secure account recovery.
          </div>
        )}
        <main className="mx-auto w-full max-w-7xl px-4 py-6 sm:px-6 sm:py-8">
          <Outlet />
        </main>
      </div>
    </div>
  );
}

export function PageHeader({ eyebrow, title, description, actions }: { eyebrow?: string; title: string; description?: string; actions?: React.ReactNode }) {
  return (
    <div className="mb-6 flex flex-col justify-between gap-4 sm:flex-row sm:items-end">
      <div>
        {eyebrow && <p className="mb-1 text-[10px] font-bold uppercase tracking-[0.22em] text-violet-2">{eyebrow}</p>}
        <h1 className="text-2xl font-bold tracking-tight text-ivory sm:text-[28px]">{title}</h1>
        {description && <p className="mt-1.5 max-w-2xl text-sm leading-relaxed text-muted">{description}</p>}
      </div>
      {actions && <div className="flex shrink-0 flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

export function PublicHeader() {
  const [open, setOpen] = useState(false);
  return (
    <header className="sticky top-0 z-40 border-b border-white/[0.06] bg-night/75 backdrop-blur-xl">
      <div className="mx-auto flex h-16 max-w-6xl items-center justify-between px-4 sm:px-6">
        <Logo />
        <nav className="hidden items-center gap-6 text-sm text-muted md:flex" aria-label="Main navigation">
          <a href="/#how-it-works" className="hover:text-ivory">How it works</a>
          <a href="/#categories" className="hover:text-ivory">Practice</a>
          <a href="/#pricing" className="hover:text-ivory">Pricing</a>
          <Link to="/resources/hr-interview-preparation" className="hover:text-ivory">Resources</Link>
          <Link to="/contact" className="hover:text-ivory">Help</Link>
        </nav>
        <div className="hidden items-center gap-2 md:flex">
          <Link to="/login" className="rounded-lg px-3 py-2 text-sm font-medium text-muted hover:text-ivory">Log in</Link>
          <Link to="/signup" className="rounded-lg bg-gradient-to-b from-violet to-[#7c3aed] px-4 py-2 text-sm font-semibold text-white shadow-[0_10px_30px_-14px_rgba(139,92,246,0.9)] hover:from-violet-2">Start free</Link>
        </div>
        <button className="rounded-lg p-2 text-muted md:hidden" onClick={() => setOpen((v) => !v)} aria-label="Toggle menu" aria-expanded={open}>
          <Icon name={open ? "close" : "menu"} size={20} />
        </button>
      </div>
      {open && (
        <div className="animate-fade border-t border-line/60 bg-night-2 px-4 py-4 md:hidden">
          <div className="flex flex-col gap-1 text-sm text-muted">
            <a href="/#how-it-works" className="rounded-lg px-3 py-2 hover:bg-white/5">How it works</a>
            <a href="/#categories" className="rounded-lg px-3 py-2 hover:bg-white/5">Practice</a>
            <a href="/#pricing" className="rounded-lg px-3 py-2 hover:bg-white/5">Pricing</a>
            <Link to="/resources/interview-questions" className="rounded-lg px-3 py-2 hover:bg-white/5">Resources</Link>
            <Link to="/contact" className="rounded-lg px-3 py-2 hover:bg-white/5">Help</Link>
            <div className="mt-2 grid grid-cols-2 gap-2">
              <Link to="/login" className="rounded-lg border border-line px-3 py-2 text-center font-semibold text-ivory">Log in</Link>
              <Link to="/signup" className="rounded-lg bg-violet px-3 py-2 text-center font-semibold text-white">Sign up free</Link>
            </div>
          </div>
        </div>
      )}
    </header>
  );
}

export function PublicLayout() {
  return (
    <div className="flex min-h-screen flex-col">
      <PublicHeader />
      <main className="flex-1"><Outlet /></main>
      <Footer />
    </div>
  );
}

export function Footer() {
  return (
    <footer className="border-t border-white/[0.06] bg-night-2/50">
      <div className="mx-auto max-w-6xl px-4 py-12 sm:px-6">
        <div className="grid gap-10 md:grid-cols-[1.4fr_1fr_1fr_1fr]">
          <div>
            <Logo />
            <p className="mt-3 max-w-xs text-xs leading-relaxed text-muted">A gamified placement-preparation tool for students and fresh graduates. Practise, track progress and build interview confidence.</p>
            <p className="mt-4 text-[11px] leading-relaxed text-faint">Interview Arena is an independent preparation tool. It does not guarantee employment, interview success or placement.</p>
          </div>
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-ivory">Product</p>
            <ul className="mt-3 space-y-2 text-xs text-muted">
              <li><a href="/#categories" className="hover:text-ivory">Practice categories</a></li>
              <li><a href="/#pricing" className="hover:text-ivory">Plans</a></li>
              <li><Link to="/signup" className="hover:text-ivory">Create a free account</Link></li>
              <li><Link to="/login" className="hover:text-ivory">Sign in</Link></li>
            </ul>
          </div>
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-ivory">Resources</p>
            <ul className="mt-3 space-y-2 text-xs text-muted">
              <li><Link to="/resources/interview-questions" className="hover:text-ivory">Interview questions</Link></li>
              <li><Link to="/resources/hr-interview-preparation" className="hover:text-ivory">HR preparation</Link></li>
              <li><Link to="/resources/aptitude-preparation" className="hover:text-ivory">Aptitude preparation</Link></li>
              <li><Link to="/resources/technical-interview-preparation" className="hover:text-ivory">Technical preparation</Link></li>
            </ul>
          </div>
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-ivory">Company</p>
            <ul className="mt-3 space-y-2 text-xs text-muted">
              <li><Link to="/help" className="hover:text-ivory">Contact and support</Link></li>
              <li><Link to="/terms" className="hover:text-ivory">Terms of Service</Link></li>
              <li><Link to="/privacy" className="hover:text-ivory">Privacy Policy</Link></li>
              <li><Link to="/refund-policy" className="hover:text-ivory">Refund and Cancellation</Link></li>
              <li><Link to="/disclaimer" className="hover:text-ivory">Educational disclaimer</Link></li>
            </ul>
          </div>
        </div>
        <div className="mt-10 flex flex-col justify-between gap-2 border-t border-line/50 pt-5 text-[11px] text-faint sm:flex-row">
          <p>© {new Date().getFullYear()} Interview Arena. All practice content is original study material.</p>
          <p>Made for learners in India · English · INR (₹)</p>
        </div>
      </div>
    </footer>
  );
}

export function EmailVerifiedBadge({ verified }: { verified: boolean }) {
  return verified ? <Badge tone="mint"><Icon name="check" size={10} /> Verified</Badge> : <Badge tone="amber">Unverified</Badge>;
}

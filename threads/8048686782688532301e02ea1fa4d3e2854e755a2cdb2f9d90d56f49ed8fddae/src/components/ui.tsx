import {
  createContext, useCallback, useContext, useEffect, useId, useRef, useState,
  type ButtonHTMLAttributes, type InputHTMLAttributes, type ReactNode, type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from "react";
import { createPortal } from "react-dom";
import { Link } from "react-router-dom";
import { Icon } from "./icons";

export function cn(...parts: Array<string | false | null | undefined>): string {
  return parts.filter(Boolean).join(" ");
}

/* ---------------------------------- Logo --------------------------------- */

export function Logo({ compact = false }: { compact?: boolean }) {
  return (
    <Link to="/" className="group inline-flex items-center gap-2.5" aria-label="Interview Arena home">
      <span className="relative flex h-9 w-9 items-center justify-center rounded-xl bg-gradient-to-br from-violet to-violet-2 text-white shadow-[0_0_24px_-4px_rgba(139,92,246,0.8)]">
        <Icon name="swords" size={19} />
        <span className="absolute -right-0.5 -top-0.5 h-2 w-2 rounded-full bg-cyan shadow-[0_0_8px_rgba(34,211,238,0.9)]" />
      </span>
      {!compact && (
        <span className="text-[17px] font-bold tracking-tight text-ivory">
          Interview <span className="text-violet-2">Arena</span>
        </span>
      )}
    </Link>
  );
}

/* --------------------------------- Button -------------------------------- */

type ButtonVariant = "primary" | "secondary" | "ghost" | "outline" | "danger";
type ButtonSize = "sm" | "md" | "lg";

const buttonVariants: Record<ButtonVariant, string> = {
  primary:
    "bg-gradient-to-b from-violet to-[#7c3aed] text-white shadow-[0_10px_30px_-14px_rgba(139,92,246,0.95)] hover:from-violet-2 hover:to-violet disabled:opacity-50",
  secondary: "bg-panel-2 text-ivory border border-line hover:border-violet/60 hover:bg-panel-3",
  ghost: "text-muted hover:bg-white/5 hover:text-ivory",
  outline: "border border-violet/40 text-violet-3 hover:bg-violet/10 hover:border-violet/70",
  danger: "bg-rose/15 text-rose border border-rose/40 hover:bg-rose/25",
};
const buttonSizes: Record<ButtonSize, string> = {
  sm: "h-8 px-3 text-xs gap-1.5 rounded-lg",
  md: "h-10 px-4 text-sm gap-2 rounded-xl",
  lg: "h-12 px-6 text-[15px] gap-2 rounded-xl",
};

export function Button({
  variant = "primary", size = "md", loading = false, className, children, disabled, ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: ButtonVariant; size?: ButtonSize; loading?: boolean }) {
  return (
    <button
      className={cn(
        "inline-flex select-none items-center justify-center font-semibold transition-all duration-150 disabled:cursor-not-allowed disabled:opacity-60",
        buttonVariants[variant], buttonSizes[size], className,
      )}
      disabled={disabled || loading}
      {...props}
    >
      {loading && <Spinner className="h-4 w-4" />}
      {children}
    </button>
  );
}

export function Spinner({ className }: { className?: string }) {
  return <span className={cn("inline-block animate-spin rounded-full border-2 border-white/25 border-t-white", className ?? "h-4 w-4")} aria-hidden="true" />;
}

/* ---------------------------------- Card --------------------------------- */

export function Card({ className, children, id }: { className?: string; children: ReactNode; id?: string }) {
  return <div id={id} className={cn("surface rounded-2xl", className)}>{children}</div>;
}

export function CardHeader({ title, subtitle, action, icon }: { title: string; subtitle?: string; action?: ReactNode; icon?: string }) {
  return (
    <div className="flex items-start justify-between gap-3 border-b border-line/70 px-5 py-4">
      <div className="flex min-w-0 items-start gap-3">
        {icon && (
          <span className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-violet/12 text-violet-2">
            <Icon name={icon} size={16} />
          </span>
        )}
        <div className="min-w-0">
          <h2 className="truncate text-sm font-semibold text-ivory">{title}</h2>
          {subtitle && <p className="mt-0.5 text-xs text-muted">{subtitle}</p>}
        </div>
      </div>
      {action}
    </div>
  );
}

/* --------------------------------- Badge --------------------------------- */

type Tone = "violet" | "cyan" | "mint" | "amber" | "rose" | "neutral";
const toneClasses: Record<Tone, string> = {
  violet: "bg-violet/15 text-violet-3 border-violet/30",
  cyan: "bg-cyan/10 text-cyan border-cyan/25",
  mint: "bg-mint/10 text-mint border-mint/25",
  amber: "bg-amber/10 text-amber border-amber/25",
  rose: "bg-rose/10 text-rose border-rose/25",
  neutral: "bg-white/5 text-muted border-line",
};

export function Badge({ children, tone = "neutral", className }: { children: ReactNode; tone?: Tone; className?: string }) {
  return <span className={cn("inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wider", toneClasses[tone], className)}>{children}</span>;
}

export function DifficultyBadge({ difficulty }: { difficulty: string }) {
  const tone: Tone = difficulty === "beginner" ? "mint" : difficulty === "intermediate" ? "amber" : "rose";
  return <Badge tone={tone}>{difficulty}</Badge>;
}

/* -------------------------------- Progress ------------------------------- */

export function Progress({ value, max = 100, className, tone = "violet", label }: {
  value: number; max?: number; className?: string; tone?: "violet" | "cyan" | "mint" | "amber" | "rose"; label?: string;
}) {
  const pct = max > 0 ? Math.max(0, Math.min(100, (value / max) * 100)) : 0;
  const colors = { violet: "from-violet to-violet-2", cyan: "from-cyan to-[#67e8f9]", mint: "from-mint to-[#6ee7b7]", amber: "from-amber to-[#fcd34d]", rose: "from-rose to-[#fda4af]" };
  return (
    <div className={cn("h-2 w-full overflow-hidden rounded-full bg-white/[0.06]", className)}
      role="progressbar" aria-valuenow={Math.round(pct)} aria-valuemin={0} aria-valuemax={100} aria-label={label ?? "Progress"}>
      <div className={cn("h-full rounded-full bg-gradient-to-r transition-[width] duration-700 ease-out", colors[tone])} style={{ width: `${pct}%` }} />
    </div>
  );
}

/* -------------------------------- Form fields ---------------------------- */

export function Field({ label, htmlFor, error, hint, children, optional }: {
  label: string; htmlFor: string; error?: string; hint?: string; children: ReactNode; optional?: boolean;
}) {
  return (
    <div>
      <label htmlFor={htmlFor} className="mb-1.5 flex items-baseline justify-between text-xs font-semibold text-ivory/90">
        <span>{label}</span>
        {optional && <span className="text-[10px] font-normal uppercase tracking-wide text-faint">Optional</span>}
      </label>
      {children}
      {error ? <p className="mt-1.5 text-xs text-rose" role="alert">{error}</p> : hint ? <p className="mt-1.5 text-xs text-faint">{hint}</p> : null}
    </div>
  );
}

const controlClasses = "w-full rounded-xl border border-line bg-night-2/90 px-3.5 py-2.5 text-sm text-ivory placeholder:text-faint transition-colors focus:border-violet focus:outline-none focus:ring-2 focus:ring-violet/25 disabled:opacity-60";

export function Input({ label, error, hint, optional, className, id, ...props }: InputHTMLAttributes<HTMLInputElement> & { label?: string; error?: string; hint?: string; optional?: boolean }) {
  const autoId = useId();
  const inputId = id ?? autoId;
  const input = <input id={inputId} className={cn(controlClasses, error && "border-rose/60", className)} aria-invalid={Boolean(error)} {...props} />;
  return label ? <Field label={label} htmlFor={inputId} error={error} hint={hint} optional={optional}>{input}</Field> : input;
}

export function Textarea({ label, error, hint, optional, className, id, ...props }: TextareaHTMLAttributes<HTMLTextAreaElement> & { label?: string; error?: string; hint?: string; optional?: boolean }) {
  const autoId = useId();
  const inputId = id ?? autoId;
  const input = <textarea id={inputId} className={cn(controlClasses, "min-h-28 resize-y leading-relaxed", error && "border-rose/60", className)} aria-invalid={Boolean(error)} {...props} />;
  return label ? <Field label={label} htmlFor={inputId} error={error} hint={hint} optional={optional}>{input}</Field> : input;
}

export function Select({ label, error, hint, optional, className, id, children, ...props }: SelectHTMLAttributes<HTMLSelectElement> & { label?: string; error?: string; hint?: string; optional?: boolean }) {
  const autoId = useId();
  const inputId = id ?? autoId;
  const input = <select id={inputId} className={cn(controlClasses, "appearance-none bg-[url('data:image/svg+xml;utf8,<svg xmlns=%22http://www.w3.org/2000/svg%22 width=%2216%22 height=%2216%22 fill=%22none%22 stroke=%22%2398a3c6%22 stroke-width=%222%22><path d=%22M4 6l4 4 4-4%22/></svg>')] bg-[right_0.85rem_center] bg-no-repeat pr-9", className)} {...props}>{children}</select>;
  return label ? <Field label={label} htmlFor={inputId} error={error} hint={hint} optional={optional}>{input}</Field> : input;
}

export function Toggle({ checked, onChange, label, description, disabled }: { checked: boolean; onChange: (next: boolean) => void; label: string; description?: string; disabled?: boolean }) {
  return (
    <label className="flex cursor-pointer items-start justify-between gap-4 rounded-xl border border-line/70 bg-night-2/60 px-4 py-3">
      <span>
        <span className="block text-sm font-medium text-ivory">{label}</span>
        {description && <span className="mt-0.5 block text-xs text-muted">{description}</span>}
      </span>
      <button
        type="button" role="switch" aria-checked={checked} aria-label={label} disabled={disabled}
        onClick={() => onChange(!checked)}
        className={cn("relative mt-0.5 h-6 w-11 shrink-0 rounded-full border transition-colors", checked ? "border-violet bg-violet/80" : "border-line-bright bg-white/5")}
      >
        <span className={cn("absolute top-0.5 h-4.5 w-4.5 rounded-full bg-white shadow transition-transform", checked ? "translate-x-5.5" : "translate-x-0.5")} style={{ height: 18, width: 18, transform: checked ? "translateX(22px)" : "translateX(2px)" }} />
      </button>
    </label>
  );
}

/* --------------------------------- Dialog -------------------------------- */

export function Dialog({ open, onClose, title, description, children, footer, wide = false }: {
  open: boolean; onClose: () => void; title: string; description?: string;
  children?: ReactNode; footer?: ReactNode; wide?: boolean;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const titleId = useId();
  useEffect(() => {
    if (!open) return;
    const previous = document.activeElement as HTMLElement | null;
    const onKey = (e: KeyboardEvent) => { if (e.key === "Escape") onClose(); };
    document.addEventListener("keydown", onKey);
    document.body.style.overflow = "hidden";
    setTimeout(() => ref.current?.querySelector<HTMLElement>("button, input, textarea, select, a")?.focus(), 20);
    return () => {
      document.removeEventListener("keydown", onKey);
      document.body.style.overflow = "";
      previous?.focus();
    };
  }, [open, onClose]);

  if (!open) return null;
  return createPortal(
    <div className="fixed inset-0 z-[100] flex items-end justify-center p-0 sm:items-center sm:p-4" role="presentation">
      <div className="absolute inset-0 bg-night/80 backdrop-blur-sm" onClick={onClose} aria-hidden="true" />
      <div ref={ref} role="dialog" aria-modal="true" aria-labelledby={titleId}
        className={cn("surface animate-rise relative max-h-[92vh] w-full overflow-y-auto rounded-t-2xl sm:rounded-2xl", wide ? "sm:max-w-3xl" : "sm:max-w-lg")}>
        <div className="flex items-start justify-between gap-4 border-b border-line/70 px-5 py-4">
          <div>
            <h2 id={titleId} className="text-base font-semibold text-ivory">{title}</h2>
            {description && <p className="mt-1 text-xs leading-relaxed text-muted">{description}</p>}
          </div>
          <button onClick={onClose} aria-label="Close dialog" className="rounded-lg p-1.5 text-muted hover:bg-white/5 hover:text-ivory">
            <Icon name="close" size={18} />
          </button>
        </div>
        <div className="px-5 py-4">{children}</div>
        {footer && <div className="flex flex-wrap justify-end gap-2 border-t border-line/70 px-5 py-4">{footer}</div>}
      </div>
    </div>,
    document.body,
  );
}

/* --------------------------------- Toast --------------------------------- */

interface Toast { id: number; message: string; tone: "success" | "error" | "info" }
const ToastContext = createContext<{ toast: (message: string, tone?: Toast["tone"]) => void } | null>(null);

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);
  const counter = useRef(0);
  const toast = useCallback((message: string, tone: Toast["tone"] = "info") => {
    const id = ++counter.current;
    setToasts((prev) => [...prev, { id, message, tone }]);
    setTimeout(() => setToasts((prev) => prev.filter((t) => t.id !== id)), 4500);
  }, []);
  return (
    <ToastContext.Provider value={{ toast }}>
      {children}
      <div className="pointer-events-none fixed bottom-4 right-4 z-[200] flex w-[min(92vw,380px)] flex-col gap-2" aria-live="polite">
        {toasts.map((t) => (
          <div key={t.id} className={cn("animate-rise pointer-events-auto flex items-start gap-2.5 rounded-xl border px-4 py-3 text-sm shadow-2xl backdrop-blur",
            t.tone === "success" ? "border-mint/40 bg-[#0d2a23]/95 text-mint" : t.tone === "error" ? "border-rose/40 bg-[#2b121b]/95 text-rose" : "border-line-bright bg-panel/95 text-ivory")}>
            <Icon name={t.tone === "success" ? "check" : t.tone === "error" ? "close" : "sparkles"} size={16} className="mt-0.5 shrink-0" />
            <span className="leading-snug">{t.message}</span>
            <button className="ml-auto shrink-0 opacity-60 hover:opacity-100" aria-label="Dismiss notification" onClick={() => setToasts((prev) => prev.filter((x) => x.id !== t.id))}>
              <Icon name="close" size={14} />
            </button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

export function useToast() {
  const ctx = useContext(ToastContext);
  if (!ctx) throw new Error("useToast must be used inside ToastProvider");
  return ctx.toast;
}

/* ----------------------------- States / misc ----------------------------- */

export function Skeleton({ className }: { className?: string }) {
  return <div className={cn("animate-pulse rounded-lg bg-white/[0.06]", className)} aria-hidden="true" />;
}

export function PageSkeleton() {
  return (
    <div className="space-y-5" aria-busy="true" aria-label="Loading content">
      <Skeleton className="h-8 w-56" />
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {Array.from({ length: 4 }).map((_, i) => <Skeleton key={i} className="h-28" />)}
      </div>
      <div className="grid gap-4 lg:grid-cols-3">
        <Skeleton className="h-64 lg:col-span-2" />
        <Skeleton className="h-64" />
      </div>
    </div>
  );
}

export function EmptyState({ icon = "sparkles", title, description, action }: { icon?: string; title: string; description: string; action?: ReactNode }) {
  return (
    <div className="flex flex-col items-center justify-center px-6 py-12 text-center">
      <span className="mb-4 flex h-12 w-12 items-center justify-center rounded-2xl border border-violet/25 bg-violet/10 text-violet-2">
        <Icon name={icon} size={22} />
      </span>
      <h3 className="text-base font-semibold text-ivory">{title}</h3>
      <p className="mt-1.5 max-w-sm text-sm leading-relaxed text-muted">{description}</p>
      {action && <div className="mt-5">{action}</div>}
    </div>
  );
}

export function ErrorState({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div className="surface rounded-2xl p-6 text-center" role="alert">
      <Icon name="flag" size={22} className="mx-auto text-rose" />
      <p className="mt-3 text-sm text-ivory">{message}</p>
      <div className="mt-4 flex justify-center gap-2">
        <Button variant="secondary" size="sm" onClick={onRetry ?? (() => window.location.reload())}><Icon name="refresh" size={14} /> Try again</Button>
        <Link to="/help" className="inline-flex h-8 items-center rounded-lg px-3 text-xs font-semibold text-muted hover:text-ivory">Get help</Link>
      </div>
    </div>
  );
}

export function StatCard({ icon, label, value, sub, tone = "violet", href }: {
  icon: string; label: string; value: ReactNode; sub?: ReactNode; tone?: Tone; href?: string;
}) {
  const inner = (
    <>
      <div className="flex items-center justify-between">
        <span className={cn("flex h-8 w-8 items-center justify-center rounded-lg border", toneClasses[tone])}><Icon name={icon} size={15} /></span>
        {href && <Icon name="arrow" size={15} className="text-faint transition-transform group-hover:translate-x-0.5 group-hover:text-violet-2" />}
      </div>
      <p className="mt-4 text-2xl font-bold tracking-tight text-ivory">{value}</p>
      <p className="mt-0.5 text-xs font-medium text-muted">{label}</p>
      {sub && <p className="mt-1 text-[11px] text-faint">{sub}</p>}
    </>
  );
  const base = "surface group rounded-2xl p-4 transition-colors";
  return href
    ? <Link to={href} className={cn(base, "block hover:border-violet/40")}>{inner}</Link>
    : <div className={base}>{inner}</div>;
}

export function Tabs<T extends string>({ tabs, value, onChange, label }: {
  tabs: Array<{ value: T; label: string; count?: number }>; value: T; onChange: (v: T) => void; label: string;
}) {
  return (
    <div role="tablist" aria-label={label} className="inline-flex flex-wrap gap-1 rounded-xl border border-line bg-night-2/70 p-1">
      {tabs.map((tab) => (
        <button key={tab.value} role="tab" aria-selected={value === tab.value} onClick={() => onChange(tab.value)}
          className={cn("rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors", value === tab.value ? "bg-violet/20 text-violet-3" : "text-muted hover:text-ivory")}>
          {tab.label}{tab.count !== undefined ? ` (${tab.count})` : ""}
        </button>
      ))}
    </div>
  );
}

export function Avatar({ name, size = 36 }: { name: string; size?: number }) {
  const initials = name.trim().split(/\s+/).slice(0, 2).map((p) => p[0]?.toUpperCase() ?? "").join("") || "IA";
  return (
    <span className="inline-flex shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-violet to-[#4f46e5] font-bold text-white ring-1 ring-white/10"
      style={{ width: size, height: size, fontSize: size * 0.34 }} aria-hidden="true">
      {initials}
    </span>
  );
}

export function Callout({ tone = "violet", title, children }: { tone?: "violet" | "cyan" | "amber" | "rose" | "mint"; title?: string; children: ReactNode }) {
  const colors = {
    violet: "border-violet/30 bg-violet/[0.07] text-violet-3",
    cyan: "border-cyan/25 bg-cyan/[0.06] text-cyan",
    amber: "border-amber/30 bg-amber/[0.06] text-amber",
    rose: "border-rose/30 bg-rose/[0.06] text-rose",
    mint: "border-mint/30 bg-mint/[0.06] text-mint",
  };
  return (
    <div className={cn("rounded-xl border px-4 py-3 text-xs leading-relaxed", colors[tone])}>
      {title && <p className="mb-1 font-semibold">{title}</p>}
      <div className="text-muted">{children}</div>
    </div>
  );
}

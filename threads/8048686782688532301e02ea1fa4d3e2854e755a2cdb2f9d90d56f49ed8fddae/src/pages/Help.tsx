import { useState } from "react";
import { Link } from "react-router-dom";
import { api, ApiError, errorMessage } from "../lib/api";
import { useAuth } from "../lib/auth";
import { useSeo } from "../lib/hooks";
import { PageHeader } from "../components/Layout";
import { Button, Callout, Card, CardHeader, Input, Textarea, useToast } from "../components/ui";
import { Icon } from "../components/icons";

const faqs = [
  { q: "Why was my XP not added?", a: "XP is awarded by the server only when a session is completed and saved. If the session is abandoned, unanswered, or already completed, no additional XP is granted. Duplicate reward requests are rejected by the ledger’s unique keys." },
  { q: "Why does my readiness say not enough data?", a: "Readiness needs at least 10 answered questions across 2 categories. This prevents an unreliable score from a single lucky session. The analytics page lists exactly what is missing." },
  { q: "How are written answers scored?", a: "A transparent rubric checks expected-point keyword coverage (60%), answer depth (20%) and clarity/structure (20%). It is automated practice feedback, not a professional or AI-certified evaluation. Suggested answers must be adapted to your real experience." },
  { q: "Why can’t I upgrade to Pro?", a: "Payments are not live. The merchant account, checkout and webhooks must be configured and tested before any payment can be accepted. A button click cannot grant premium." },
  { q: "How do I hide myself from the leaderboard?", a: "Open Profile and Settings, then set Leaderboard visibility to Private. Your display name and XP will no longer appear in public rankings. Your email was never shown." },
  { q: "Why didn’t I receive a verification email?", a: "Transactional email delivery is not configured in this MVP. In local development the verification token is shown on-screen; in production, email verification remains pending until a provider is connected. The app remains usable." },
  { q: "Can I delete my account?", a: "Yes. Profile and Settings → Delete account. You must confirm with your password and type DELETE. This permanently removes your profile, answers, sessions, XP, achievements and streaks." },
  { q: "Does this guarantee a placement?", a: "No. Interview Arena is an independent preparation tool. Nothing here guarantees employment, interview success or placement." },
];

export default function Help() {
  useSeo({ title: "Help and Support — Interview Arena", description: "Get help with practice sessions, XP, readiness, privacy and your account.", noindex: true });
  const { user } = useAuth();
  const [email, setEmail] = useState(user?.email ?? "");
  const [subject, setSubject] = useState("");
  const [message, setMessage] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});
  const [sending, setSending] = useState(false);
  const [sent, setSent] = useState(false);
  const toast = useToast();

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setSending(true); setFields({});
    try {
      await api("/support", { method: "POST", body: { email, subject, message } });
      setSent(true);
      setSubject(""); setMessage("");
      toast("Support request recorded. Check the Help page for common answers.", "success");
    } catch (err) {
      if (err instanceof ApiError && err.fields) setFields(err.fields);
      toast(errorMessage(err), "error");
    } finally { setSending(false); }
  }

  return (
    <div className="space-y-6">
      <PageHeader eyebrow="Help and Support" title="Stuck? Start here."
        description="Most questions are about scoring, XP fairness, readiness and privacy. If you still need help, send a request." />

      <div className="grid gap-5 lg:grid-cols-[1.4fr_1fr]">
        <Card>
          <CardHeader title="Frequently asked questions" icon="help" />
          <div className="divide-y divide-line/50">
            {faqs.map((f) => (
              <details key={f.q} className="group px-5 py-3.5">
                <summary className="flex cursor-pointer list-none items-center justify-between gap-4 text-xs font-medium text-ivory">{f.q}<Icon name="close" size={13} className="shrink-0 rotate-45 text-faint transition-transform group-open:rotate-0" /></summary>
                <p className="mt-2 text-[11px] leading-relaxed text-muted">{f.a}</p>
              </details>
            ))}
          </div>
        </Card>

        <div className="space-y-4">
          <Card>
            <CardHeader title="Contact support" subtitle="Recorded in the support queue" icon="message" />
            <form onSubmit={submit} className="space-y-3.5 p-5">
              {sent && <Callout tone="mint" title="Request recorded">Your message is in the support queue. Replies require a configured support email, which is not set up yet.</Callout>}
              <Input label="Reply email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} error={fields.email} required />
              <Input label="Subject" value={subject} onChange={(e) => setSubject(e.target.value)} error={fields.subject} required maxLength={120} placeholder="What do you need help with?" />
              <Textarea label="Message" value={message} onChange={(e) => setMessage(e.target.value)} error={fields.message} required maxLength={4000} rows={5} placeholder="Include what you tried and what happened. Do not include passwords." />
              <Button type="submit" loading={sending} className="w-full">Send request</Button>
              <p className="text-[10px] leading-relaxed text-faint">Never send passwords or payment details. Support contact details are placeholders until the business owner supplies them.</p>
            </form>
          </Card>
          <Callout tone="violet" title="Need a human response?">
            A monitored support inbox and response times must be configured before launch. For now, this form stores your request for review by the operator.
          </Callout>
          <Card className="p-5">
            <h2 className="text-sm font-semibold">Legal and trust</h2>
            <div className="mt-3 grid gap-2 text-xs">
              {[["privacy", "Privacy Policy"], ["terms", "Terms of Service"], ["refund-policy", "Refund and Cancellation"], ["disclaimer", "Educational Disclaimer"]].map(([to, label]) => (
                <Link key={to} to={`/${to}`} className="flex items-center justify-between rounded-lg border border-line bg-night-2/40 px-3 py-2 text-muted hover:border-line-bright hover:text-ivory">{label}<Icon name="arrow" size={12} /></Link>
              ))}
            </div>
          </Card>
        </div>
      </div>
    </div>
  );
}

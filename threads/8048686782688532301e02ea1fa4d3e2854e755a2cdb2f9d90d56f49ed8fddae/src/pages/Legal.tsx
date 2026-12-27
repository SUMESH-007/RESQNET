import { useState, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { api, ApiError, errorMessage } from "../lib/api";
import { useAuth } from "../lib/auth";
import { useSeo } from "../lib/hooks";
import { Button, Callout, Card, Input, Textarea, useToast, Badge } from "../components/ui";
import { Icon } from "../components/icons";

const PLACEHOLDER = "[TO BE SUPPLIED BY THE BUSINESS OWNER]";

function LegalShell({ title, updated, children }: { title: string; updated: string; children: ReactNode }) {
  return (
    <div className="mx-auto max-w-3xl px-4 py-12 sm:px-6">
      <Badge tone="amber">Draft template · placeholders must be completed</Badge>
      <h1 className="mt-4 text-3xl font-bold tracking-tight">{title}</h1>
      <p className="mt-2 text-xs text-faint">Last updated: {updated} · Written for an India-first product. Legal review is recommended before launch.</p>
      <div className="mt-8 space-y-7 text-sm leading-relaxed text-muted">{children}</div>
      <div className="mt-10 rounded-xl border border-line bg-panel/50 p-4 text-[11px] leading-relaxed text-faint">
        Identity and contact placeholders in this document have not been fabricated. Replace {PLACEHOLDER} with real business details before collecting payments or operating publicly.
      </div>
    </div>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return <section><h2 className="text-base font-semibold text-ivory">{title}</h2><div className="mt-2 space-y-2">{children}</div></section>;
}

export function TermsPage() {
  useSeo({ title: "Terms of Service — Interview Arena", description: "Terms governing the use of Interview Arena.", path: "/terms" });
  return (
    <LegalShell title="Terms of Service" updated="18 October 2026">
      <Section title="1. Who we are">
        <p>Interview Arena is an independent online interview-preparation tool for students and job seekers. The operating entity is {PLACEHOLDER}, with registered address {PLACEHOLDER}. Contact: {PLACEHOLDER}.</p>
      </Section>
      <Section title="2. Acceptance">
        <p>By creating an account or using the service, you agree to these Terms and the Privacy Policy. If you do not agree, do not use the service. You must be at least 13 years old; users under 18 should use the service with a guardian’s involvement.</p>
      </Section>
      <Section title="3. Accounts">
        <p>You are responsible for the accuracy of your account information and for keeping your password confidential. Do not share your account or attempt to access another user’s private practice history. Notify the operator if you believe your account is compromised.</p>
      </Section>
      <Section title="4. Practice content and feedback">
        <p>Questions and sample answers are original study material. They are not real employer interviews and do not represent any employer’s actual process. Automated written-answer feedback uses keyword and structure checks. It is not a professional assessment, and it may miss valid answers or reward incomplete ones.</p>
      </Section>
      <Section title="5. No placement guarantee">
        <p>Interview Arena does not guarantee employment, an internship, interview success, a salary or placement. Readiness scores are preparation indicators only, not predictions. Decisions about hiring belong solely to employers.</p>
      </Section>
      <Section title="6. Acceptable use">
        <p>You must not attempt to manipulate XP, achievements, leaderboards or subscription state; scrape or republish the question bank; upload malicious content; impersonate another person; or interfere with the service. We may suspend accounts that abuse the service or compromise its integrity.</p>
      </Section>
      <Section title="7. Payments">
        <p>Paid plans are not currently live. No payment is collected. If paid plans are introduced, prices, billing intervals, cancellation and refund terms will be shown before purchase, and payments will be processed by a compliant third-party provider. No raw card details are stored by Interview Arena.</p>
      </Section>
      <Section title="8. Availability and changes">
        <p>The service is provided on an as-available basis. Features may change, and practice content may be corrected or removed. We may suspend the service for maintenance or security. Material changes to these Terms will be communicated through the product or by email where possible.</p>
      </Section>
      <Section title="9. Limitation of liability">
        <p>To the extent permitted by applicable law, the operator is not liable for indirect or consequential loss arising from use of the service, including lost opportunities or employment outcomes. Nothing in these Terms excludes liability that cannot lawfully be excluded.</p>
      </Section>
      <Section title="10. Governing law">
        <p>These Terms are intended to be governed by the laws of India, with jurisdiction in {PLACEHOLDER}. This placeholder must be completed and reviewed by a qualified adviser.</p>
      </Section>
    </LegalShell>
  );
}

export function PrivacyPage() {
  useSeo({ title: "Privacy Policy — Interview Arena", description: "What Interview Arena collects, how it is used, and your choices.", path: "/privacy" });
  return (
    <LegalShell title="Privacy Policy" updated="18 October 2026">
      <Section title="1. Data we collect">
        <p>Account data: email address, display name, salted password hash, email verification status and authentication session records. Profile data you choose to provide: education level, degree, graduation year, target role, experience level, preparation goal, preferred categories, avatar URL and notification/privacy settings.</p>
        <p>Practice data: practice sessions, question attempts, submitted answers, scores, automated feedback, XP ledger entries, achievements, quests and streak records. Support messages you submit. Minimal rate-limiting records and audit logs for security and integrity.</p>
      </Section>
      <Section title="2. What we do not collect">
        <p>We do not collect payment card details, government identifiers, biometric data, precise location, contacts or social profiles. We do not use invasive monitoring or third-party advertising trackers in this MVP. Voice input, where supported by your browser, is handled by the browser; Interview Arena does not store audio.</p>
      </Section>
      <Section title="3. Why we use data">
        <p>To authenticate you, save practice progress, calculate XP, levels, streaks, quests, achievements and analytics, display leaderboards according to your privacy choice, respond to support requests, prevent abuse and maintain service security.</p>
      </Section>
      <Section title="4. Legal basis and consent">
        <p>Processing is based on your use of the service and, where required, consent for optional profile details. You can skip onboarding questions, change preferences, make your leaderboard private, or delete your account.</p>
      </Section>
      <Section title="5. Visibility">
        <p>Practice history and analytics are private to your account. Public leaderboards show only display name, level, period XP and achievement count for profiles set to public. Email addresses and internal account IDs are never shown. Administrative views are restricted to authorised operators.</p>
      </Section>
      <Section title="6. Storage and security">
        <p>Data is stored in a server-side SQL database hosted by our infrastructure provider. Passwords are stored as salted PBKDF2 hashes. Session cookies are HttpOnly, SameSite=Lax and Secure on HTTPS. Server-side authorization checks protect user-owned records, and privileged changes are audited. No system is perfectly secure; report suspected issues to {PLACEHOLDER}.</p>
      </Section>
      <Section title="7. Retention and deletion">
        <p>Account and practice data is retained while your account is active. You can delete your account in Profile and Settings; this removes your profile, sessions, answers, XP ledger, achievements, streaks and subscription record. Support and security logs may be retained for a limited period where needed for abuse prevention or legal obligations.</p>
      </Section>
      <Section title="8. Sharing">
        <p>We do not sell personal data. Data may be processed by infrastructure providers strictly to operate the service, or disclosed where required by law. No third-party marketing or advertising sharing is configured in this MVP.</p>
      </Section>
      <Section title="9. Your rights">
        <p>Subject to applicable law, you may access, correct, export or delete your data and withdraw optional consents. Use Profile and Settings or contact {PLACEHOLDER}. You may also complain to the relevant data-protection authority in your jurisdiction.</p>
      </Section>
      <Section title="10. Children">
        <p>The service is intended for users aged 13 and above. Users under 18 should use it with the involvement of a parent or guardian.</p>
      </Section>
    </LegalShell>
  );
}

export function RefundPage() {
  useSeo({ title: "Refund and Cancellation Policy — Interview Arena", description: "Refund and cancellation terms while payments remain disabled.", path: "/refund-policy" });
  return (
    <LegalShell title="Refund and Cancellation Policy" updated="18 October 2026">
      <Section title="Current status: no payments">
        <p>Interview Arena does not currently accept payments. No subscription can be purchased, no card details are collected and no charge can arise from this website. Any payment button or plan label describes a proposed future plan, not a live offer.</p>
      </Section>
      <Section title="When payments launch">
        <p>Before live payments begin, this policy must be completed with the operating entity, payment provider, billing cycle, cancellation method, refund eligibility, processing time and grievance contact. Those details are {PLACEHOLDER}.</p>
        <p>Planned principles: free features and access to your existing results remain available without payment; cancelling a paid plan stops future renewals; refunds are handled according to the provider’s process and applicable consumer law; failed payments are handled by the provider’s retry or grace process, if enabled.</p>
      </Section>
      <Section title="Cancellation of your account">
        <p>You can stop using the service and delete your account at any time. Account deletion is not a payment cancellation mechanism where a live subscription exists; a future paid plan will include a separate cancellation workflow.</p>
      </Section>
      <Section title="Contact">
        <p>Billing and refund questions: {PLACEHOLDER}. Do not send card numbers or passwords by email.</p>
      </Section>
    </LegalShell>
  );
}

export function DisclaimerPage() {
  useSeo({ title: "Educational Disclaimer — Interview Arena", description: "Important limitations of Interview Arena's practice content and feedback.", path: "/disclaimer" });
  return (
    <LegalShell title="Educational Disclaimer" updated="18 October 2026">
      <Section title="Independent preparation tool">
        <p>Interview Arena is an independent educational tool. It is not affiliated with, endorsed by or sponsored by any employer, college, university, recruitment platform or certification body. Any resemblance between practice questions and a specific employer’s process is coincidental.</p>
      </Section>
      <Section title="No outcome guarantee">
        <p>Using this service does not guarantee an interview call, internship, job offer, salary, promotion or placement. Readiness scores, accuracy and leaderboard positions are preparation indicators only. They are not predictions of hiring outcomes.</p>
      </Section>
      <Section title="Automated feedback limitations">
        <p>Written-answer feedback is generated by deterministic keyword and structure rules. It is labelled as automated practice feedback. It is not a professional evaluation, a human review, or an AI-certified assessment. It can miss correct ideas expressed differently, and it cannot judge tone, confidence, accent, personality, emotion or real-world suitability.</p>
      </Section>
      <Section title="No code execution">
        <p>Coding exercises are reasoning and pseudocode activities. Code is not compiled or executed on the server, and hidden test suites are not run. A secure execution sandbox is not part of this MVP.</p>
      </Section>
      <Section title="Sample answers">
        <p>Suggested answers are illustrations, not scripts. Do not memorise or present fabricated experience. Adapt examples to real projects, decisions and outcomes. Misrepresenting your experience in a real interview is your responsibility and may have consequences.</p>
      </Section>
      <Section title="Careers and financial advice">
        <p>Career recommendations and quest suggestions are generic practice guidance, not professional career, legal, financial or mental-health advice.</p>
      </Section>
    </LegalShell>
  );
}

export function ContactPage() {
  useSeo({ title: "Contact Interview Arena", description: "Contact the Interview Arena team or send a support request.", path: "/contact" });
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
      setSent(true); setSubject(""); setMessage("");
      toast("Your message has been recorded.", "success");
    } catch (err) {
      if (err instanceof ApiError && err.fields) setFields(err.fields);
      toast(errorMessage(err), "error");
    } finally { setSending(false); }
  }

  return (
    <div className="mx-auto max-w-3xl px-4 py-12 sm:px-6">
      <h1 className="text-3xl font-bold tracking-tight">Contact and support</h1>
      <p className="mt-2 max-w-xl text-sm text-muted">Send a support request, or review the legal pages for data and policy information.</p>
      <div className="mt-6 grid gap-4 sm:grid-cols-2">
        <Card className="p-5">
          <h2 className="text-sm font-semibold">Business contact details</h2>
          <dl className="mt-3 space-y-2 text-xs">
            <div><dt className="text-faint">Operating entity</dt><dd className="text-muted">{PLACEHOLDER}</dd></div>
            <div><dt className="text-faint">Support email</dt><dd className="text-muted">{PLACEHOLDER}</dd></div>
            <div><dt className="text-faint">Registered address</dt><dd className="text-muted">{PLACEHOLDER}</dd></div>
            <div><dt className="text-faint">Grievance officer</dt><dd className="text-muted">{PLACEHOLDER}</dd></div>
          </dl>
          <Callout tone="amber" title="Placeholders are intentional">
            We do not fabricate a legal identity, address or email. These must be supplied and reviewed before public launch.
          </Callout>
        </Card>
        <Card className="p-5">
          <h2 className="text-sm font-semibold">Send a message</h2>
          {sent && <div className="mt-2"><Callout tone="mint">Your support request has been recorded. Replies require a configured support inbox.</Callout></div>}
          <form onSubmit={submit} className="mt-3 space-y-3">
            <Input label="Your email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} error={fields.email} required />
            <Input label="Subject" value={subject} onChange={(e) => setSubject(e.target.value)} error={fields.subject} required maxLength={120} />
            <Textarea label="Message" value={message} onChange={(e) => setMessage(e.target.value)} error={fields.message} required maxLength={4000} rows={4} />
            <Button type="submit" loading={sending} className="w-full">Send message</Button>
            <p className="text-[10px] leading-relaxed text-faint">Do not include passwords or payment details.</p>
          </form>
        </Card>
      </div>
      <div className="mt-6 flex flex-wrap gap-3 text-xs text-violet-2">
        <Link to="/privacy" className="underline-offset-2 hover:underline">Privacy Policy</Link>
        <Link to="/terms" className="underline-offset-2 hover:underline">Terms of Service</Link>
        <Link to="/disclaimer" className="underline-offset-2 hover:underline">Disclaimer</Link>
        <Link to="/help" className="flex items-center gap-1 underline-offset-2 hover:underline"><Icon name="help" size={12} /> In-app help</Link>
      </div>
    </div>
  );
}

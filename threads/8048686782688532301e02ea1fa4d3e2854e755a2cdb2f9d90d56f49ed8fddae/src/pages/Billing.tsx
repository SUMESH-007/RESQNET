import { Link } from "react-router-dom";
import { useApi, useSeo, formatInr } from "../lib/hooks";
import { PageHeader } from "../components/Layout";
import { Badge, Button, Callout, Card, CardHeader, PageSkeleton } from "../components/ui";
import { Icon } from "../components/icons";

interface Entitlement {
  premium: boolean;
  plan: string;
  status: string;
  productId: string | null;
  currentPeriodEnd: string | null;
  autoRenewing: boolean;
  cancelAtPeriodEnd: boolean;
  lastVerifiedAt: string | null;
}

interface PlanOffer {
  id: "monthly" | "yearly";
  productId: string;
  name: string;
  priceInr: number;
  interval: "month" | "year";
  introPriceInr: number | null;
  introMonths: number;
  introEligible: boolean;
  pricePerMonthInr?: number;
  note: string;
}

interface BillingData {
  plans: PlanOffer[];
  packageName: string;
  entitlement: Entitlement;
  verificationConfigured: boolean;
  storePricing: { note: string };
  paymentsLive: boolean;
}

const PLAY_SUBSCRIPTIONS = "https://play.google.com/store/account/subscriptions";

export default function Billing() {
  useSeo({ title: "Arena Pro subscription — Interview Arena", noindex: true });
  const { data, loading, error } = useApi<BillingData>("/billing");
  const { data: history } = useApi<{ history: Array<{ plan: string; status: string; currentPeriodEnd: string | null }>; manageUrl: string }>("/billing/history");

  if (loading) return <PageSkeleton />;
  if (error || !data) {
    return (
      <Card className="p-6 text-sm text-rose">
        {error ?? "Subscription information could not be loaded."}
      </Card>
    );
  }

  const monthly = data.plans.find((plan) => plan.id === "monthly");
  const yearly = data.plans.find((plan) => plan.id === "yearly");
  const active = data.entitlement.premium;

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Arena Pro"
        title="One subscription, the whole arena"
        description="Interview Arena is subscription-only. Every practice category, mock interview, aptitude set, coding exercise and your full progress analytics are included — with no advertising anywhere."
        actions={<Link to="/profile"><Button variant="secondary">Account settings</Button></Link>}
      />

      {active ? (
        <Card className="p-6">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <Badge tone="violet">Active</Badge>
              <h2 className="mt-3 text-xl font-bold">
                {data.entitlement.productId === yearly?.productId ? "Yearly plan" : "Monthly plan"}
              </h2>
              <p className="mt-1 text-sm text-muted">
                {data.entitlement.currentPeriodEnd
                  ? `Paid through ${data.entitlement.currentPeriodEnd.slice(0, 10)}`
                  : "Your subscription is active."}
                {data.entitlement.autoRenewing ? " · renews automatically in Google Play" : " · auto-renew is off"}
              </p>
              {data.entitlement.cancelAtPeriodEnd ? (
                <p className="mt-1 text-xs text-amber">Cancelled: access ends when the paid period ends.</p>
              ) : null}
            </div>
            <a href={history?.manageUrl ?? PLAY_SUBSCRIPTIONS} target="_blank" rel="noreferrer">
              <Button variant="secondary">Manage in Google Play</Button>
            </a>
          </div>
        </Card>
      ) : (
        <Callout tone="amber" title="A subscription is required to practise">
          Your account can sign in, preview pricing, read the legal pages and contact support. Practice
          sessions, mock interviews, quests, leaderboards and analytics unlock after a verified Google Play
          subscription.
        </Callout>
      )}

      <div className="grid gap-4 md:grid-cols-2">
        {[monthly, yearly].filter(Boolean).map((plan) => {
          const offer = plan as PlanOffer;
          const isYear = offer.interval === "year";
          const intro = offer.introEligible && offer.introPriceInr;
          return (
            <Card key={offer.id} className="glow-violet relative overflow-hidden p-6">
              <Badge tone="violet">{isYear ? "Yearly" : "Monthly"}</Badge>
              <h2 className="mt-3 text-xl font-bold">{isYear ? "Arena Pro yearly" : "Arena Pro monthly"}</h2>
              <p className="mt-1 text-3xl font-bold">
                {formatInr(offer.priceInr)}
                <span className="text-sm font-normal text-faint">{isYear ? " /year" : " /month"}</span>
              </p>
              {isYear ? (
                <p className="mt-1 text-[11px] text-faint">
                  About {formatInr(offer.pricePerMonthInr ?? Math.round(offer.priceInr / 12))} per month, billed once a year.
                </p>
              ) : null}
              {intro ? (
                <p className="mt-2 rounded-lg border border-violet/30 bg-violet/[0.08] p-3 text-xs leading-relaxed text-violet-3">
                  {formatInr(offer.introPriceInr ?? 0)} for the first {offer.introMonths} month
                  {offer.introMonths === 1 ? "" : "s"}, then {formatInr(offer.priceInr)} per month. Google Play
                  applies the introductory price only if your Google account is eligible.
                </p>
              ) : (
                <p className="mt-1 text-[11px] text-faint">{offer.note}</p>
              )}
              <ul className="mt-5 space-y-2 text-sm text-muted">
                {[
                  "Full question library across all nine categories",
                  "Mock interviews, aptitude, coding reasoning and communication labs",
                  "Quests, achievements, leaderboards and full analytics",
                  "No advertising of any kind",
                ].map((line) => (
                  <li key={line} className="flex gap-2">
                    <Icon name="check" size={15} className="mt-0.5 shrink-0 text-mint" /> {line}
                  </li>
                ))}
              </ul>
              <p className="mt-5 rounded-lg border border-line bg-night-2/50 p-3 text-[10px] leading-relaxed text-faint">
                Subscriptions are purchased inside the Android app through Google Play Billing. The web app
                never collects card details and cannot start a purchase.
              </p>
            </Card>
          );
        })}
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader title="How billing works" subtitle="Google Play, verified on our server" icon="card" />
          <div className="space-y-2 p-5 text-xs leading-relaxed text-muted">
            <p>1. You subscribe in the Android app and Google Play processes the payment.</p>
            <p>2. The app sends Google&apos;s purchase token to the Interview Arena server.</p>
            <p>3. The server verifies the token with the Google Play Developer API and stores the entitlement.</p>
            <p>4. Premium unlocks only after that verification succeeds. A client-side callback alone unlocks nothing.</p>
            <p className="text-faint">
              {data.verificationConfigured
                ? "Server-side verification is configured on this deployment."
                : "Server-side verification is not configured on this deployment yet, so no purchase can complete."}
            </p>
          </div>
        </Card>

        <div className="space-y-4">
          <Card>
            <CardHeader title="Your subscription record" subtitle="From the server, not the browser" icon="layers" />
            <div className="space-y-2 p-5 text-xs text-muted">
              {history?.history?.length ? (
                history.history.map((row, index) => (
                  <p key={index}>
                    {row.plan} · {row.status}
                    {row.currentPeriodEnd ? ` · paid through ${row.currentPeriodEnd.slice(0, 10)}` : ""}
                  </p>
                ))
              ) : (
                <p>No subscription is stored for this account.</p>
              )}
              <p className="text-faint">
                Cancelling or changing plans happens in Google Play. Access continues until the paid period
                ends, and refunds or chargebacks end access immediately.
              </p>
            </div>
          </Card>
          <Callout tone="cyan" title="Prices">
            {data.storePricing.note}
          </Callout>
        </div>
      </div>
    </div>
  );
}

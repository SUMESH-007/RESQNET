import { useCallback, useEffect, useState } from "react";
import { Linking, RefreshControl, StyleSheet, Text, View } from "react-native";
import { useRouter } from "expo-router";
import {
  Badge, Body, Button, Callout, Caption, Card, Divider, Heading, KeyValue, Loading, Screen,
  SectionHeader,
} from "@/components/ui";
import { useAuth } from "@/lib/auth";
import {
  acknowledgePurchase, getBillingState, openPlaySubscriptions, purchaseSubscription,
  restorePurchases, verifyPlayPurchase, loadPlayCatalog, playErrorMessage, type PlayCatalog,
} from "@/lib/billing";
import { formatDate, formatInr } from "@/lib/format";
import { colors, font, spacing } from "@/lib/theme";
import type { BillingPlanOffer, BillingState } from "@/lib/types";

type PlanId = "monthly" | "yearly";

const WEB_ORIGIN = (process.env.EXPO_PUBLIC_API_URL ?? "").replace(/\/api$/, "");

export default function SubscribeScreen() {
  const { user, premium, entitlement, refreshEntitlement, signOut } = useAuth();
  const router = useRouter();
  const [state, setState] = useState<BillingState | null>(null);
  const [catalog, setCatalog] = useState<PlayCatalog | null>(null);
  const [selected, setSelected] = useState<PlanId>("monthly");
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [busy, setBusy] = useState<"" | "buy" | "restore">("");
  const [notice, setNotice] = useState<{ tone: "mint" | "amber" | "rose"; text: string } | null>(null);

  const load = useCallback(async (mode: "initial" | "refresh" = "initial") => {
    if (mode === "refresh") setRefreshing(true); else setLoading(true);
    try {
      const next = await getBillingState();
      setState(next);
      const catalogResult = await loadPlayCatalog(next.plans.map((plan) => plan.productId));
      setCatalog(catalogResult);
    } catch (error) {
      setNotice({ tone: "rose", text: error instanceof Error ? error.message : "Could not load the plans." });
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => { void load("initial"); }, [load]);

  async function buy(plan: BillingPlanOffer) {
    const offer = catalog?.offers[plan.productId];
    if (!offer) {
      setNotice({
        tone: "amber",
        text: catalog?.error ?? "Google Play has not returned this subscription yet. Check your connection and try again.",
      });
      return;
    }
    setBusy("buy");
    setNotice(null);
    try {
      const purchase = await purchaseSubscription(plan.productId, offer.offerToken);
      // Nothing is unlocked until the Worker has verified the token with Google.
      const verified = await verifyPlayPurchase(purchase.productId, purchase.purchaseToken);
      if (verified.entitlement.premium) {
        await acknowledgePurchase(purchase.raw);
        await refreshEntitlement();
        setNotice({ tone: "mint", text: verified.message || "Arena Pro is active." });
        router.replace("/(tabs)");
        return;
      }
      setNotice({ tone: "amber", text: verified.message || "Google Play is still processing this purchase." });
      await refreshEntitlement();
    } catch (error) {
      setNotice({ tone: "rose", text: error instanceof Error ? error.message : playErrorMessage(error) });
    } finally {
      setBusy("");
    }
  }

  async function restore() {
    setBusy("restore");
    setNotice(null);
    try {
      const result = await restorePurchases();
      await refreshEntitlement();
      setNotice({
        tone: result.entitlement.premium ? "mint" : "amber",
        text: result.message || (result.entitlement.premium ? "Subscription restored." : "No active subscription was found."),
      });
    } catch (error) {
      setNotice({ tone: "rose", text: error instanceof Error ? error.message : "Restore failed." });
    } finally {
      setBusy("");
    }
  }

  if (loading) return <Screen><Loading label="Loading plans from Google Play…" /></Screen>;

  const monthly = state?.plans.find((plan) => plan.id === "monthly");
  const yearly = state?.plans.find((plan) => plan.id === "yearly");
  const active = premium || Boolean(entitlement?.premium);

  return (
    <Screen refreshControl={
      <RefreshControl refreshing={refreshing} onRefresh={() => void load("refresh")} tintColor={colors.violet2} />
    }>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 26 }}>Arena Pro</Heading>
        <Body muted>
          Interview Arena is subscription-only. One plan unlocks every practice category, mock interview,
          aptitude set, coding exercise and your full progress analytics — with no advertising anywhere.
        </Body>
      </View>

      {notice ? <Callout tone={notice.tone}>{notice.text}</Callout> : null}

      {/* Clear "unavailable / error" state for the Google Play catalog: each status
          gets its own heading plus the concrete reason and the checks that resolve it. */}
      {!active && catalog && catalog.status !== "ok" ? (
        <Card
          tone={catalog.status === "store_unavailable" || catalog.status === "error" ? "rose" : "amber"}
          style={{ gap: spacing.xs }}
        >
          <Text style={styles.statusTitle}>
            {catalog.status === "store_unavailable"
              ? "Google Play is unavailable on this device"
              : catalog.status === "no_products"
                ? "Subscriptions are not visible to this account yet"
                : catalog.status === "no_offers"
                  ? "Google Play returned no purchasable offer"
                  : "Google Play could not be read"}
          </Text>
          <Text style={styles.statusBody}>{catalog.error}</Text>
          <Text style={styles.statusHint}>
            Buying needs a physical device with the Google Play Store, an APK built with the package id
            com.interviewarena.app, the monthly/yearly subscriptions published in Play Console with an
            active base plan, and a Google account added as a tester on a testing track. Emulators without
            the Play Store cannot query or complete purchases.
          </Text>
        </Card>
      ) : null}

      {active ? (
        <Card tone="mint" style={{ gap: spacing.sm }}>
          <Badge tone="mint">Active</Badge>
          <Heading>{entitlement?.productId === yearly?.productId ? "Yearly plan" : "Monthly plan"}</Heading>
          <Body muted>
            {entitlement?.currentPeriodEnd
              ? `Paid through ${formatDate(entitlement.currentPeriodEnd)}`
              : "Your subscription is active."}
          </Body>
          <KeyValue label="Auto-renew" value={entitlement?.autoRenewing ? "On in Google Play" : "Off"} />
          {entitlement?.cancelAtPeriodEnd ? (
            <Caption>Cancelled: access ends when the paid period ends. You can resubscribe any time.</Caption>
          ) : null}
          <Divider />
          <Button label="Continue to the app" onPress={() => router.replace("/(tabs)")} fullWidth />
          <Button
            label="Manage subscription in Google Play"
            variant="secondary"
            onPress={() => void openPlaySubscriptions()}
            fullWidth
          />
        </Card>
      ) : null}

      {!active && monthly ? (
        <PlanCard
          plan={monthly}
          selected={selected === "monthly"}
          storePrice={catalog?.offers[monthly.productId]?.displayPrice}
          onSelect={() => setSelected("monthly")}
          highlight={monthly.introEligible}
        />
      ) : null}
      {!active && yearly ? (
        <PlanCard
          plan={yearly}
          selected={selected === "yearly"}
          storePrice={catalog?.offers[yearly.productId]?.displayPrice}
          onSelect={() => setSelected("yearly")}
          highlight={false}
        />
      ) : null}

      {!active ? (
        <>
          <Card style={{ gap: spacing.md }}>
            <SectionHeader
              title="Checkout"
              subtitle="Google Play Billing · cancel any time"
            />
            <Button
              label={busy === "buy"
                ? "Waiting for Google Play…"
                : `Subscribe ${selected === "monthly" ? "monthly" : "yearly"}`}
              onPress={() => {
                const plan = selected === "monthly" ? monthly : yearly;
                if (plan) void buy(plan);
              }}
              loading={busy === "buy"}
              disabled={busy !== "" || !catalog?.offers[(selected === "monthly" ? monthly?.productId : yearly?.productId) ?? ""]}
              fullWidth
            />
            <Button
              label={busy === "restore" ? "Checking Google Play…" : "Restore purchases"}
              variant="secondary"
              onPress={() => void restore()}
              loading={busy === "restore"}
              fullWidth
            />
            {catalog && catalog.status !== "ok" ? (
              <Callout tone="amber">
                Purchases are unavailable right now — see the Google Play note above for the reason and what
                to check.
              </Callout>
            ) : null}
            <Button
              label="Check Google Play again"
              variant="ghost"
              onPress={() => void load("refresh")}
              loading={refreshing}
              fullWidth
            />
            <Caption>
              Prices shown here are the configured list prices. Google Play displays the final localised price,
              taxes and any introductory offer your Google account is eligible for before you pay.
            </Caption>
            {!state?.verificationConfigured ? (
              <Callout tone="amber">
                Server-side verification is not configured on this deployment yet, so a purchase cannot be
                completed. Set the Play service-account secret and the Play Console products first.
              </Callout>
            ) : null}
          </Card>

          <Card style={{ gap: spacing.sm }}>
            <SectionHeader title="What the subscription includes" />
            {[
              "All nine practice categories and the full question library",
              "Mock interviews, aptitude tests, coding reasoning and communication labs",
              "XP, levels, streaks, quests, achievements and leaderboards",
              "Full progress analytics and session history",
              "No advertising of any kind",
            ].map((line) => <Body muted key={line}>• {line}</Body>)}
          </Card>
        </>
      ) : null}

      <Card style={{ gap: spacing.sm }}>
        <SectionHeader title="Billing questions" />
        <Body muted>
          Subscriptions are billed by Google Play. Cancelling in the Play Store keeps access until the paid
          period ends; refunds and chargebacks end access immediately.
        </Body>
        <Button
          label="Open Google Play subscriptions"
          variant="secondary"
          onPress={() => void Linking.openURL("https://play.google.com/store/account/subscriptions")}
          fullWidth
        />
        <Button label="Privacy" variant="ghost" onPress={() => router.push("/privacy")} fullWidth />
        <Button label="Help and support" variant="ghost" onPress={() => router.push("/support")} fullWidth />
        {WEB_ORIGIN ? (
          <Button label="Terms and refund policy" variant="ghost" onPress={() => void Linking.openURL(`${WEB_ORIGIN}/terms`)} fullWidth />
        ) : null}
      </Card>

      <View style={{ gap: spacing.sm }}>
        {user ? <Caption>Signed in as {user.email}</Caption> : null}
        <Button label="Sign out" variant="ghost" onPress={() => void signOut()} />
        <Text style={styles.note}>
          The app never grants premium access itself: every protected request is checked against the
          server-side entitlement that Google Play verification produced.
        </Text>
      </View>
    </Screen>
  );
}

function PlanCard({
  plan, selected, storePrice, onSelect, highlight,
}: {
  plan: BillingPlanOffer;
  selected: boolean;
  storePrice?: string;
  onSelect: () => void;
  highlight: boolean;
}) {
  const intro = plan.introEligible && plan.introPriceInr;
  return (
    <Card tone={selected ? "violet" : "panel"} style={{ gap: spacing.sm }}>
      <SectionHeader
        title={plan.interval === "year" ? "Yearly" : "Monthly"}
        subtitle={plan.interval === "year" ? "Billed once a year" : "Billed every month"}
        action={highlight ? <Badge tone="cyan">Intro offer</Badge> : null}
      />
      <Text style={styles.price}>
        {storePrice || formatInr(plan.priceInr)}
        <Text style={styles.priceSuffix}>{plan.interval === "year" ? " / year" : " / month"}</Text>
      </Text>
      {plan.interval === "year" ? (
        <Caption>About {formatInr(plan.pricePerMonthInr ?? Math.round(plan.priceInr / 12))} per month.</Caption>
      ) : null}
      {intro ? (
        <Caption>
          {formatInr(plan.introPriceInr ?? 0)} for the first
          {plan.introMonths === 1 ? " month" : ` ${plan.introMonths} months`}, then {formatInr(plan.priceInr)} per
          month. Google Play applies this only if your account is eligible.
        </Caption>
      ) : plan.interval === "month" ? (
        <Caption>Renews every month at {formatInr(plan.priceInr)} until cancelled.</Caption>
      ) : null}
      <Button
        label={selected ? "Selected" : "Choose this plan"}
        variant={selected ? "secondary" : "ghost"}
        onPress={onSelect}
        fullWidth
      />
    </Card>
  );
}

const styles = StyleSheet.create({
  price: { color: colors.ivory, fontSize: 30, fontWeight: "800" },
  priceSuffix: { color: colors.muted, fontSize: font.small, fontWeight: "600" },
  note: { color: colors.faint, fontSize: font.tiny, lineHeight: 16 },
  statusTitle: { color: colors.ivory, fontSize: font.small, fontWeight: "700" },
  statusBody: { color: colors.muted, fontSize: font.small, lineHeight: 20 },
  statusHint: { color: colors.faint, fontSize: font.tiny, lineHeight: 16 },
});

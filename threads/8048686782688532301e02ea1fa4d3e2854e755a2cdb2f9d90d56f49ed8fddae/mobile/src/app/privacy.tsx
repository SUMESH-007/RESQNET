import { Linking, StyleSheet, Text, View } from "react-native";
import { useRouter } from "expo-router";
import { Badge, Body, Button, Callout, Caption, Card, Divider, Heading, KeyValue, Screen, SectionHeader } from "@/components/ui";
import { useAuth } from "@/lib/auth";
import { colors, font, spacing } from "@/lib/theme";

const WEB_ORIGIN = (process.env.EXPO_PUBLIC_API_URL ?? "").replace(/\/api$/, "");

export default function PrivacyScreen() {
  const { user } = useAuth();
  const router = useRouter();

  return (
    <Screen>
      <View style={{ gap: spacing.xs }}>
        <Heading style={{ fontSize: 24 }}>Privacy</Heading>
        <Body muted>What the app stores, what it never shares, and how subscription payments are handled.</Body>
      </View>

      <Callout>
        This app contains no advertising of any kind: no ad SDK, no banners, interstitials, rewarded
        videos or sponsored content. Revenue comes only from Arena Pro subscriptions.
      </Callout>

      <Card style={{ gap: spacing.sm }}>
        <SectionHeader title="Subscription payments" subtitle="Handled by Google Play" />
        <Body muted>
          Purchases are processed by Google Play Billing. The app never sees or stores your card details.
          Google Play sends the app a purchase token, the Interview Arena server verifies that token with
          the Google Play Developer API, and only then is Arena Pro unlocked for your account.
        </Body>
        <KeyValue label="Payment data seen by this app" value="None" />
        <KeyValue label="Subscription state" value="Verified and stored on the server" />
        <KeyValue label="Manage or cancel" value="Google Play → Subscriptions" />
        <Button
          label="Open Google Play subscriptions"
          variant="secondary"
          onPress={() => void Linking.openURL("https://play.google.com/store/account/subscriptions")}
          fullWidth
        />
        <Caption>
          Cancelling in Google Play keeps access until the paid period ends. Refunds and chargebacks
          revoke access as soon as Google notifies the server.
        </Caption>
      </Card>

      <Card style={{ gap: spacing.sm }}>
        <SectionHeader title="What never leaves your account" />
        <Body muted>• Your interview answers, practice history and scores are private to your account.</Body>
        <Body muted>• Nobody else receives your answers, practice history, profile details or email — the app has no advertising or analytics SDKs that could send them.</Body>
        <Body muted>• Your password is sent only to the Interview Arena server over the connection you configure.</Body>
        <Caption>Leaderboards expose only a display name, level, XP total and badge count — and only if your profile is public.</Caption>
      </Card>

      <Card style={{ gap: spacing.sm }}>
        <SectionHeader title="What is stored on this device" />
        <KeyValue label="Session tokens" value="Android keystore" />
        <KeyValue label="Subscription status cache" value="Secure device storage" />
        <KeyValue label="Practice answers" value="Server only" />
        <KeyValue label="Delete account" value="Profile and settings" />
        <Divider />
        <Caption>
          Data is sent to the API you configured at build time ({WEB_ORIGIN || "not configured"}). Session
          tokens are removed when you sign out or delete your account.
        </Caption>
      </Card>

      <Card style={{ gap: spacing.sm }}>
        <SectionHeader title="Your rights" />
        <Body muted>
          You can export nothing automatically yet, but you can delete your account and its records inside
          the app. Support requests are stored with your message so a human can reply.
        </Body>
        <Badge tone="muted">Legal pages are placeholders until reviewed</Badge>
        <Button label="Read the full privacy policy" variant="secondary" onPress={() => void Linking.openURL(`${WEB_ORIGIN}/privacy`)} fullWidth />
        <Button label="Open support form" variant="ghost" onPress={() => router.push("/support")} fullWidth />
      </Card>

      {user ? <Caption>Signed in as {user.email}</Caption> : null}
      <Text style={styles.note}>
        This screen describes the app's actual behaviour in this build. It is not legal advice, and the
        hosted legal pages must be reviewed before a public release.
      </Text>
    </Screen>
  );
}

const styles = StyleSheet.create({
  note: { color: colors.faint, fontSize: font.tiny, lineHeight: 16 },
});

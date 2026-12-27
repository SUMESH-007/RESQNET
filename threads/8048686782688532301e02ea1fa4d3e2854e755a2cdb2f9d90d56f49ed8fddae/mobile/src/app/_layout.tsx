import { useEffect } from "react";
import { StyleSheet, Text, View } from "react-native";
import { StatusBar } from "expo-status-bar";
import { Stack, useRouter, useSegments } from "expo-router";
import * as SplashScreen from "expo-splash-screen";
import { SafeAreaProvider, useSafeAreaInsets } from "react-native-safe-area-context";
import { AuthProvider, useAuth } from "@/lib/auth";
import { colors } from "@/lib/theme";

SplashScreen.preventAutoHideAsync().catch(() => { /* already hidden */ });

/** Routes a signed-out user may see. */
const AUTH_ROUTES = new Set(["index", "login", "signup", "forgot-password"]);

/**
 * Routes a signed-in but unsubscribed user may see: pricing, account management,
 * support and legal pages. Everything else is premium.
 */
const PREVIEW_ROUTES = new Set(["subscribe", "settings", "support", "privacy", "onboarding"]);

/**
 * Development-only escape hatch, set exclusively in the gitignored mobile/.env of
 * local/test builds (`EXPO_PUBLIC_DEV_OPEN_ACCESS=1`). It skips only this client
 * redirect — the user's entitlement stays `premium: false`, no PRO badge is ever
 * faked, and the Worker still independently requires DEV_OPEN_ACCESS=true,
 * ENVIRONMENT=development and an allowlisted account before serving gated data.
 * `npm run release:check` fails under RELEASE_TARGET=production if this flag is on.
 */
const DEV_OPEN_ACCESS = process.env.EXPO_PUBLIC_DEV_OPEN_ACCESS === "1";

function RootNavigator() {
  const { restoring, user, premium } = useAuth();
  const segments = useSegments();
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const top = segments[0] ?? "index";

  useEffect(() => {
    // Hold the splash until the stored session has been checked, so a signed-in
    // user never sees a flash of the welcome screen.
    if (!restoring) SplashScreen.hideAsync().catch(() => { /* nothing to hide */ });
  }, [restoring]);

  useEffect(() => {
    if (restoring) return;
    // The paywall is a product rule, not just UI: every premium endpoint also
    // answers 402 SUBSCRIPTION_REQUIRED, so skipping this redirect gains nothing
    // unless the development bypass is on. Production builds never set the flag.
    if (!user) {
      if (!AUTH_ROUTES.has(top)) router.replace("/login");
      return;
    }
    if (!premium && !DEV_OPEN_ACCESS && !PREVIEW_ROUTES.has(top)) router.replace("/subscribe");
  }, [restoring, user, premium, top, router]);

  return (
    <View style={styles.root}>
      <View style={styles.navigator}>
      <Stack
      screenOptions={{
        headerStyle: { backgroundColor: colors.night },
        headerTintColor: colors.ivory,
        headerTitleStyle: { color: colors.ivory, fontWeight: "700" },
        headerShadowVisible: false,
        contentStyle: { backgroundColor: colors.night },
        animation: "slide_from_right",
      }}
    >
      <Stack.Screen name="index" options={{ headerShown: false }} />
      <Stack.Screen name="login" options={{ title: "Log in" }} />
      <Stack.Screen name="signup" options={{ title: "Create account" }} />
      <Stack.Screen name="forgot-password" options={{ title: "Reset password" }} />
      <Stack.Screen name="onboarding" options={{ headerShown: false, gestureEnabled: false }} />
      <Stack.Screen name="(tabs)" options={{ headerShown: false }} />
      <Stack.Screen name="session/[id]" options={{ title: "Practice session", gestureEnabled: false }} />
      <Stack.Screen name="results/[id]" options={{ title: "Results", gestureEnabled: false }} />
      <Stack.Screen name="library/[category]" options={{ title: "Question library" }} />
      <Stack.Screen name="arena/mock-interview" options={{ title: "Mock interview" }} />
      <Stack.Screen name="arena/aptitude" options={{ title: "Aptitude arena" }} />
      <Stack.Screen name="arena/coding" options={{ title: "Coding reasoning" }} />
      <Stack.Screen name="arena/communication" options={{ title: "Communication lab" }} />
      <Stack.Screen name="quests" options={{ title: "Quests" }} />
      <Stack.Screen name="achievements" options={{ title: "Achievements" }} />
      <Stack.Screen name="analytics" options={{ title: "Progress analytics" }} />
      <Stack.Screen name="subscribe" options={{ title: "Arena Pro" }} />
      <Stack.Screen name="settings" options={{ title: "Profile and settings" }} />
      <Stack.Screen name="support" options={{ title: "Help and support" }} />
      <Stack.Screen name="privacy" options={{ title: "Privacy" }} />
      </Stack>
      </View>
      {/*
        The banner used to be an absolute overlay pinned to the bottom of the
        root view, which sat on top of the tab bar: in a development build the
        Home/Practice/Arena/Leaderboard/Profile tabs were covered and could not be
        tapped, making practice modes look missing. Keeping it in normal flow
        reserves its height instead, so navigation stays visible and usable.
      */}
      {DEV_OPEN_ACCESS ? (
        <View
          pointerEvents="none"
          style={[styles.devBanner, { paddingBottom: Math.max(insets.bottom, 6) }]}
        >
          <Text style={styles.devBannerText}>DEV BUILD — SUBSCRIPTION CHECKS BYPASSED</Text>
        </View>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: colors.night },
  navigator: { flex: 1 },
  devBanner: {
    paddingTop: 7,
    paddingHorizontal: 12,
    alignItems: "center",
    backgroundColor: "#FFB020",
    borderTopWidth: 2,
    borderTopColor: "#080B18",
  },
  devBannerText: {
    color: "#080B18",
    fontSize: 11,
    fontWeight: "800",
    letterSpacing: 0.8,
    textAlign: "center",
  },
});

export default function RootLayout() {
  return (
    <SafeAreaProvider>
      <AuthProvider>
        <StatusBar style="light" />
        <RootNavigator />
      </AuthProvider>
    </SafeAreaProvider>
  );
}

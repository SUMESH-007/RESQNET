import { Ionicons } from "@expo/vector-icons";
import { Redirect, Tabs } from "expo-router";
import { ActivityIndicator, StyleSheet, View } from "react-native";
import { useAuth } from "@/lib/auth";
import { colors, font } from "@/lib/theme";

/**
 * Bottom navigation: Home, Practice, Arena, Leaderboard, Profile.
 * Anything inside this group requires a signed-in, onboarded account, so the
 * guard lives here rather than in every screen.
 */
export default function TabsLayout() {
  const { user, restoring } = useAuth();
  // The tab icon colour arrives as a ColorValue; Ionicons wants a string.
  const iconColor = (value: unknown) => (typeof value === "string" ? value : colors.faint);

  if (restoring) {
    return (
      <View style={styles.loading}>
        <ActivityIndicator color={colors.violet2} />
      </View>
    );
  }
  if (!user) return <Redirect href="/login" />;
  if (!user.onboardingCompleted) return <Redirect href="/onboarding" />;

  return (
    <Tabs
      screenOptions={{
        headerStyle: { backgroundColor: colors.night },
        headerTintColor: colors.ivory,
        headerTitleStyle: { fontWeight: "700" },
        headerShadowVisible: false,
        sceneStyle: { backgroundColor: colors.night },
        tabBarStyle: {
          backgroundColor: colors.night2,
          borderTopColor: colors.line,
          height: 62,
          paddingBottom: 8,
          paddingTop: 6,
        },
        tabBarActiveTintColor: colors.violet2,
        tabBarInactiveTintColor: colors.faint,
        tabBarLabelStyle: { fontSize: font.tiny, fontWeight: "600" },
      }}
    >
      <Tabs.Screen
        name="index"
        options={{
          title: "Home",
          headerTitle: "Interview Arena",
          tabBarIcon: ({ color, size }) => <Ionicons name="home-outline" color={iconColor(color)} size={size} />,
        }}
      />
      <Tabs.Screen
        name="practice"
        options={{
          title: "Practice",
          tabBarIcon: ({ color, size }) => <Ionicons name="book-outline" color={iconColor(color)} size={size} />,
        }}
      />
      <Tabs.Screen
        name="arena"
        options={{
          title: "Arena",
          tabBarIcon: ({ color, size }) => <Ionicons name="rocket-outline" color={iconColor(color)} size={size} />,
        }}
      />
      <Tabs.Screen
        name="leaderboard"
        options={{
          title: "Leaderboard",
          tabBarIcon: ({ color, size }) => <Ionicons name="trophy-outline" color={iconColor(color)} size={size} />,
        }}
      />
      <Tabs.Screen
        name="profile"
        options={{
          title: "Profile",
          tabBarIcon: ({ color, size }) => <Ionicons name="person-outline" color={iconColor(color)} size={size} />,
        }}
      />
    </Tabs>
  );
}

const styles = StyleSheet.create({
  loading: { flex: 1, alignItems: "center", justifyContent: "center", backgroundColor: colors.night },
});

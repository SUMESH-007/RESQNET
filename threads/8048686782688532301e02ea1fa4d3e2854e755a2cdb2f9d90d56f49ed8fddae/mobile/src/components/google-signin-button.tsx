/**
 * Official "Continue with Google" button for the light-on-dark brand surface.
 *
 * Follows Google's Sign in with Google branding guidance for the light button:
 *   - white fill (#FFFFFF) with a 1px #747775 outline and 4px corner radius
 *   - the unmodified four-colour G mark, 20px, on the left
 *   - Roboto Medium label in "Google Grey" (#1F1F1F), one line, never recoloured
 *   - 48px tall so it clears Android's 48dp touch-target minimum
 * The mark itself is Google's published g-logo.png; nothing is redrawn or tinted.
 */
import { ActivityIndicator, Image, Pressable, StyleSheet, Text, View } from "react-native";
import { colors, font, spacing } from "@/lib/theme";

const GOOGLE_MARK = require("../../assets/images/google-g.png");

export function GoogleSignInButton({
  onPress,
  loading = false,
  disabled = false,
}: {
  onPress: () => void;
  loading?: boolean;
  disabled?: boolean;
}) {
  const blocked = disabled || loading;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel="Continue with Google"
      accessibilityState={{ disabled: blocked, busy: loading }}
      disabled={blocked}
      onPress={blocked ? undefined : onPress}
      android_ripple={{ color: "rgba(60,64,67,0.12)" }}
      style={({ pressed }) => [
        styles.button,
        blocked && styles.blocked,
        pressed && !blocked && styles.pressed,
      ]}
    >
      {loading ? (
        <ActivityIndicator size="small" color="#1f1f1f" />
      ) : (
        <>
          <Image
            source={GOOGLE_MARK}
            style={styles.mark}
            resizeMode="contain"
            accessibilityIgnoresInvertColors
          />
          <Text style={styles.label} numberOfLines={1}>Continue with Google</Text>
        </>
      )}
    </Pressable>
  );
}

/** Neutral "or" rule that separates Google from the email form. */
export function OrDivider({ label }: { label: string }) {
  return (
    <View style={styles.divider} accessibilityElementsHidden importantForAccessibility="no-hide-descendants">
      <View style={styles.rule} />
      <Text style={styles.dividerLabel}>{label}</Text>
      <View style={styles.rule} />
    </View>
  );
}

const styles = StyleSheet.create({
  button: {
    height: 48,
    borderRadius: 4,
    borderWidth: 1,
    borderColor: "#747775",
    backgroundColor: "#FFFFFF",
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "center",
    gap: spacing.md,
    paddingHorizontal: spacing.lg,
    overflow: "hidden",
  },
  blocked: { opacity: 0.45 },
  pressed: { opacity: 0.88 },
  mark: { width: 20, height: 20 },
  label: { color: "#1F1F1F", fontSize: 15, fontWeight: "500" },
  divider: { flexDirection: "row", alignItems: "center", gap: spacing.md },
  rule: { flex: 1, height: StyleSheet.hairlineWidth, backgroundColor: colors.line },
  dividerLabel: { color: colors.faint, fontSize: font.tiny, letterSpacing: 0.6, textTransform: "uppercase" },
});

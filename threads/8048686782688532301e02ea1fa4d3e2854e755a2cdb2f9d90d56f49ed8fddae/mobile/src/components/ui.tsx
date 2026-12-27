import type { ReactNode } from "react";
import {
  ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, TextInput, View,
  type RefreshControlProps, type StyleProp, type ViewStyle,
} from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";
import { colors, font, radius, spacing } from "@/lib/theme";

/* --------------------------------- Layout --------------------------------- */

export function Screen({
  children, scroll = true, refreshControl, padded = true, style,
}: {
  children: ReactNode;
  scroll?: boolean;
  refreshControl?: React.ReactElement<RefreshControlProps>;
  padded?: boolean;
  style?: StyleProp<ViewStyle>;
}) {
  const content = (
    <View style={[padded && { padding: spacing.lg, gap: spacing.lg }, style]}>{children}</View>
  );
  return (
    // Every screen built on `Screen` sits under a native stack/tab header, which
    // already consumes the top inset. Insetting again here pushed content down
    // by a header-height of dead space on every screen.
    <SafeAreaView style={styles.screen} edges={["left", "right"]}>
      {scroll ? (
        <ScrollView
          contentContainerStyle={{ paddingBottom: spacing.xxl }}
          keyboardShouldPersistTaps="handled"
          refreshControl={refreshControl}
        >
          {content}
        </ScrollView>
      ) : content}
    </SafeAreaView>
  );
}

export type Tone = "violet" | "mint" | "amber" | "rose" | "cyan";

const TONES: Record<Tone, ViewStyle> = {
  violet: { borderColor: "rgba(139,92,246,0.35)", backgroundColor: "rgba(139,92,246,0.08)" },
  mint: { borderColor: "rgba(52,211,153,0.35)", backgroundColor: "rgba(52,211,153,0.08)" },
  amber: { borderColor: "rgba(251,191,36,0.35)", backgroundColor: "rgba(251,191,36,0.08)" },
  rose: { borderColor: "rgba(251,113,133,0.35)", backgroundColor: "rgba(251,113,133,0.08)" },
  cyan: { borderColor: "rgba(34,211,238,0.35)", backgroundColor: "rgba(34,211,238,0.08)" },
};

export function Card({ children, style, tone }: { children: ReactNode; style?: StyleProp<ViewStyle>; tone?: "panel" | Tone }) {
  const toneStyle: ViewStyle = tone && tone !== "panel" ? TONES[tone] : { borderColor: colors.line, backgroundColor: colors.panel };
  return <View style={[styles.card, toneStyle, style]}>{children}</View>;
}

export function SectionHeader({ title, subtitle, action }: { title: string; subtitle?: string; action?: ReactNode }) {
  return (
    <View style={{ flexDirection: "row", alignItems: "flex-end", justifyContent: "space-between", gap: spacing.md }}>
      <View style={{ flex: 1 }}>
        <Text style={styles.sectionTitle}>{title}</Text>
        {subtitle ? <Text style={styles.sectionSubtitle}>{subtitle}</Text> : null}
      </View>
      {action}
    </View>
  );
}

export function Divider() {
  return <View style={{ height: StyleSheet.hairlineWidth, backgroundColor: colors.line, marginVertical: spacing.sm }} />;
}

/* --------------------------------- Text ----------------------------------- */

export function Title({ children }: { children: ReactNode }) {
  return <Text style={styles.title}>{children}</Text>;
}

export function Heading({ children, style }: { children: ReactNode; style?: StyleProp<import("react-native").TextStyle> }) {
  return <Text style={[styles.heading, style]}>{children}</Text>;
}

export function Body({ children, muted, style, numberOfLines }: { children: ReactNode; muted?: boolean; style?: StyleProp<import("react-native").TextStyle>; numberOfLines?: number }) {
  return <Text numberOfLines={numberOfLines} style={[styles.body, muted && { color: colors.muted }, style]}>{children}</Text>;
}

export function Caption({ children, style, numberOfLines }: { children: ReactNode; style?: StyleProp<import("react-native").TextStyle>; numberOfLines?: number }) {
  return <Text numberOfLines={numberOfLines} style={[styles.caption, style]}>{children}</Text>;
}

export function Label({ children }: { children: ReactNode }) {
  return <Text style={styles.sectionTitle}>{children}</Text>;
}

/* -------------------------------- Controls -------------------------------- */

export function Button({
  label, onPress, variant = "primary", loading, disabled, icon, fullWidth,
}: {
  label: string;
  onPress: () => void;
  variant?: "primary" | "secondary" | "ghost" | "danger";
  loading?: boolean;
  disabled?: boolean;
  icon?: ReactNode;
  fullWidth?: boolean;
}) {
  const isDisabled = disabled || loading;
  const palette = variant === "primary"
    ? { backgroundColor: colors.violet }
    : variant === "danger"
      ? { backgroundColor: "rgba(251,113,133,0.16)", borderWidth: 1, borderColor: colors.rose }
      : variant === "secondary"
        ? { backgroundColor: colors.panel2, borderWidth: 1, borderColor: colors.lineBright }
        : { backgroundColor: "transparent" };
  const textColor = variant === "danger" ? colors.rose : variant === "primary" ? colors.ivory : colors.violet3;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled: Boolean(isDisabled), busy: Boolean(loading) }}
      onPress={isDisabled ? undefined : onPress}
      style={({ pressed }) => [
        styles.button,
        palette,
        fullWidth && { alignSelf: "stretch" },
        isDisabled && { opacity: 0.5 },
        pressed && !isDisabled && { opacity: 0.85 },
      ]}
    >
      {loading ? <ActivityIndicator size="small" color={textColor} /> : icon}
      <Text style={[styles.buttonLabel, { color: textColor }]}>{label}</Text>
    </Pressable>
  );
}

export function Input({
  label, value, onChangeText, placeholder, secureTextEntry, keyboardType, autoCapitalize,
  multiline, error, hint, maxLength, autoComplete, editable = true,
}: {
  label?: string;
  value: string;
  onChangeText: (value: string) => void;
  placeholder?: string;
  secureTextEntry?: boolean;
  keyboardType?: "default" | "email-address" | "numeric" | "number-pad";
  autoCapitalize?: "none" | "sentences" | "words";
  multiline?: boolean;
  error?: string;
  hint?: string;
  maxLength?: number;
  autoComplete?: "email" | "password" | "name" | "off";
  editable?: boolean;
}) {
  return (
    <View style={{ gap: spacing.xs }}>
      {label ? <Text style={styles.inputLabel}>{label}</Text> : null}
      <TextInput
        value={value}
        onChangeText={onChangeText}
        placeholder={placeholder}
        placeholderTextColor={colors.faint}
        secureTextEntry={secureTextEntry}
        keyboardType={keyboardType}
        autoCapitalize={autoCapitalize ?? "none"}
        autoCorrect={false}
        multiline={multiline}
        maxLength={maxLength}
        autoComplete={autoComplete}
        editable={editable}
        style={[
          styles.input,
          multiline && { minHeight: 120, textAlignVertical: "top" },
          error && { borderColor: colors.rose },
          !editable && { opacity: 0.6 },
        ]}
      />
      {error ? <Text style={{ color: colors.rose, fontSize: font.tiny }}>{error}</Text> : null}
      {!error && hint ? <Text style={{ color: colors.faint, fontSize: font.tiny }}>{hint}</Text> : null}
    </View>
  );
}

export function Badge({ children, tone = "violet" }: { children: ReactNode; tone?: Tone | "muted" }) {
  const map = {
    violet: { backgroundColor: "rgba(139,92,246,0.18)", color: colors.violet3 },
    mint: { backgroundColor: "rgba(52,211,153,0.16)", color: colors.mint },
    amber: { backgroundColor: "rgba(251,191,36,0.16)", color: colors.amber },
    rose: { backgroundColor: "rgba(251,113,133,0.16)", color: colors.rose },
    cyan: { backgroundColor: "rgba(34,211,238,0.16)", color: colors.cyan },
    muted: { backgroundColor: "rgba(152,163,198,0.14)", color: colors.muted },
  } as const;
  const palette = map[tone];
  return (
    <View style={{ backgroundColor: palette.backgroundColor, paddingHorizontal: spacing.sm, paddingVertical: 3, borderRadius: radius.pill, alignSelf: "flex-start" }}>
      <Text style={{ color: palette.color, fontSize: font.tiny, fontWeight: "700", textTransform: "uppercase", letterSpacing: 0.6 }}>{children}</Text>
    </View>
  );
}

export function ProgressBar({ percent, tone = "violet" }: { percent: number; tone?: "violet" | "mint" | "amber" }) {
  const clamped = Math.max(0, Math.min(100, percent));
  const fill = tone === "mint" ? colors.mint : tone === "amber" ? colors.amber : colors.violet;
  return (
    <View style={{ height: 8, borderRadius: radius.pill, backgroundColor: colors.panel3, overflow: "hidden" }}>
      <View style={{ width: `${clamped}%`, height: "100%", backgroundColor: fill }} />
    </View>
  );
}

export function Segmented<T extends string>({
  options, value, onChange,
}: { options: Array<{ value: T; label: string }>; value: T; onChange: (value: T) => void }) {
  return (
    <View style={{ flexDirection: "row", backgroundColor: colors.panel2, borderRadius: radius.pill, padding: 4, gap: 4 }}>
      {options.map((option) => {
        const active = option.value === value;
        return (
          <Pressable
            key={option.value}
            accessibilityRole="button"
            accessibilityState={{ selected: active }}
            onPress={() => onChange(option.value)}
            style={{
              flex: 1, paddingVertical: 8, borderRadius: radius.pill, alignItems: "center",
              backgroundColor: active ? colors.violet : "transparent",
            }}
          >
            <Text style={{ color: active ? colors.ivory : colors.muted, fontSize: font.small, fontWeight: "600" }}>{option.label}</Text>
          </Pressable>
        );
      })}
    </View>
  );
}

export function Chip({ label, active, onPress }: { label: string; active?: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ selected: Boolean(active) }}
      onPress={onPress}
      style={{
        paddingHorizontal: spacing.md, paddingVertical: 8, borderRadius: radius.pill,
        borderWidth: 1, borderColor: active ? colors.violet : colors.line,
        backgroundColor: active ? "rgba(139,92,246,0.18)" : colors.panel2,
      }}
    >
      <Text style={{ color: active ? colors.violet3 : colors.muted, fontSize: font.small, fontWeight: "600" }}>{label}</Text>
    </Pressable>
  );
}

export function ListRow({
  title, subtitle, right, onPress, tone,
}: { title: string; subtitle?: string; right?: ReactNode; onPress?: () => void; tone?: "default" | "danger" }) {
  const content = (
    <View style={{ flexDirection: "row", alignItems: "center", gap: spacing.md, paddingVertical: spacing.md }}>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={{ color: tone === "danger" ? colors.rose : colors.ivory, fontSize: font.body, fontWeight: "600" }}>{title}</Text>
        {subtitle ? <Text style={{ color: colors.muted, fontSize: font.small }}>{subtitle}</Text> : null}
      </View>
      {right}
    </View>
  );
  if (!onPress) return content;
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => (pressed ? { opacity: 0.7 } : null)}>
      {content}
    </Pressable>
  );
}

/* --------------------------------- States --------------------------------- */

export function Loading({ label = "Loading…" }: { label?: string }) {
  return (
    <View style={{ paddingVertical: spacing.xxl, alignItems: "center", gap: spacing.md }}>
      <ActivityIndicator color={colors.violet2} />
      <Text style={{ color: colors.muted, fontSize: font.small }}>{label}</Text>
    </View>
  );
}

export function EmptyState({ title, message, action }: { title: string; message: string; action?: ReactNode }) {
  return (
    <Card style={{ alignItems: "flex-start", gap: spacing.sm }}>
      <Text style={{ color: colors.ivory, fontWeight: "700", fontSize: font.heading }}>{title}</Text>
      <Text style={{ color: colors.muted, fontSize: font.small, lineHeight: 20 }}>{message}</Text>
      {action}
    </Card>
  );
}

export function ErrorState({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <Card tone="rose" style={{ gap: spacing.sm }}>
      <Text style={{ color: colors.ivory, fontWeight: "700" }}>Something went wrong</Text>
      <Text style={{ color: colors.muted, fontSize: font.small }}>{message}</Text>
      {onRetry ? <Button label="Try again" variant="secondary" onPress={onRetry} /> : null}
    </Card>
  );
}

export function Callout({ children, tone = "violet" }: { children: ReactNode; tone?: Tone }) {
  return (
    <Card tone={tone} style={{ padding: spacing.md }}>
      <Text style={{ color: colors.muted, fontSize: font.small, lineHeight: 20 }}>{children}</Text>
    </Card>
  );
}

/* --------------------------------- Stats ---------------------------------- */

export function StatTile({ label, value, hint, tone = "violet" }: { label: string; value: string; hint?: string; tone?: "violet" | "mint" | "amber" | "cyan" | "rose" }) {
  const valueColor = tone === "mint" ? colors.mint : tone === "amber" ? colors.amber : tone === "cyan" ? colors.cyan : tone === "rose" ? colors.rose : colors.violet3;
  return (
    <View style={styles.statTile}>
      <Text style={{ color: colors.faint, fontSize: font.tiny, textTransform: "uppercase", letterSpacing: 0.6 }}>{label}</Text>
      <Text style={{ color: valueColor, fontSize: 22, fontWeight: "800" }}>{value}</Text>
      {hint ? <Text style={{ color: colors.muted, fontSize: font.tiny }}>{hint}</Text> : null}
    </View>
  );
}

export function StatGrid({ children }: { children: ReactNode }) {
  return <View style={{ flexDirection: "row", flexWrap: "wrap", gap: spacing.md }}>{children}</View>;
}

export function KeyValue({ label, value }: { label: string; value: string }) {
  return (
    <View style={{ flexDirection: "row", justifyContent: "space-between", gap: spacing.md, paddingVertical: 6 }}>
      <Text style={{ color: colors.muted, fontSize: font.small }}>{label}</Text>
      <Text style={{ color: colors.ivory, fontSize: font.small, fontWeight: "600", flexShrink: 1, textAlign: "right" }}>{value}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.night },
  card: {
    borderRadius: radius.lg, borderWidth: 1, padding: spacing.lg, gap: spacing.sm,
  },
  title: { color: colors.ivory, fontSize: font.display, fontWeight: "800", letterSpacing: -0.5 },
  heading: { color: colors.ivory, fontSize: font.heading, fontWeight: "700" },
  body: { color: colors.ivory, fontSize: font.body, lineHeight: 22 },
  caption: { color: colors.faint, fontSize: font.tiny, lineHeight: 16 },
  sectionTitle: { color: colors.ivory, fontSize: font.heading, fontWeight: "700" },
  sectionSubtitle: { color: colors.muted, fontSize: font.small, marginTop: 2 },
  button: {
    flexDirection: "row", alignItems: "center", justifyContent: "center", gap: spacing.sm,
    paddingVertical: 13, paddingHorizontal: spacing.lg, borderRadius: radius.md, minHeight: 46,
  },
  buttonLabel: { fontSize: font.body, fontWeight: "700" },
  input: {
    backgroundColor: colors.panel2, borderWidth: 1, borderColor: colors.line, borderRadius: radius.md,
    paddingHorizontal: spacing.md, paddingVertical: 12, color: colors.ivory, fontSize: font.body, minHeight: 48,
  },
  inputLabel: { color: colors.muted, fontSize: font.small, fontWeight: "600" },
  statTile: {
    flexGrow: 1, flexBasis: 140, backgroundColor: colors.panel, borderWidth: 1, borderColor: colors.line,
    borderRadius: radius.md, padding: spacing.md, gap: 2,
  },
});

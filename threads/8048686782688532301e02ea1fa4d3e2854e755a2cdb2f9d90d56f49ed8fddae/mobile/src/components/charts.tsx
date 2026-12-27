import { StyleSheet, Text, View } from "react-native";
import { colors, font, radius, spacing } from "@/lib/theme";

/**
 * Dependency-free charts drawn with plain views. A chart library would add a
 * native dependency for four small visuals, and these render identically on every
 * Android version.
 */

export function TrendBars({ data, height = 96 }: { data: Array<{ label: string; value: number }>; height?: number }) {
  const max = Math.max(1, ...data.map((point) => point.value));
  if (!data.length) return <Text style={styles.empty}>No activity recorded yet.</Text>;
  return (
    <View style={{ gap: spacing.xs }}>
      <View style={{ flexDirection: "row", alignItems: "flex-end", height, gap: 4 }}>
        {data.map((point, index) => (
          <View key={`${point.label}-${index}`} style={{ flex: 1, alignItems: "center", gap: 4 }}>
            <View
              accessibilityLabel={`${point.label}: ${point.value}`}
              style={{
                width: "100%", height: Math.max(3, (point.value / max) * (height - 12)),
                backgroundColor: point.value ? colors.violet : colors.panel3, borderRadius: 4,
              }}
            />
          </View>
        ))}
      </View>
      <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
        <Text style={styles.axis}>{data[0]?.label}</Text>
        <Text style={styles.axis}>{data[Math.floor(data.length / 2)]?.label}</Text>
        <Text style={styles.axis}>{data[data.length - 1]?.label}</Text>
      </View>
    </View>
  );
}

export function HBar({ label, value, max, suffix = "%", tone = "violet" }: {
  label: string; value: number; max: number; suffix?: string; tone?: "violet" | "mint" | "amber" | "cyan";
}) {
  const percent = max > 0 ? Math.max(0, Math.min(100, (value / max) * 100)) : 0;
  const fill = tone === "mint" ? colors.mint : tone === "amber" ? colors.amber : tone === "cyan" ? colors.cyan : colors.violet;
  return (
    <View style={{ gap: 4 }}>
      <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
        <Text style={{ color: colors.muted, fontSize: font.small }} numberOfLines={1}>{label}</Text>
        <Text style={{ color: colors.ivory, fontSize: font.small, fontWeight: "600" }}>
          {value}{suffix}
        </Text>
      </View>
      <View style={{ height: 6, borderRadius: radius.pill, backgroundColor: colors.panel3, overflow: "hidden" }}>
        <View style={{ width: `${percent}%`, height: "100%", backgroundColor: fill }} />
      </View>
    </View>
  );
}

export function StreakStrip({ days }: { days: Array<{ date: string; active: boolean }> }) {
  return (
    <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 4 }}>
      {days.map((day) => (
        <View
          key={day.date}
          accessibilityLabel={`${day.date} ${day.active ? "practised" : "no practice"}`}
          style={{
            width: 14, height: 14, borderRadius: 4,
            backgroundColor: day.active ? colors.mint : colors.panel3,
            borderWidth: 1, borderColor: colors.line,
          }}
        />
      ))}
    </View>
  );
}

export function Ring({ percent, label, caption }: { percent: number; label: string; caption?: string }) {
  const clamped = Math.max(0, Math.min(100, percent));
  // A full progress ring would need SVG; three stacked bars read clearly at a
  // glance on a phone and need no extra dependency.
  return (
    <View style={{ gap: spacing.sm, alignItems: "center" }}>
      <Text style={{ color: colors.violet3, fontSize: 40, fontWeight: "800" }}>{label}</Text>
      <View style={{ width: "100%", height: 10, borderRadius: radius.pill, backgroundColor: colors.panel3, overflow: "hidden" }}>
        <View style={{ width: `${clamped}%`, height: "100%", backgroundColor: colors.violet }} />
      </View>
      {caption ? <Text style={{ color: colors.muted, fontSize: font.small }}>{caption}</Text> : null}
    </View>
  );
}

const styles = StyleSheet.create({
  axis: { color: colors.faint, fontSize: font.tiny },
  empty: { color: colors.muted, fontSize: font.small },
});

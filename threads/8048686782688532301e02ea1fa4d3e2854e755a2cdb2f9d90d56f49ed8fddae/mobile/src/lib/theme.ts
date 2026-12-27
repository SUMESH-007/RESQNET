/**
 * Design tokens for the Interview Arena Android app.
 *
 * The palette is deliberately restrained: a deep charcoal-navy base, layered dark
 * indigo surfaces, one electric violet primary, a mint teal secondary, amber for
 * rewards and coral for communication accents. Every screen pulls from these
 * tokens instead of hard-coded hex values, so a palette change stays a one-file
 * change and contrast stays under control (all text tokens are checked against
 * their surface for AA at the sizes we ship).
 */
export const colors = {
  // Base layers.
  night: "#0B0D17",
  night2: "#0E1220",
  panel: "#151A2E",
  panel2: "#1A2038",
  panel3: "#212949",
  line: "#2A3255",
  lineBright: "#3B4577",

  // Text.
  ivory: "#F6F7FB",
  muted: "#A7B0CC",
  faint: "#77809C",

  // Accents.
  violet: "#8B5CF6",
  violet2: "#A78BFA",
  violet3: "#CFC6FE",
  mint: "#38E0C0",
  amber: "#FFB454",
  coral: "#FF6B88",
  cyan: "#38E0C0",
  blue: "#4F7DF9",
  rose: "#FF6B88",
} as const;

export const spacing = { xs: 4, sm: 8, md: 12, lg: 16, xl: 24, xxl: 32 } as const;

export const radius = { sm: 10, md: 14, lg: 20, xl: 26, pill: 999 } as const;

export const font = {
  display: 30,
  title: 24,
  heading: 18,
  body: 15,
  small: 13,
  tiny: 11,
} as const;

/** Soft elevation used by cards; Android ignores shadowColor on some devices,
 *  so every shadow is paired with a visible border in the components. */
export const shadow = {
  card: {
    shadowColor: "#000",
    shadowOpacity: 0.28,
    shadowRadius: 14,
    shadowOffset: { width: 0, height: 6 },
    elevation: 3,
  },
  raised: {
    shadowColor: "#000",
    shadowOpacity: 0.36,
    shadowRadius: 20,
    shadowOffset: { width: 0, height: 10 },
    elevation: 6,
  },
} as const;

/** Accent tints (icon colour, translucent fill, border) for chips and cards. */
export type Accent = "violet" | "mint" | "amber" | "coral" | "cyan" | "rose" | "blue";

export const accents: Record<Accent, { tint: string; fill: string; border: string }> = {
  violet: { tint: "#CFC6FE", fill: "rgba(139,92,246,0.16)", border: "rgba(139,92,246,0.40)" },
  mint: { tint: "#9CF4E1", fill: "rgba(56,224,192,0.14)", border: "rgba(56,224,192,0.36)" },
  amber: { tint: "#FFD69B", fill: "rgba(255,180,84,0.14)", border: "rgba(255,180,84,0.36)" },
  coral: { tint: "#FFB3C2", fill: "rgba(255,107,136,0.14)", border: "rgba(255,107,136,0.36)" },
  cyan: { tint: "#9CF4E1", fill: "rgba(56,224,192,0.12)", border: "rgba(56,224,192,0.32)" },
  rose: { tint: "#FFB3C2", fill: "rgba(255,107,136,0.12)", border: "rgba(255,107,136,0.32)" },
  blue: { tint: "#BFD0FF", fill: "rgba(79,125,249,0.16)", border: "rgba(79,125,249,0.40)" },
};

/** Minimum touch target on Android. Interactive components pad to this. */
export const HIT_TARGET = 48;

export const sessionTypeLabels: Record<string, string> = {
  practice: "Practice",
  mock_interview: "Mock interview",
  aptitude_test: "Aptitude test",
  coding: "Coding reasoning",
  communication: "Communication lab",
};

export const difficultyTones: Record<string, "mint" | "amber" | "rose"> = {
  beginner: "mint",
  intermediate: "amber",
  advanced: "rose",
};

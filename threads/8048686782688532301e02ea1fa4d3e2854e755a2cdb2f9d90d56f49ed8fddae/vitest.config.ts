import { defineConfig } from "vitest/config";
import path from "node:path";

/**
 * Vitest keeps its own config so `vite.config.ts` stays a pure build/dev config.
 * Run with `npm run test:unit`.
 */
export default defineConfig({
  resolve: {
    alias: {
      "@": path.resolve(__dirname, "src"),
      "@shared": path.resolve(__dirname, "shared"),
    },
  },
  test: {
    include: ["tests/unit/**/*.test.ts"],
    environment: "node",
  },
});

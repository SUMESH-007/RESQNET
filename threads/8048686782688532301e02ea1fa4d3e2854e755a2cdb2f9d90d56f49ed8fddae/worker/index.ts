import { Hono } from "hono";
import { HTTPException } from "hono/http-exception";
import type { AppEnv } from "./lib";
import { authRoutes } from "./auth";
import { practiceRoutes } from "./practice";
import { gamificationRoutes } from "./gamification";
import { profileRoutes, supportRoutes } from "./profile";
import { statsRoutes } from "./stats";
import { billingRoutes } from "./billing";
import { adminRoutes } from "./admin";
import { mobileRoutes } from "./mobile";

const app = new Hono<AppEnv>();

app.use("*", async (c, next) => {
  await next();
  c.header("X-Content-Type-Options", "nosniff");
  c.header("Referrer-Policy", "strict-origin-when-cross-origin");
  c.header("X-Frame-Options", "DENY");
  c.header("Permissions-Policy", "camera=(), geolocation=(), microphone=(self)");
  if (new URL(c.req.url).protocol === "https:") {
    c.header("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
  }
});

app.use("/api/*", async (c, next) => {
  c.header("Cache-Control", "no-store");
  const method = c.req.method.toUpperCase();
  if (method !== "GET" && method !== "HEAD" && method !== "OPTIONS") {
    const origin = c.req.header("Origin");
    const expected = new URL(c.req.url).origin;
    // Browser cookie sessions need an Origin check to stop CSRF. A Bearer token is
    // not ambient: a cross-site page cannot attach it, and getAuthUser never falls
    // back to cookies when an Authorization header is present, so native clients
    // can call the same API without forging a browser Origin.
    const usesBearerToken = /^Bearer\s+/i.test(c.req.header("authorization") ?? "");
    // The three native bootstrap calls run before the app holds a token. They never
    // read cookies and require a password (or a stored refresh token) in the body,
    // so an Origin check has nothing to protect and React Native sends no Origin.
    const path = new URL(c.req.url).pathname;
    const isTokenBootstrap = path === "/api/mobile/auth/signup"
      || path === "/api/mobile/auth/login"
      || path === "/api/mobile/auth/refresh"
      // Google sign-in: the body carries a Google-signed ID token, no cookie is read,
      // and React Native sends no Origin. The token is verified before anything else.
      || path === "/api/mobile/auth/google";
    // Google Pub/Sub push requests carry no Origin. The endpoint authenticates
    // itself with a shared secret and re-verifies every event with Google, and it
    // never reads cookies, so the browser CSRF rule does not apply to it.
    const isRtdnPush = path === "/api/billing/rtdn";
    if (!usesBearerToken && !isTokenBootstrap && !isRtdnPush && (!origin || origin !== expected)) {
      return c.json({ error: "Request blocked: cross-origin requests are not allowed.", code: "BAD_ORIGIN" }, 403);
    }
  }
  await next();
});

app.get("/api/health", (c) => c.json({ ok: true, service: "interview-arena", time: new Date().toISOString() }));

app.route("/api/auth", authRoutes);
app.route("/api/mobile", mobileRoutes);
app.route("/api/profile", profileRoutes);
app.route("/api/support", supportRoutes);
app.route("/api", practiceRoutes);
app.route("/api", gamificationRoutes);
app.route("/api", statsRoutes);
app.route("/api/billing", billingRoutes);
app.route("/api/admin", adminRoutes);

app.get("/sitemap.xml", (c) => {
  const origin = new URL(c.req.url).origin;
  const paths = [
    "/", "/resources/interview-questions", "/resources/hr-interview-preparation",
    "/resources/aptitude-preparation", "/resources/technical-interview-preparation",
    "/privacy", "/terms", "/refund-policy", "/disclaimer", "/contact",
  ];
  const urls = paths.map((p) => `  <url><loc>${origin}${p}</loc><changefreq>weekly</changefreq></url>`).join("\n");
  return c.body(
    `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${urls}\n</urlset>`,
    200,
    { "Content-Type": "application/xml; charset=utf-8", "Cache-Control": "public, max-age=3600" },
  );
});

app.get("/robots.txt", (c) => {
  const origin = new URL(c.req.url).origin;
  return c.text(
    `User-agent: *\nAllow: /\nDisallow: /api/\nDisallow: /dashboard\nDisallow: /practice\nDisallow: /mock-interview\nDisallow: /coding\nDisallow: /aptitude\nDisallow: /communication\nDisallow: /quests\nDisallow: /leaderboard\nDisallow: /achievements\nDisallow: /analytics\nDisallow: /profile\nDisallow: /billing\nDisallow: /admin\nDisallow: /onboarding\nDisallow: /login\nDisallow: /signup\nDisallow: /forgot-password\nDisallow: /reset-password\nDisallow: /verify-email\n\nSitemap: ${origin}/sitemap.xml\n`,
  );
});

app.notFound(async (c) => {
  const path = new URL(c.req.url).pathname;
  if (path.startsWith("/api/")) return c.json({ error: "Endpoint not found." }, 404);
  if (!c.env.ASSETS) return c.text("Not found", 404);
  return c.env.ASSETS.fetch(c.req.raw);
});

app.onError((err, c) => {
  if (err instanceof HTTPException) {
    return err.getResponse();
  }
  console.error("Unhandled worker error", err);
  return c.json({ error: "Something went wrong on our side. Please try again.", code: "SERVER_ERROR" }, 500);
});

export default app;

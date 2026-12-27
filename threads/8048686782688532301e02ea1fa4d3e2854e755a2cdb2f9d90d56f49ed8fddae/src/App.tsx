import { lazy, Suspense } from "react";
import { Route, Routes } from "react-router-dom";
import { AdminRoute, ProtectedRoute } from "./lib/auth";
import { AppLayout, PublicLayout } from "./components/Layout";
import { PageSkeleton } from "./components/ui";
import Landing from "./pages/Landing";
import { LoginPage, SignupPage, ForgotPasswordPage, ResetPasswordPage, VerifyEmailPage } from "./pages/AuthPages";

/**
 * Landing and the auth screens are part of the first paint, so they stay in the
 * main bundle. Everything behind sign-in is split per route: a student on a slow
 * mobile connection should not download the admin console to open the dashboard.
 */
const Onboarding = lazy(() => import("./pages/Onboarding"));
const Dashboard = lazy(() => import("./pages/Dashboard"));
const Practice = lazy(() => import("./pages/Practice"));
const SessionPage = lazy(() => import("./pages/SessionPage").then((m) => ({ default: m.SessionPage })));
const ReviewPage = lazy(() => import("./pages/SessionPage").then((m) => ({ default: m.ReviewPage })));
const MockSessionPage = lazy(() => import("./pages/SessionPage").then((m) => ({ default: m.MockSessionPage })));
const MockInterview = lazy(() => import("./pages/MockInterview"));
const Aptitude = lazy(() => import("./pages/Aptitude"));
const Coding = lazy(() => import("./pages/Coding"));
const Communication = lazy(() => import("./pages/Communication"));
const Quests = lazy(() => import("./pages/Quests"));
const Leaderboard = lazy(() => import("./pages/Leaderboard"));
const Achievements = lazy(() => import("./pages/Achievements"));
const Analytics = lazy(() => import("./pages/Analytics"));
const Profile = lazy(() => import("./pages/Profile"));
const Billing = lazy(() => import("./pages/Billing"));
const Help = lazy(() => import("./pages/Help"));
const Admin = lazy(() => import("./pages/Admin"));
const NotFound = lazy(() => import("./pages/NotFound"));
const TermsPage = lazy(() => import("./pages/Legal").then((m) => ({ default: m.TermsPage })));
const PrivacyPage = lazy(() => import("./pages/Legal").then((m) => ({ default: m.PrivacyPage })));
const RefundPage = lazy(() => import("./pages/Legal").then((m) => ({ default: m.RefundPage })));
const DisclaimerPage = lazy(() => import("./pages/Legal").then((m) => ({ default: m.DisclaimerPage })));
const ContactPage = lazy(() => import("./pages/Legal").then((m) => ({ default: m.ContactPage })));
const InterviewQuestionsResource = lazy(() => import("./pages/Resources").then((m) => ({ default: m.InterviewQuestionsResource })));
const HrResource = lazy(() => import("./pages/Resources").then((m) => ({ default: m.HrResource })));
const AptitudeResource = lazy(() => import("./pages/Resources").then((m) => ({ default: m.AptitudeResource })));
const TechnicalResource = lazy(() => import("./pages/Resources").then((m) => ({ default: m.TechnicalResource })));

function RouteFallback() {
  return (
    <div className="min-h-screen bg-ink px-4 py-16" role="status" aria-live="polite">
      <span className="sr-only">Loading page</span>
      <div className="mx-auto max-w-5xl"><PageSkeleton /></div>
    </div>
  );
}

export function App() {
  return (
    <Suspense fallback={<RouteFallback />}>
      <Routes>
        <Route element={<PublicLayout />}>
          <Route index element={<Landing />} />
          <Route path="terms" element={<TermsPage />} />
          <Route path="privacy" element={<PrivacyPage />} />
          <Route path="refund-policy" element={<RefundPage />} />
          <Route path="disclaimer" element={<DisclaimerPage />} />
          <Route path="contact" element={<ContactPage />} />
          <Route path="resources/interview-questions" element={<InterviewQuestionsResource />} />
          <Route path="resources/hr-interview-preparation" element={<HrResource />} />
          <Route path="resources/aptitude-preparation" element={<AptitudeResource />} />
          <Route path="resources/technical-interview-preparation" element={<TechnicalResource />} />
        </Route>

        <Route path="login" element={<LoginPage />} />
        <Route path="signup" element={<SignupPage />} />
        <Route path="forgot-password" element={<ForgotPasswordPage />} />
        <Route path="reset-password" element={<ResetPasswordPage />} />
        <Route path="verify-email" element={<VerifyEmailPage />} />

        <Route path="onboarding" element={<ProtectedRoute><Onboarding /></ProtectedRoute>} />

        <Route element={<ProtectedRoute><AppLayout /></ProtectedRoute>}>
          <Route path="dashboard" element={<Dashboard />} />
          <Route path="practice" element={<Practice />} />
          <Route path="practice/session/:id" element={<SessionPage />} />
          <Route path="practice/review/:id" element={<ReviewPage />} />
          <Route path="mock-interview" element={<MockInterview />} />
          <Route path="mock-interview/session/:id" element={<MockSessionPage />} />
          <Route path="aptitude" element={<Aptitude />} />
          <Route path="aptitude/session/:id" element={<SessionPage />} />
          <Route path="coding" element={<Coding />} />
          <Route path="coding/session/:id" element={<SessionPage />} />
          <Route path="communication" element={<Communication />} />
          <Route path="communication/session/:id" element={<SessionPage />} />
          <Route path="quests" element={<Quests />} />
          <Route path="leaderboard" element={<Leaderboard />} />
          <Route path="achievements" element={<Achievements />} />
          <Route path="analytics" element={<Analytics />} />
          <Route path="profile" element={<Profile />} />
          <Route path="billing" element={<Billing />} />
          <Route path="help" element={<Help />} />
          <Route path="admin" element={<AdminRoute><Admin /></AdminRoute>} />
        </Route>

        <Route path="*" element={<NotFound />} />
      </Routes>
    </Suspense>
  );
}

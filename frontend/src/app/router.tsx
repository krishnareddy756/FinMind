import React from 'react';
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router';
import { AppShell } from './layout/AppShell';
import { NotFoundPage } from '../shared/components/NotFoundPage';
import { LoadingSkeleton, UnavailableCard } from '../shared/components/states/FinancialStates';
import { useAuth } from '../features/auth/useAuth';
import { LoginPage } from '../features/auth/LoginPage';
import { RegisterPage } from '../features/auth/RegisterPage';
import { VerifyPendingPage } from '../features/auth/VerifyPendingPage';
import { VerifyEmailPage } from '../features/auth/VerifyEmailPage';
import { ForgotPasswordPage, ResetPasswordPage } from '../features/auth/PasswordResetPages';
import { PrivacyPolicyPage, TermsOfServicePage } from '../features/auth/LegalPages';

const ProtectedRoute: React.FC = () => {
  const { isAuthenticated, isBootstrapping } = useAuth();
  const location = useLocation();

  if (isBootstrapping) {
    return (
      <main className="fm-content">
        <LoadingSkeleton label="Checking authentication session" />
      </main>
    );
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }

  return <Outlet />;
};

const PublicOnlyRoute: React.FC = () => {
  const { isAuthenticated, isBootstrapping } = useAuth();

  if (isBootstrapping) {
    return (
      <main className="fm-content">
        <LoadingSkeleton label="Loading authentication state" />
      </main>
    );
  }

  if (isAuthenticated) {
    return <Navigate to="/overview" replace />;
  }

  return <Outlet />;
};

const MilestonePlaceholderPage: React.FC<{
  title: string;
  milestone: string;
  summary: string;
  unavailableReason: string;
}> = ({ title, milestone, summary, unavailableReason }) => (
  <section aria-labelledby="page-title">
    <div className="fm-card">
      <p className="fm-eyebrow">Scheduled for {milestone}</p>
      <h1 id="page-title" style={{ margin: '6px 0 8px' }}>
        {title}
      </h1>
      <p style={{ margin: 0, color: 'var(--fm-text-muted)' }}>{summary}</p>
    </div>

    <div className="fm-grid">
      <UnavailableCard title={`${title} Data`} reason={unavailableReason} />
    </div>
  </section>
);

export const AppRoutes: React.FC = () => (
  <Routes>
    <Route element={<PublicOnlyRoute />}>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/register" element={<RegisterPage />} />
    </Route>

    <Route path="/verify-pending" element={<VerifyPendingPage />} />
    <Route path="/verify-email" element={<VerifyEmailPage />} />
    <Route path="/forgot-password" element={<ForgotPasswordPage />} />
    <Route path="/reset-password" element={<ResetPasswordPage />} />
    <Route path="/legal/terms" element={<TermsOfServicePage />} />
    <Route path="/legal/privacy" element={<PrivacyPolicyPage />} />

    <Route element={<ProtectedRoute />}>
      <Route element={<AppShell />}>
        <Route index element={<Navigate to="/overview" replace />} />
        <Route
          path="/overview"
          element={
            <MilestonePlaceholderPage
              title="Financial Overview"
              milestone="M5 & M7"
              summary="Unified INR cash flow, savings rate, net-worth summary, and cross-currency FX provenance."
              unavailableReason="Authenticated workspace active (M2). Analytics and dashboard APIs connect in M5 and M7."
            />
          }
        />
        <Route
          path="/portfolio"
          element={
            <MilestonePlaceholderPage
              title="Portfolio"
              milestone="M6 (Gated)"
              summary="Read-only holdings, allocation, and market valuation snapshots without trade execution."
              unavailableReason="Portfolio provider integration remains gated pending commercial and OAuth approval (DEC-14 / OQ-06)."
            />
          }
        />
        <Route
          path="/expenses"
          element={
            <MilestonePlaceholderPage
              title="Expenses & Budgets"
              milestone="M4 & M5"
              summary="Manual ledger transactions, CSV/XLSX import preview workflow, categories, and monthly budgets."
              unavailableReason="Authenticated workspace active (M2). Expense and budget workflows connect in M4 and M5."
            />
          }
        />
        <Route
          path="/news"
          element={
            <MilestonePlaceholderPage
              title="Financial News"
              milestone="M8 (Gated)"
              summary="Attributed India and US financial news, watchlists, bookmarks, and non-causal relevance matching."
              unavailableReason="Financial news provider integration remains gated pending evaluation and licensing approval (OQ-08)."
            />
          }
        />
        <Route
          path="/ai-cfo"
          element={
            <MilestonePlaceholderPage
              title="AI CFO"
              milestone="M9"
              summary="Grounded read-only financial Q&A, conversation persistence, and user-approved financial memory."
              unavailableReason="Authenticated workspace active (M2). Gemini AI CFO orchestration connects in M9."
            />
          }
        />
        <Route
          path="/settings"
          element={
            <MilestonePlaceholderPage
              title="Settings, Consent & Data Rights"
              milestone="M2 & M3"
              summary="Account security, active sessions, explicit consent history, and IAM-06 export/deletion controls."
              unavailableReason="Authentication & session management APIs are live in M2; consent vault connects in M3."
            />
          }
        />
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Route>
  </Routes>
);

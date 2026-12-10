import React from 'react';
import { Navigate, Route, Routes } from 'react-router';
import { AppShell } from './layout/AppShell';
import { NotFoundPage } from '../shared/components/NotFoundPage';
import { UnavailableCard } from '../shared/components/states/FinancialStates';

const MilestonePlaceholderPage: React.FC<{
  title: string;
  milestone: string;
  summary: string;
  unavailableReason: string;
}> = ({ title, milestone, summary, unavailableReason }) => (
  <section aria-labelledby="page-title">
    <div className="fm-card">
      <p
        style={{
          margin: 0,
          fontSize: '0.78rem',
          fontWeight: 700,
          color: 'var(--fm-primary)',
          textTransform: 'uppercase',
          letterSpacing: '0.05em',
        }}
      >
        Scheduled for {milestone}
      </p>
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
    <Route element={<AppShell />}>
      <Route index element={<Navigate to="/overview" replace />} />
      <Route
        path="/overview"
        element={
          <MilestonePlaceholderPage
            title="Financial Overview"
            milestone="M5 & M7"
            summary="Unified INR cash flow, savings rate, net-worth summary, and cross-currency FX provenance."
            unavailableReason="Foundation shell active (M1). Analytics and dashboard APIs connect in M5 and M7."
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
            unavailableReason="Foundation shell active (M1). Expense and budget workflows connect in M4 and M5."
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
            unavailableReason="Foundation shell active (M1). Gemini AI CFO orchestration connects in M9."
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
            unavailableReason="Foundation shell active (M1). Identity and consent workflows connect in M2 and M3."
          />
        }
      />
      <Route path="*" element={<NotFoundPage />} />
    </Route>
  </Routes>
);

import React, { useContext, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { FinMindApiError } from '../../shared/api/httpClient';
import { queryKeys } from '../../shared/api/queryKeys';
import { MoneyDisplay } from '../../shared/components/financial/MoneyDisplay';
import {
  EmptyState,
  ErrorCallout,
  LoadingSkeleton,
  UnavailableCard,
} from '../../shared/components/states/FinancialStates';
import { AuthContext } from '../auth/useAuth';
import { budgetAnalyticsApi } from './budgetAnalyticsApi';

function defaultCurrentPeriodYm(): string {
  return new Date().toISOString().slice(0, 7);
}

function previousMonthYm(periodYm: string): string {
  const parts = periodYm.split('-');
  const year = Number.parseInt(parts[0] ?? '2026', 10);
  const month = Number.parseInt(parts[1] ?? '1', 10);
  if (month <= 1) {
    return `${year - 1}-12`;
  }
  return `${year}-${String(month - 1).padStart(2, '0')}`;
}

function sixMonthTrendBounds(endPeriodYm: string): { fromDate: string; toDate: string } {
  const parts = endPeriodYm.split('-');
  const endYear = Number.parseInt(parts[0] ?? '2026', 10);
  const endMonth = Number.parseInt(parts[1] ?? '1', 10);
  const endLastDay = new Date(Date.UTC(endYear, endMonth, 0)).toISOString().slice(0, 10);

  const startDateObj = new Date(Date.UTC(endYear, endMonth - 6, 1));
  const startIso = startDateObj.toISOString().slice(0, 10);
  return { fromDate: startIso, toDate: endLastDay };
}

function formatSharePct(pct: string | null): string {
  if (pct === null || pct.trim() === '') {
    return 'N/A';
  }
  const n = Number.parseFloat(pct);
  return Number.isFinite(n) ? `${n.toFixed(2)}%` : `${pct}%`;
}

function formatSignedPct(pct: string | null): string {
  if (pct === null || pct.trim() === '') {
    return 'N/A (no baseline spend)';
  }
  const n = Number.parseFloat(pct);
  if (!Number.isFinite(n)) {
    return `${pct}%`;
  }
  return `${n > 0 ? '+' : ''}${n.toFixed(2)}%`;
}

export const ExpenseAnalyticsSection: React.FC = () => {
  const auth = useContext(AuthContext);
  const userId = auth?.user?.userId ?? 'local-user';

  const [periodYm, setPeriodYm] = useState<string>(defaultCurrentPeriodYm());
  const [baselinePeriodYm, setBaselinePeriodYm] = useState<string>(() =>
    previousMonthYm(defaultCurrentPeriodYm()),
  );
  const [breakdownType, setBreakdownType] = useState<'EXPENSE' | 'INCOME'>('EXPENSE');

  const trendBounds = useMemo(() => sixMonthTrendBounds(periodYm), [periodYm]);

  const summaryQuery = useQuery({
    queryKey: queryKeys.expenseSummary(userId, periodYm),
    queryFn: () => budgetAnalyticsApi.getExpenseSummary({ periodYm }),
  });

  const breakdownQuery = useQuery({
    queryKey: queryKeys.expenseBreakdown(userId, periodYm, breakdownType),
    queryFn: () => budgetAnalyticsApi.getExpenseBreakdown({ periodYm, txType: breakdownType }),
  });

  const comparisonQuery = useQuery({
    queryKey: queryKeys.spendingComparison(userId, periodYm, baselinePeriodYm),
    queryFn: () => budgetAnalyticsApi.getSpendingComparison(periodYm, baselinePeriodYm),
    enabled: periodYm !== baselinePeriodYm,
  });

  const trendsQuery = useQuery({
    queryKey: queryKeys.spendingTrends(userId, trendBounds.fromDate, trendBounds.toDate, 'MONTHLY'),
    queryFn: () =>
      budgetAnalyticsApi.getDashboardTrends(
        trendBounds.fromDate,
        trendBounds.toDate,
        'MONTHLY',
        'INR',
      ),
  });

  const savingsQuery = useQuery({
    queryKey: queryKeys.savingsWidget(userId, periodYm),
    queryFn: () => budgetAnalyticsApi.getDashboardSavings({ periodYm, reportingCurrency: 'INR' }),
  });

  const handlePeriodChange = (nextYm: string) => {
    if (!nextYm) {
      return;
    }
    setPeriodYm(nextYm);
    setBaselinePeriodYm(previousMonthYm(nextYm));
  };

  const summary = summaryQuery.data;
  const breakdown = breakdownQuery.data;
  const comparison = comparisonQuery.data;
  const trends = trendsQuery.data;
  const savings = savingsQuery.data;

  const hasMultipleCurrencies = (summary?.currencyBreakdowns.length ?? 0) > 1;

  return (
    <div className="fm-stack" aria-label="Deterministic spending analytics">
      {/* Period Selector Header */}
      <article className="fm-card">
        <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
          <div>
            <h2 style={{ margin: 0, fontSize: '1.15rem' }}>
              Deterministic Cash-Flow &amp; Spending Analytics
            </h2>
            <p style={{ margin: '4px 0 0', fontSize: '0.88rem', color: 'var(--fm-text-muted)' }}>
              Exact backend BigDecimal aggregations per currency with explicit formula and
              period-completeness disclosures (BR-09, BR-15).
            </p>
          </div>
          <div className="fm-row-title">
            <div className="fm-field" style={{ marginBottom: 0 }}>
              <label htmlFor="analytics-period-ym">Reporting month</label>
              <input
                id="analytics-period-ym"
                type="month"
                value={periodYm}
                onChange={(e) => handlePeriodChange(e.target.value)}
              />
            </div>
            <div className="fm-field" style={{ marginBottom: 0 }}>
              <label htmlFor="analytics-baseline-ym">Comparison baseline</label>
              <input
                id="analytics-baseline-ym"
                type="month"
                value={baselinePeriodYm}
                onChange={(e) => {
                  if (e.target.value) {
                    setBaselinePeriodYm(e.target.value);
                  }
                }}
              />
            </div>
          </div>
        </div>
      </article>

      {/* Incomplete-period and Multi-currency FX Disclosures */}
      {summary && !summary.isPeriodComplete && summary.coverageDisclosure && (
        <div className="fm-state-box fm-state-partial" role="status">
          <strong>Incomplete period disclosure:</strong> {summary.coverageDisclosure}
        </div>
      )}

      {(hasMultipleCurrencies ||
        trends?.fxConversion.fxStatus === 'FX_UNAVAILABLE_PER_CURRENCY_ONLY') && (
        <div className="fm-state-box fm-state-stale" role="status">
          <strong>Multi-currency isolation (OQ-12 / BR-15):</strong> Live FX conversion is gated
          pending provider approval. Totals are presented strictly per ISO 4217 currency without
          cross-currency summation.
        </div>
      )}

      {/* 1. Five-Type Period Financial Summary */}
      <article className="fm-card" aria-labelledby="period-summary-heading">
        <h3 id="period-summary-heading" style={{ marginTop: 0 }}>
          Period Financial Summary ({periodYm})
        </h3>
        {summaryQuery.isLoading && <LoadingSkeleton label="Loading period financial summary" />}
        {!summaryQuery.isLoading && summaryQuery.error && (
          <ErrorCallout
            title="Unable to load period summary"
            detail={
              summaryQuery.error instanceof FinMindApiError
                ? summaryQuery.error.problem.detail
                : 'Period summary failed to load.'
            }
            retryable
            onRetry={() => void summaryQuery.refetch()}
          />
        )}
        {!summaryQuery.isLoading &&
          !summaryQuery.error &&
          summary &&
          (summary.currencyBreakdowns.length === 0 ? (
            <EmptyState
              title={`No committed transactions in ${periodYm}`}
              description="Record manual transactions or commit a CSV statement to compute deterministic cash-flow summaries."
            />
          ) : (
            <div className="fm-stack">
              {summary.currencyBreakdowns.map((cb) => (
                <div
                  key={cb.currency}
                  className="fm-stack-sm"
                  data-testid={`summary-${cb.currency}`}
                >
                  <div className="fm-row-title">
                    <span className="fm-badge fm-badge-teal">{cb.currency}</span>
                    <span style={{ fontSize: '0.85rem', color: 'var(--fm-text-muted)' }}>
                      {cb.transactionCount} committed transaction
                      {cb.transactionCount === 1 ? '' : 's'}
                    </span>
                  </div>
                  <div className="fm-stat-grid">
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">Total Income</div>
                      <div className="fm-stat-value">
                        <MoneyDisplay amount={cb.totalIncome} currency={cb.currency} />
                      </div>
                    </div>
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">Total Expenses</div>
                      <div className="fm-stat-value">
                        <MoneyDisplay amount={cb.totalExpenses} currency={cb.currency} />
                      </div>
                    </div>
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">Net Cash Flow (Income − Expenses)</div>
                      <div className="fm-stat-value">
                        <MoneyDisplay amount={cb.netCashFlow} currency={cb.currency} showPlusSign />
                      </div>
                    </div>
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">Refunds (Separate)</div>
                      <div className="fm-stat-value">
                        <MoneyDisplay amount={cb.totalRefunds} currency={cb.currency} />
                      </div>
                    </div>
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">Transfers (Separate)</div>
                      <div className="fm-stat-value">
                        <MoneyDisplay amount={cb.totalTransfers} currency={cb.currency} />
                      </div>
                    </div>
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">SIP / Investment Contributions</div>
                      <div className="fm-stat-value">
                        <MoneyDisplay
                          amount={cb.totalInvestmentContributions}
                          currency={cb.currency}
                        />
                      </div>
                    </div>
                  </div>
                </div>
              ))}
              <p style={{ margin: 0, fontSize: '0.8rem', color: 'var(--fm-text-muted)' }}>
                Formula: <code>{summary.calculationDisclosure.formulaVersion}</code> — Refunds,
                self-transfers, and SIP investment contributions are reported separately and not
                silently netted while <code>OQ-26</code> awaits approval.
              </p>
            </div>
          ))}
      </article>

      {/* 2. Category Breakdown */}
      <article className="fm-card" aria-labelledby="cat-breakdown-heading">
        <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
          <h3 id="cat-breakdown-heading" style={{ margin: 0 }}>
            Category-Wise Breakdown ({periodYm})
          </h3>
          <div className="fm-row-title">
            <button
              type="button"
              className={breakdownType === 'EXPENSE' ? 'fm-btn' : 'fm-btn fm-btn-secondary'}
              onClick={() => setBreakdownType('EXPENSE')}
            >
              Expenses
            </button>
            <button
              type="button"
              className={breakdownType === 'INCOME' ? 'fm-btn' : 'fm-btn fm-btn-secondary'}
              onClick={() => setBreakdownType('INCOME')}
            >
              Income
            </button>
          </div>
        </div>

        {breakdownQuery.isLoading && <LoadingSkeleton label="Loading category breakdown" />}
        {!breakdownQuery.isLoading &&
          breakdown &&
          (breakdown.currencyGroups.length === 0 ? (
            <p style={{ color: 'var(--fm-text-muted)', marginBottom: 0 }}>
              No {breakdownType.toLowerCase()} transactions recorded in {periodYm}.
            </p>
          ) : (
            <div className="fm-stack" style={{ marginTop: 14 }}>
              {breakdown.currencyGroups.map((group) => (
                <div key={group.currency} className="fm-stack-sm">
                  <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
                    <strong>{group.currency} Total</strong>
                    <MoneyDisplay amount={group.totalAmount} currency={group.currency} />
                  </div>
                  {group.categories.map((cat) => {
                    const widthPct = Math.min(
                      100,
                      Math.max(0, Number.parseFloat(cat.sharePct ?? '0') || 0),
                    );
                    return (
                      <div key={cat.categoryId} className="fm-status-item">
                        <div
                          className="fm-row-title"
                          style={{ justifyContent: 'space-between', marginBottom: 6 }}
                        >
                          <span>
                            <strong>{cat.categoryName}</strong>{' '}
                            <span style={{ fontSize: '0.8rem', color: 'var(--fm-text-muted)' }}>
                              ({cat.transactionCount} tx)
                            </span>
                          </span>
                          <span>
                            <MoneyDisplay amount={cat.amount} currency={group.currency} /> ·{' '}
                            <strong>{formatSharePct(cat.sharePct)}</strong>
                          </span>
                        </div>
                        <div className="fm-progress-track" aria-hidden="true">
                          <div className="fm-progress-fill" style={{ width: `${widthPct}%` }} />
                        </div>
                      </div>
                    );
                  })}
                </div>
              ))}
            </div>
          ))}
      </article>

      {/* 3. Month-over-Month Spending Comparison */}
      <article className="fm-card" aria-labelledby="mom-comparison-heading">
        <h3 id="mom-comparison-heading" style={{ marginTop: 0 }}>
          Period Spending Comparison ({periodYm} vs {baselinePeriodYm})
        </h3>
        {periodYm === baselinePeriodYm ? (
          <p style={{ color: 'var(--fm-error-text)', margin: 0 }}>
            Select two distinct months to compute a period comparison.
          </p>
        ) : comparisonQuery.isLoading ? (
          <LoadingSkeleton label="Loading period spending comparison" />
        ) : comparisonQuery.error ? (
          <ErrorCallout
            title="Unable to load spending comparison"
            detail={
              comparisonQuery.error instanceof FinMindApiError
                ? comparisonQuery.error.problem.detail
                : 'Analytics service comparison request failed.'
            }
            retryable
            onRetry={() => void comparisonQuery.refetch()}
          />
        ) : comparison && comparison.dataStatus === 'UNAVAILABLE' ? (
          <UnavailableCard
            title="Spending Comparison"
            reason={
              comparison.freshness.providerMessage ??
              'Expense data source is temporarily unavailable.'
            }
          />
        ) : comparison && comparison.currencyComparisons.length === 0 ? (
          <p style={{ color: 'var(--fm-text-muted)', margin: 0 }}>
            No committed expenses found in either {periodYm} or {baselinePeriodYm}.
          </p>
        ) : (
          comparison && (
            <div className="fm-stack">
              {comparison.calculationDisclosure.coverageDisclosure && (
                <div className="fm-state-box fm-state-partial" role="status">
                  {comparison.calculationDisclosure.coverageDisclosure}
                </div>
              )}
              {comparison.currencyComparisons.map((cc) => (
                <div key={cc.currency} className="fm-stack-sm">
                  <div className="fm-stat-grid">
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">
                        {periodYm} Spend ({cc.currency})
                      </div>
                      <div className="fm-stat-value">
                        <MoneyDisplay amount={cc.currentTotal} currency={cc.currency} />
                      </div>
                    </div>
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">
                        {baselinePeriodYm} Baseline ({cc.currency})
                      </div>
                      <div className="fm-stat-value">
                        <MoneyDisplay amount={cc.baselineTotal} currency={cc.currency} />
                      </div>
                    </div>
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">Absolute Change</div>
                      <div className="fm-stat-value">
                        <MoneyDisplay
                          amount={cc.absoluteDelta}
                          currency={cc.currency}
                          showPlusSign
                        />
                      </div>
                    </div>
                    <div className="fm-stat-tile">
                      <div className="fm-stat-label">Percentage Change</div>
                      <div className="fm-stat-value">{formatSignedPct(cc.percentageDelta)}</div>
                    </div>
                  </div>

                  <div className="fm-table-wrap">
                    <table
                      className="fm-table"
                      aria-label={`Category spending comparison for ${cc.currency}`}
                    >
                      <thead>
                        <tr>
                          <th>Category</th>
                          <th>{periodYm}</th>
                          <th>{baselinePeriodYm}</th>
                          <th>Delta</th>
                          <th>% Change</th>
                        </tr>
                      </thead>
                      <tbody>
                        {cc.categoryDeltas.map((cd) => (
                          <tr key={cd.categoryId}>
                            <td>
                              <strong>{cd.categoryName}</strong>
                            </td>
                            <td>
                              <MoneyDisplay amount={cd.currentAmount} currency={cc.currency} />
                            </td>
                            <td>
                              <MoneyDisplay amount={cd.baselineAmount} currency={cc.currency} />
                            </td>
                            <td>
                              <MoneyDisplay
                                amount={cd.absoluteDelta}
                                currency={cc.currency}
                                showPlusSign
                              />
                            </td>
                            <td>{formatSignedPct(cd.percentageDelta)}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </div>
              ))}
            </div>
          )
        )}
      </article>

      {/* 4. Multi-Month Cash-Flow Trends */}
      <article className="fm-card" aria-labelledby="trends-heading">
        <h3 id="trends-heading" style={{ marginTop: 0 }}>
          6-Month Cash-Flow Trend ({trendBounds.fromDate} to {trendBounds.toDate})
        </h3>
        {trendsQuery.isLoading && <LoadingSkeleton label="Loading 6-month cash-flow trends" />}
        {!trendsQuery.isLoading && trends && trends.dataStatus === 'UNAVAILABLE' && (
          <UnavailableCard
            title="Cash-Flow Trends"
            reason={
              trends.freshness.providerMessage ?? 'Analytics trend data is currently unavailable.'
            }
          />
        )}
        {!trendsQuery.isLoading &&
          trends &&
          trends.dataStatus !== 'UNAVAILABLE' &&
          trends.cashFlowSeries.length > 0 && (
            <div className="fm-table-wrap">
              <table className="fm-table" aria-label="Monthly cash-flow trend series">
                <thead>
                  <tr>
                    <th>Period</th>
                    <th>Currency</th>
                    <th>Income</th>
                    <th>Expenses</th>
                    <th>Net Cash Flow</th>
                    <th>Coverage</th>
                  </tr>
                </thead>
                <tbody>
                  {trends.cashFlowSeries.map((pt) => (
                    <tr key={`${pt.periodKey}-${pt.currency}`}>
                      <td>
                        <strong>{pt.periodKey}</strong>
                      </td>
                      <td>{pt.currency}</td>
                      <td>
                        <MoneyDisplay amount={pt.income} currency={pt.currency} />
                      </td>
                      <td>
                        <MoneyDisplay amount={pt.expenses} currency={pt.currency} />
                      </td>
                      <td>
                        <MoneyDisplay amount={pt.netCashFlow} currency={pt.currency} showPlusSign />
                      </td>
                      <td>
                        {pt.isPeriodComplete ? (
                          <span className="fm-badge fm-badge-teal">Complete</span>
                        ) : (
                          <span className="fm-badge fm-badge-amber">Partial</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
      </article>

      {/* 5. Gated Savings Rate Disclosure Card (OQ-26 — Never displays fake 0% when gated!) */}
      {savings && savings.dataStatus === 'UNAVAILABLE' && (
        <UnavailableCard
          title="Savings Rate (Gated — Pending OQ-26)"
          reason={
            savings.calculationDisclosure.coverageDisclosure ??
            'Savings-rate formula awaits Product-Owner approval of OQ-26 (treatment of refunds, transfers, and investment contributions).'
          }
        />
      )}
    </div>
  );
};

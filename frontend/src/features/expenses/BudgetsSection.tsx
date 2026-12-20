import React, { useContext, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { FinMindApiError } from '../../shared/api/httpClient';
import { queryKeys } from '../../shared/api/queryKeys';
import { MoneyDisplay } from '../../shared/components/financial/MoneyDisplay';
import {
  EmptyState,
  ErrorCallout,
  LoadingSkeleton,
} from '../../shared/components/states/FinancialStates';
import { AuthContext } from '../auth/useAuth';
import { ConfirmDialog } from '../consent/ConfirmDialog';
import {
  budgetAnalyticsApi,
  type BudgetDto,
  type BudgetUtilizationDto,
} from './budgetAnalyticsApi';
import type { CategoryDto } from './expenseApi';

const POSITIVE_DECIMAL_PATTERN = /^(?!0+(\.0+)?$)\d{1,15}(\.\d{1,4})?$/;

function defaultCurrentPeriodYm(): string {
  return new Date().toISOString().slice(0, 7);
}

function clampBarWidthPct(pctDecimal: string): number {
  const parsed = Number.parseFloat(pctDecimal);
  if (!Number.isFinite(parsed) || parsed <= 0) {
    return 0;
  }
  return Math.min(100, parsed);
}

/** Exact HALF_UP rounding to 2 decimals on the backend decimal string (no binary floats). */
function formatPctDisplay(pctDecimal: string): string {
  const match = /^(-?)(\d+)(?:\.(\d+))?$/.exec(pctDecimal.trim());
  if (!match) {
    return `${pctDecimal}%`;
  }
  const sign = match[1] ?? '';
  const whole = match[2] ?? '0';
  const frac = (match[3] ?? '').padEnd(3, '0');
  let hundredths = BigInt(whole + frac.slice(0, 2));
  if (frac.charCodeAt(2) >= 53) {
    hundredths += 1n;
  }
  const digits = hundredths.toString().padStart(3, '0');
  return `${sign}${digits.slice(0, -2)}.${digits.slice(-2)}%`;
}

export interface BudgetsSectionProps {
  categories: CategoryDto[];
}

export const BudgetsSection: React.FC<BudgetsSectionProps> = ({ categories }) => {
  const auth = useContext(AuthContext);
  const userId = auth?.user?.userId ?? 'local-user';
  const queryClient = useQueryClient();

  const [periodYm, setPeriodYm] = useState<string>(defaultCurrentPeriodYm());
  const [scopeCategoryId, setScopeCategoryId] = useState<string>('');
  const [limitAmount, setLimitAmount] = useState<string>('');
  const [currency, setCurrency] = useState<string>('INR');
  const [editingBudget, setEditingBudget] = useState<BudgetDto | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<BudgetDto | null>(null);
  const [feedback, setFeedback] = useState<{ kind: 'success' | 'error'; text: string } | null>(
    null,
  );

  const budgetableCategories = useMemo(
    () =>
      categories.filter(
        (c) => c.isActive && (c.categoryType === 'EXPENSE' || c.categoryType === 'GENERAL'),
      ),
    [categories],
  );

  const budgetsListQuery = useQuery({
    queryKey: queryKeys.budgetsList(userId, periodYm),
    queryFn: () => budgetAnalyticsApi.listBudgets(periodYm),
  });

  const budgetStatusQuery = useQuery({
    queryKey: queryKeys.budgetStatus(userId, periodYm),
    queryFn: () => budgetAnalyticsApi.getBudgetStatus(periodYm),
  });

  const budgetById = useMemo(() => {
    const map = new Map<string, BudgetDto>();
    for (const item of budgetsListQuery.data?.items ?? []) {
      map.set(item.id, item);
    }
    return map;
  }, [budgetsListQuery.data]);

  const invalidateBudgetQueries = async () => {
    await queryClient.invalidateQueries({ queryKey: queryKeys.budgetsRoot(userId) });
  };

  const saveMutation = useMutation({
    mutationFn: async () => {
      const trimmedLimit = limitAmount.trim();
      if (!POSITIVE_DECIMAL_PATTERN.test(trimmedLimit)) {
        throw new Error(
          'Budget limit must be a positive decimal greater than zero (up to 4 decimal places).',
        );
      }
      if (editingBudget) {
        return budgetAnalyticsApi.updateBudget(editingBudget.id, {
          limitAmount: trimmedLimit,
          rolloverEnabled: false,
          expectedVersion: editingBudget.version,
        });
      }
      return budgetAnalyticsApi.createBudget({
        categoryId: scopeCategoryId || null,
        periodYm,
        limitAmount: trimmedLimit,
        currency,
        rolloverEnabled: false,
      });
    },
    onSuccess: async () => {
      setFeedback({
        kind: 'success',
        text: editingBudget ? 'Monthly budget updated.' : 'Monthly budget created.',
      });
      setEditingBudget(null);
      setLimitAmount('');
      setScopeCategoryId('');
      await invalidateBudgetQueries();
    },
    onError: (err) => {
      const message =
        err instanceof FinMindApiError
          ? err.problem.detail
          : err instanceof Error
            ? err.message
            : 'Unable to save monthly budget.';
      setFeedback({ kind: 'error', text: message });
    },
  });

  const deleteMutation = useMutation({
    mutationFn: (budgetId: string) => budgetAnalyticsApi.deleteBudget(budgetId),
    onSuccess: async () => {
      if (editingBudget && deleteTarget && editingBudget.id === deleteTarget.id) {
        setEditingBudget(null);
        setLimitAmount('');
      }
      setDeleteTarget(null);
      setFeedback({ kind: 'success', text: 'Monthly budget deleted.' });
      await invalidateBudgetQueries();
    },
    onError: (err) => {
      setFeedback({
        kind: 'error',
        text: err instanceof FinMindApiError ? err.problem.detail : 'Unable to delete budget.',
      });
    },
  });

  const startEdit = (utilization: BudgetUtilizationDto) => {
    const entity = budgetById.get(utilization.budgetId);
    if (!entity) {
      return;
    }
    setFeedback(null);
    setEditingBudget(entity);
    setScopeCategoryId(entity.categoryId ?? '');
    setLimitAmount(entity.limitAmount);
    setCurrency(entity.currency);
  };

  const cancelEdit = () => {
    setEditingBudget(null);
    setLimitAmount('');
    setScopeCategoryId('');
  };

  const renderUtilizationCard = (u: BudgetUtilizationDto, isOverall: boolean) => {
    const barWidth = clampBarWidthPct(u.utilizationPct);
    const title = isOverall
      ? `Overall Monthly Budget (${u.currency})`
      : `${u.categoryName ?? 'Category'} (${u.currency})`;
    const matchedBudget = budgetById.get(u.budgetId);

    return (
      <div
        key={u.budgetId}
        className="fm-card"
        data-testid={isOverall ? 'overall-budget-card' : `category-budget-card-${u.categoryName}`}
        style={{ backgroundColor: isOverall ? '#f8fafc' : 'var(--fm-surface)' }}
      >
        <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
          <div className="fm-row-title">
            <h3 style={{ margin: 0, fontSize: '1.05rem' }}>{title}</h3>
            {u.isOverBudget ? (
              <span className="fm-badge fm-badge-danger">Over Budget</span>
            ) : (
              <span className="fm-badge fm-badge-teal">Within Limit</span>
            )}
          </div>
          {matchedBudget && (
            <div className="fm-row-title">
              <button
                type="button"
                className="fm-btn fm-btn-secondary"
                aria-label={`Edit budget ${title}`}
                onClick={() => startEdit(u)}
              >
                Edit limit
              </button>
              <button
                type="button"
                className="fm-btn fm-btn-danger"
                aria-label={`Delete budget ${title}`}
                onClick={() => setDeleteTarget(matchedBudget)}
              >
                Delete
              </button>
            </div>
          )}
        </div>

        <div
          className="fm-stat-grid"
          style={{ marginTop: 12, marginBottom: 12 }}
          aria-label={`${title} utilization figures`}
        >
          <div className="fm-stat-tile">
            <div className="fm-stat-label">Committed Spend</div>
            <div className="fm-stat-value">
              <MoneyDisplay amount={u.spentAmount} currency={u.currency} />
            </div>
          </div>
          <div className="fm-stat-tile">
            <div className="fm-stat-label">Monthly Limit</div>
            <div className="fm-stat-value">
              <MoneyDisplay amount={u.limitAmount} currency={u.currency} />
            </div>
          </div>
          <div className="fm-stat-tile">
            <div className="fm-stat-label">{u.isOverBudget ? 'Exceeded By' : 'Remaining'}</div>
            <div
              className="fm-stat-value"
              style={{ color: u.isOverBudget ? 'var(--fm-error-text)' : 'var(--fm-text)' }}
            >
              <MoneyDisplay amount={u.remainingAmount} currency={u.currency} />
            </div>
          </div>
          <div className="fm-stat-tile">
            <div className="fm-stat-label">Utilization</div>
            <div
              className="fm-stat-value"
              style={{ color: u.isOverBudget ? 'var(--fm-error-text)' : 'var(--fm-primary)' }}
            >
              {formatPctDisplay(u.utilizationPct)}
            </div>
          </div>
        </div>

        <div
          className="fm-progress-track"
          role="progressbar"
          aria-label={`${title} utilization progress`}
          aria-valuemin={0}
          aria-valuemax={100}
          aria-valuenow={Math.round(barWidth)}
        >
          <div
            className={u.isOverBudget ? 'fm-progress-fill fm-progress-over' : 'fm-progress-fill'}
            style={{ width: `${barWidth}%` }}
          />
        </div>
      </div>
    );
  };

  const isLoading = budgetsListQuery.isLoading || budgetStatusQuery.isLoading;
  const queryErr = budgetsListQuery.error ?? budgetStatusQuery.error;
  const statusData = budgetStatusQuery.data;
  const hasAnyBudget =
    Boolean(statusData?.overallBudget) || (statusData?.categoryBudgets.length ?? 0) > 0;

  return (
    <div className="fm-stack" aria-label="Monthly budgets workspace">
      {feedback && (
        <div
          role={feedback.kind === 'error' ? 'alert' : 'status'}
          className={
            feedback.kind === 'error'
              ? 'fm-state-box fm-state-error'
              : 'fm-state-box fm-state-partial'
          }
        >
          {feedback.text}
        </div>
      )}

      <article className="fm-card" aria-labelledby="budget-form-heading">
        <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
          <div>
            <h2 id="budget-form-heading" style={{ margin: 0, fontSize: '1.15rem' }}>
              {editingBudget ? 'Edit Monthly Budget Limit' : 'Set Monthly Spending Budget'}
            </h2>
            <p style={{ margin: '4px 0 0', fontSize: '0.88rem', color: 'var(--fm-text-muted)' }}>
              Informational spending targets computed deterministically against committed EXPENSE
              entries in matching currency.
            </p>
          </div>
          <div className="fm-field" style={{ marginBottom: 0, minWidth: 170 }}>
            <label htmlFor="budget-period-ym">Budget month (YYYY-MM)</label>
            <input
              id="budget-period-ym"
              type="month"
              value={periodYm}
              onChange={(e) => {
                if (e.target.value) {
                  setPeriodYm(e.target.value);
                  cancelEdit();
                }
              }}
            />
          </div>
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            setFeedback(null);
            saveMutation.mutate();
          }}
          style={{
            marginTop: 14,
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))',
            gap: 12,
            alignItems: 'end',
          }}
        >
          <div className="fm-field" style={{ marginBottom: 0 }}>
            <label htmlFor="budget-scope-category">Budget scope</label>
            <select
              id="budget-scope-category"
              value={scopeCategoryId}
              disabled={editingBudget !== null}
              onChange={(e) => setScopeCategoryId(e.target.value)}
            >
              <option value="">Overall Monthly Spending</option>
              {budgetableCategories.map((cat) => (
                <option key={cat.id} value={cat.id}>
                  {cat.name} ({cat.categoryType})
                </option>
              ))}
            </select>
          </div>

          <div className="fm-field" style={{ marginBottom: 0 }}>
            <label htmlFor="budget-limit-amount">Monthly limit amount *</label>
            <input
              id="budget-limit-amount"
              type="text"
              inputMode="decimal"
              placeholder="25000.00"
              value={limitAmount}
              onChange={(e) => setLimitAmount(e.target.value)}
              required
            />
          </div>

          <div className="fm-field" style={{ marginBottom: 0 }}>
            <label htmlFor="budget-currency">Currency</label>
            <select
              id="budget-currency"
              value={currency}
              disabled={editingBudget !== null}
              onChange={(e) => setCurrency(e.target.value)}
            >
              <option value="INR">INR</option>
              <option value="USD">USD</option>
              <option value="EUR">EUR</option>
              <option value="GBP">GBP</option>
            </select>
          </div>

          <div className="fm-row-title">
            <button type="submit" className="fm-btn" disabled={saveMutation.isPending}>
              {saveMutation.isPending
                ? 'Saving...'
                : editingBudget
                  ? 'Update budget'
                  : 'Save budget'}
            </button>
            {editingBudget && (
              <button type="button" className="fm-btn fm-btn-secondary" onClick={cancelEdit}>
                Cancel
              </button>
            )}
          </div>
        </form>

        <p style={{ margin: '10px 0 0', fontSize: '0.8rem', color: 'var(--fm-text-muted)' }}>
          <strong>Rollover policy (OQ-33):</strong> Automatic unspent budget rollover remains
          disabled pending Product-Owner approval; utilization reflects single-month committed
          expenses only.
        </p>
      </article>

      {isLoading && <LoadingSkeleton label="Loading monthly budget utilization" />}

      {!isLoading && queryErr && (
        <ErrorCallout
          title="Unable to load monthly budgets"
          detail={
            queryErr instanceof FinMindApiError
              ? queryErr.problem.detail
              : 'Budget status could not be loaded right now.'
          }
          retryable
          onRetry={() => {
            void budgetsListQuery.refetch();
            void budgetStatusQuery.refetch();
          }}
        />
      )}

      {!isLoading && !queryErr && statusData && (
        <>
          {!statusData.isPeriodComplete && statusData.coverageDisclosure && (
            <div className="fm-state-box fm-state-partial" role="status">
              <strong>Incomplete reporting period:</strong> {statusData.coverageDisclosure}
            </div>
          )}

          {!hasAnyBudget ? (
            <EmptyState
              title={`No budgets configured for ${periodYm}`}
              description="Create an overall monthly spending budget or category-specific limits above to track deterministic utilization."
            />
          ) : (
            <div className="fm-stack">
              {statusData.overallBudget && renderUtilizationCard(statusData.overallBudget, true)}
              {statusData.categoryBudgets.map((cb) => renderUtilizationCard(cb, false))}
            </div>
          )}
        </>
      )}

      <ConfirmDialog
        open={deleteTarget !== null}
        title="Delete monthly budget?"
        description={
          deleteTarget
            ? `Remove the ${deleteTarget.categoryName ?? 'Overall Monthly'} budget (${deleteTarget.currency} ${deleteTarget.limitAmount}) for ${deleteTarget.periodYm}? Your underlying transactions will remain untouched.`
            : ''
        }
        confirmLabel="Delete budget"
        busy={deleteMutation.isPending}
        destructive
        onConfirm={() => {
          if (deleteTarget) {
            deleteMutation.mutate(deleteTarget.id);
          }
        }}
        onCancel={() => setDeleteTarget(null)}
      />
    </div>
  );
};

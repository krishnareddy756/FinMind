import React, { useCallback, useContext, useEffect, useRef, useState } from 'react';
import {
  QueryClient,
  QueryClientContext,
  QueryClientProvider,
  useQueryClient,
} from '@tanstack/react-query';
import { FinMindApiError } from '../../shared/api/httpClient';
import { queryKeys } from '../../shared/api/queryKeys';
import { LoadingSkeleton } from '../../shared/components/states/FinancialStates';
import { AuthContext } from '../auth/useAuth';
import { ConfirmDialog } from '../consent/ConfirmDialog';
import { BudgetsSection } from './BudgetsSection';
import { CsvImportSection } from './CsvImportSection';
import { ExpenseAnalyticsSection } from './ExpenseAnalyticsSection';
import {
  expenseApi,
  type CategoryDto,
  type CategoryType,
  type ImportBatchDto,
  type TransactionDto,
  type TransactionQueryFilters,
  type TransactionType,
} from './expenseApi';

const TX_TYPE_LABELS: Record<TransactionType, string> = {
  EXPENSE: 'Expense',
  INCOME: 'Income',
  TRANSFER: 'Transfer',
  REFUND: 'Refund',
  INVESTMENT_CONTRIBUTION: 'Investment Contribution (SIP)',
};

const POSITIVE_DECIMAL_PATTERN = /^(?!0+(\.0+)?$)\d{1,15}(\.\d{1,4})?$/;

function todayIsoDate(): string {
  return new Date().toISOString().slice(0, 10);
}

function triggerCsvDownload(filename: string, csvContent: string): void {
  if (typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
    return;
  }
  const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8' });
  const objectUrl = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = objectUrl;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  URL.revokeObjectURL(objectUrl);
}

const OptionalQueryProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const existingClient = useContext(QueryClientContext);
  const [fallbackClient] = useState(
    () =>
      new QueryClient({
        defaultOptions: {
          queries: { retry: false, refetchOnWindowFocus: false },
        },
      }),
  );
  if (existingClient) {
    return <>{children}</>;
  }
  return <QueryClientProvider client={fallbackClient}>{children}</QueryClientProvider>;
};

const ExpensesWorkspaceInner: React.FC = () => {
  const queryClient = useQueryClient();
  const auth = useContext(AuthContext);
  const userId = auth?.user?.userId ?? 'local-user';

  const [activeTab, setActiveTab] = useState<'ledger' | 'budgets' | 'analytics'>('ledger');
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<{ kind: 'success' | 'error'; text: string } | null>(
    null,
  );

  const [categories, setCategories] = useState<CategoryDto[]>([]);
  const [transactions, setTransactions] = useState<TransactionDto[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [recentBatches, setRecentBatches] = useState<ImportBatchDto[]>([]);

  // Filter state
  const [filterType, setFilterType] = useState<TransactionType | ''>('');
  const [filterCategoryId, setFilterCategoryId] = useState('');
  const [filterSource, setFilterSource] = useState<'MANUAL' | 'CSV_IMPORT' | ''>('');
  const [filterFromDate, setFilterFromDate] = useState('');
  const [filterToDate, setFilterToDate] = useState('');
  const [filterSearch, setFilterSearch] = useState('');
  const [filterSort, setFilterSort] = useState<
    'transactionDate:desc' | 'transactionDate:asc' | 'amount:desc' | 'amount:asc'
  >('transactionDate:desc');

  // Create / Edit Transaction Form state
  const [editingTx, setEditingTx] = useState<TransactionDto | null>(null);
  const [txType, setTxType] = useState<TransactionType>('EXPENSE');
  const [amount, setAmount] = useState('');
  const [currency, setCurrency] = useState('INR');
  const [transactionDate, setTransactionDate] = useState(todayIsoDate());
  const [categoryId, setCategoryId] = useState('');
  const [merchant, setMerchant] = useState('');
  const [note, setNote] = useState('');
  const [investmentSymbolRef, setInvestmentSymbolRef] = useState('');
  const [formBusy, setFormBusy] = useState(false);

  // Custom Category creator
  const [newCategoryName, setNewCategoryName] = useState('');
  const [newCategoryType, setNewCategoryType] = useState<CategoryType>('EXPENSE');
  const [categoryBusy, setCategoryBusy] = useState(false);

  // Detail & Delete modal states
  const [inspectedTx, setInspectedTx] = useState<TransactionDto | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<TransactionDto | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [exportBusy, setExportBusy] = useState(false);

  const mountedRef = useRef(true);
  const inFlightInitRef = useRef<Promise<void> | null>(null);

  const currentFilters = useCallback(
    (cursor?: string | null): TransactionQueryFilters => ({
      txType: filterType,
      categoryId: filterCategoryId || undefined,
      sourceType: filterSource,
      fromDate: filterFromDate || undefined,
      toDate: filterToDate || undefined,
      q: filterSearch.trim() || undefined,
      sort: filterSort,
      limit: 15,
      cursor: cursor ?? undefined,
    }),
    [
      filterType,
      filterCategoryId,
      filterSource,
      filterFromDate,
      filterToDate,
      filterSearch,
      filterSort,
    ],
  );

  const loadWorkspace = useCallback(
    async (force = false) => {
      if (!force && inFlightInitRef.current) {
        return inFlightInitRef.current;
      }
      const task = (async () => {
        if (mountedRef.current) {
          if (!force) {
            setLoading(true);
          }
          setLoadError(null);
        }
        try {
          const [catRes, txRes, batchRes] = await Promise.all([
            expenseApi.listCategories(false),
            expenseApi.listTransactions(currentFilters(null)),
            expenseApi.listImportBatches(8),
          ]);
          if (!mountedRef.current) {
            return;
          }
          setCategories(catRes.items);
          setTransactions(txRes.items);
          setNextCursor(txRes.page.nextCursor);
          setHasMore(txRes.page.hasMore);
          setRecentBatches(batchRes.items);
          setCategoryId((prev) => prev || catRes.items[0]?.id || '');
        } catch (err) {
          if (!mountedRef.current) {
            return;
          }
          setLoadError(
            err instanceof FinMindApiError
              ? err.problem.detail
              : 'Unable to load expense workspace right now.',
          );
        } finally {
          if (mountedRef.current) {
            setLoading(false);
          }
          inFlightInitRef.current = null;
        }
      })();
      inFlightInitRef.current = task;
      return task;
    },
    [currentFilters],
  );

  useEffect(() => {
    mountedRef.current = true;
    void loadWorkspace(false);
    return () => {
      mountedRef.current = false;
    };
  }, [loadWorkspace]);

  const invalidateBudgetAndAnalyticsQueries = useCallback(async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: queryKeys.budgetsRoot(userId) }),
      queryClient.invalidateQueries({ queryKey: queryKeys.expenseAnalyticsRoot(userId) }),
    ]);
  }, [queryClient, userId]);

  const resetForm = (cats = categories) => {
    setEditingTx(null);
    setTxType('EXPENSE');
    setAmount('');
    setCurrency('INR');
    setTransactionDate(todayIsoDate());
    setCategoryId(cats[0]?.id ?? '');
    setMerchant('');
    setNote('');
    setInvestmentSymbolRef('');
  };

  const startEdit = (tx: TransactionDto) => {
    setFeedback(null);
    setEditingTx(tx);
    setTxType(tx.txType);
    setAmount(tx.amount);
    setCurrency(tx.currency);
    setTransactionDate(tx.transactionDate);
    setCategoryId(tx.categoryId);
    setMerchant(tx.merchant ?? '');
    setNote(tx.note ?? '');
    setInvestmentSymbolRef(tx.investmentSymbolRef ?? '');
  };

  const handleSaveTransaction = async (event: React.FormEvent) => {
    event.preventDefault();
    setFeedback(null);
    const trimmedAmount = amount.trim();
    if (!POSITIVE_DECIMAL_PATTERN.test(trimmedAmount)) {
      setFeedback({
        kind: 'error',
        text: 'Amount must be a positive decimal greater than zero (up to 4 decimal places).',
      });
      return;
    }
    if (!categoryId) {
      setFeedback({ kind: 'error', text: 'Please select a transaction category.' });
      return;
    }
    if (!transactionDate) {
      setFeedback({ kind: 'error', text: 'Transaction date is required.' });
      return;
    }

    setFormBusy(true);
    try {
      if (editingTx) {
        await expenseApi.updateTransaction(editingTx.id, {
          txType,
          amount: trimmedAmount,
          currency,
          transactionDate,
          categoryId,
          merchant: merchant.trim() || null,
          note: note.trim() || null,
          investmentSymbolRef:
            txType === 'INVESTMENT_CONTRIBUTION' ? investmentSymbolRef.trim() || null : null,
          expectedVersion: editingTx.version,
        });
        setFeedback({ kind: 'success', text: 'Transaction updated.' });
      } else {
        await expenseApi.createTransaction({
          txType,
          amount: trimmedAmount,
          currency,
          transactionDate,
          categoryId,
          merchant: merchant.trim() || null,
          note: note.trim() || null,
          investmentSymbolRef:
            txType === 'INVESTMENT_CONTRIBUTION' ? investmentSymbolRef.trim() || null : null,
        });
        setFeedback({ kind: 'success', text: 'Transaction recorded in your ledger.' });
      }
      resetForm();
      await Promise.all([loadWorkspace(true), invalidateBudgetAndAnalyticsQueries()]);
    } catch (err) {
      setFeedback({
        kind: 'error',
        text: err instanceof FinMindApiError ? err.problem.detail : 'Unable to save transaction.',
      });
    } finally {
      setFormBusy(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget) {
      return;
    }
    setDeleteBusy(true);
    setFeedback(null);
    try {
      await expenseApi.deleteTransaction(deleteTarget.id);
      if (inspectedTx?.id === deleteTarget.id) {
        setInspectedTx(null);
      }
      if (editingTx?.id === deleteTarget.id) {
        resetForm();
      }
      setDeleteTarget(null);
      setFeedback({ kind: 'success', text: 'Transaction deleted.' });
      await Promise.all([loadWorkspace(true), invalidateBudgetAndAnalyticsQueries()]);
    } catch (err) {
      setFeedback({
        kind: 'error',
        text: err instanceof FinMindApiError ? err.problem.detail : 'Unable to delete transaction.',
      });
    } finally {
      setDeleteBusy(false);
    }
  };

  const handleCreateCategory = async (event: React.FormEvent) => {
    event.preventDefault();
    setFeedback(null);
    const trimmed = newCategoryName.trim();
    if (!trimmed) {
      setFeedback({ kind: 'error', text: 'Custom category name is required.' });
      return;
    }
    setCategoryBusy(true);
    try {
      const created = await expenseApi.createCategory(trimmed, newCategoryType);
      setNewCategoryName('');
      setCategories((prev) => [...prev, created]);
      setCategoryId(created.id);
      setFeedback({ kind: 'success', text: `Custom category "${created.name}" created.` });
    } catch (err) {
      setFeedback({
        kind: 'error',
        text: err instanceof FinMindApiError ? err.problem.detail : 'Unable to create category.',
      });
    } finally {
      setCategoryBusy(false);
    }
  };

  const handleLoadMore = async () => {
    if (!nextCursor || loadingMore) {
      return;
    }
    setLoadingMore(true);
    try {
      const res = await expenseApi.listTransactions(currentFilters(nextCursor));
      setTransactions((prev) => [...prev, ...res.items]);
      setNextCursor(res.page.nextCursor);
      setHasMore(res.page.hasMore);
    } catch (err) {
      setFeedback({
        kind: 'error',
        text: err instanceof FinMindApiError ? err.problem.detail : 'Unable to load next page.',
      });
    } finally {
      setLoadingMore(false);
    }
  };

  const handleExportCsv = async () => {
    setExportBusy(true);
    setFeedback(null);
    try {
      const csvText = await expenseApi.exportTransactionsCsv({
        txType: filterType,
        categoryId: filterCategoryId || undefined,
        fromDate: filterFromDate || undefined,
        toDate: filterToDate || undefined,
      });
      triggerCsvDownload('finmind-transactions.csv', csvText);
      setFeedback({ kind: 'success', text: 'Exported transactions CSV.' });
    } catch (err) {
      setFeedback({
        kind: 'error',
        text: err instanceof FinMindApiError ? err.problem.detail : 'Unable to export CSV.',
      });
    } finally {
      setExportBusy(false);
    }
  };

  return (
    <section aria-labelledby="expenses-page-title" className="fm-stack">
      <div className="fm-card">
        <p className="fm-eyebrow">Authoritative Personal Ledger · INR Default (DEC-12 · DEC-13)</p>
        <h1 id="expenses-page-title" style={{ margin: '6px 0 8px' }}>
          {activeTab === 'ledger'
            ? 'Transactions & CSV Statement Import'
            : activeTab === 'budgets'
              ? 'Monthly Spending Budgets'
              : 'Deterministic Spending Analytics'}
        </h1>
        <p style={{ margin: '0 0 14px', color: 'var(--fm-text-muted)' }}>
          Record income, expenses, transfers, refunds, and SIP investment contributions, stage CSV
          statements through preview before explicit commit, and track deterministic monthly budgets
          and spending analytics.
        </p>

        <div className="fm-tabs" role="tablist" aria-label="Expenses workspace sections">
          <button
            type="button"
            role="tab"
            id="tab-ledger"
            aria-selected={activeTab === 'ledger'}
            className="fm-tab-btn"
            onClick={() => setActiveTab('ledger')}
          >
            Transactions &amp; CSV
          </button>
          <button
            type="button"
            role="tab"
            id="tab-budgets"
            aria-selected={activeTab === 'budgets'}
            className="fm-tab-btn"
            onClick={() => setActiveTab('budgets')}
          >
            Monthly Budgets
          </button>
          <button
            type="button"
            role="tab"
            id="tab-analytics"
            aria-selected={activeTab === 'analytics'}
            className="fm-tab-btn"
            onClick={() => setActiveTab('analytics')}
          >
            Spending Analytics
          </button>
        </div>
      </div>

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

      {loading && <LoadingSkeleton label="Loading transactions, categories, and imports" />}

      {!loading && loadError && (
        <div role="alert" className="fm-state-box fm-state-error">
          <p style={{ margin: '0 0 8px' }}>{loadError}</p>
          <button type="button" className="fm-btn" onClick={() => void loadWorkspace(true)}>
            Retry
          </button>
        </div>
      )}

      {!loading && !loadError && activeTab === 'budgets' && (
        <BudgetsSection categories={categories} />
      )}

      {!loading && !loadError && activeTab === 'analytics' && <ExpenseAnalyticsSection />}

      {!loading && !loadError && activeTab === 'ledger' && (
        <>
          {/* Create / Edit Transaction Card */}
          <article className="fm-card" aria-labelledby="tx-form-heading">
            <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
              <h2 id="tx-form-heading" style={{ margin: 0, fontSize: '1.15rem' }}>
                {editingTx ? 'Edit Transaction' : 'Record Manual Transaction'}
              </h2>
              {editingTx && (
                <button
                  type="button"
                  className="fm-btn fm-btn-secondary"
                  onClick={() => resetForm()}
                >
                  Cancel edit
                </button>
              )}
            </div>

            <form
              onSubmit={handleSaveTransaction}
              style={{
                marginTop: 14,
                display: 'grid',
                gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))',
                gap: 12,
              }}
            >
              <div className="fm-field">
                <label htmlFor="tx-type">Transaction type *</label>
                <select
                  id="tx-type"
                  value={txType}
                  onChange={(e) => setTxType(e.target.value as TransactionType)}
                >
                  {(Object.keys(TX_TYPE_LABELS) as TransactionType[]).map((t) => (
                    <option key={t} value={t}>
                      {TX_TYPE_LABELS[t]}
                    </option>
                  ))}
                </select>
              </div>

              <div className="fm-field">
                <label htmlFor="tx-amount">Amount (positive decimal) *</label>
                <input
                  id="tx-amount"
                  type="text"
                  inputMode="decimal"
                  placeholder="1250.50"
                  value={amount}
                  onChange={(e) => setAmount(e.target.value)}
                  required
                />
              </div>

              <div className="fm-field">
                <label htmlFor="tx-currency">Currency *</label>
                <select
                  id="tx-currency"
                  value={currency}
                  onChange={(e) => setCurrency(e.target.value)}
                >
                  <option value="INR">INR</option>
                  <option value="USD">USD</option>
                  <option value="EUR">EUR</option>
                  <option value="GBP">GBP</option>
                </select>
              </div>

              <div className="fm-field">
                <label htmlFor="tx-date">Transaction date *</label>
                <input
                  id="tx-date"
                  type="date"
                  value={transactionDate}
                  onChange={(e) => setTransactionDate(e.target.value)}
                  required
                />
              </div>

              <div className="fm-field">
                <label htmlFor="tx-category">Category *</label>
                <select
                  id="tx-category"
                  value={categoryId}
                  onChange={(e) => setCategoryId(e.target.value)}
                  required
                >
                  {categories.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name} ({c.categoryType}
                      {c.isSystem ? '' : ' · Custom'})
                    </option>
                  ))}
                </select>
              </div>

              <div className="fm-field">
                <label htmlFor="tx-merchant">Merchant / counterparty</label>
                <input
                  id="tx-merchant"
                  type="text"
                  maxLength={160}
                  placeholder="Swiggy, Employer, Nifty 50..."
                  value={merchant}
                  onChange={(e) => setMerchant(e.target.value)}
                />
              </div>

              {txType === 'INVESTMENT_CONTRIBUTION' && (
                <div className="fm-field">
                  <label htmlFor="tx-symbol">Investment symbol / fund ref</label>
                  <input
                    id="tx-symbol"
                    type="text"
                    maxLength={64}
                    placeholder="NIFTY50-SIP"
                    value={investmentSymbolRef}
                    onChange={(e) => setInvestmentSymbolRef(e.target.value)}
                  />
                </div>
              )}

              <div className="fm-field" style={{ gridColumn: '1 / -1' }}>
                <label htmlFor="tx-note">Note</label>
                <input
                  id="tx-note"
                  type="text"
                  maxLength={500}
                  placeholder="Optional context or memo"
                  value={note}
                  onChange={(e) => setNote(e.target.value)}
                />
              </div>

              <div style={{ gridColumn: '1 / -1' }}>
                <button type="submit" className="fm-btn" disabled={formBusy}>
                  {formBusy
                    ? 'Saving...'
                    : editingTx
                      ? 'Save transaction changes'
                      : 'Add transaction'}
                </button>
              </div>
            </form>

            {/* Quick Custom Category Creator */}
            <form
              onSubmit={handleCreateCategory}
              style={{
                marginTop: 16,
                paddingTop: 12,
                borderTop: '1px solid var(--fm-border)',
                display: 'flex',
                flexWrap: 'wrap',
                gap: 10,
                alignItems: 'flex-end',
              }}
            >
              <div className="fm-field" style={{ marginBottom: 0, flex: '1 1 200px' }}>
                <label htmlFor="custom-cat-name">New custom category</label>
                <input
                  id="custom-cat-name"
                  type="text"
                  maxLength={80}
                  placeholder="e.g. Pet Care, Freelance"
                  value={newCategoryName}
                  onChange={(e) => setNewCategoryName(e.target.value)}
                />
              </div>
              <div className="fm-field" style={{ marginBottom: 0, width: 170 }}>
                <label htmlFor="custom-cat-type">Category flow</label>
                <select
                  id="custom-cat-type"
                  value={newCategoryType}
                  onChange={(e) => setNewCategoryType(e.target.value as CategoryType)}
                >
                  <option value="EXPENSE">EXPENSE</option>
                  <option value="INCOME">INCOME</option>
                  <option value="TRANSFER">TRANSFER</option>
                  <option value="INVESTMENT">INVESTMENT</option>
                  <option value="GENERAL">GENERAL</option>
                </select>
              </div>
              <button type="submit" className="fm-btn fm-btn-secondary" disabled={categoryBusy}>
                {categoryBusy ? 'Adding...' : 'Create category'}
              </button>
            </form>
          </article>

          {/* Transaction List, Filters, Detail View & Export */}
          <article className="fm-card" aria-labelledby="tx-history-heading">
            <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
              <h2 id="tx-history-heading" style={{ margin: 0, fontSize: '1.15rem' }}>
                Transaction Ledger History
              </h2>
              <button
                type="button"
                className="fm-btn fm-btn-secondary"
                onClick={() => void handleExportCsv()}
                disabled={exportBusy}
              >
                {exportBusy ? 'Exporting...' : 'Export CSV'}
              </button>
            </div>

            {/* Filter controls */}
            <div
              style={{
                marginTop: 12,
                marginBottom: 14,
                display: 'grid',
                gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))',
                gap: 10,
              }}
            >
              <div className="fm-field" style={{ marginBottom: 0 }}>
                <label htmlFor="filter-type">Filter type</label>
                <select
                  id="filter-type"
                  value={filterType}
                  onChange={(e) => setFilterType(e.target.value as TransactionType | '')}
                >
                  <option value="">All types</option>
                  {(Object.keys(TX_TYPE_LABELS) as TransactionType[]).map((t) => (
                    <option key={t} value={t}>
                      {TX_TYPE_LABELS[t]}
                    </option>
                  ))}
                </select>
              </div>

              <div className="fm-field" style={{ marginBottom: 0 }}>
                <label htmlFor="filter-category">Filter category</label>
                <select
                  id="filter-category"
                  value={filterCategoryId}
                  onChange={(e) => setFilterCategoryId(e.target.value)}
                >
                  <option value="">All categories</option>
                  {categories.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name}
                    </option>
                  ))}
                </select>
              </div>

              <div className="fm-field" style={{ marginBottom: 0 }}>
                <label htmlFor="filter-source">Source</label>
                <select
                  id="filter-source"
                  value={filterSource}
                  onChange={(e) => setFilterSource(e.target.value as 'MANUAL' | 'CSV_IMPORT' | '')}
                >
                  <option value="">All sources</option>
                  <option value="MANUAL">Manual</option>
                  <option value="CSV_IMPORT">CSV Import</option>
                </select>
              </div>

              <div className="fm-field" style={{ marginBottom: 0 }}>
                <label htmlFor="filter-from">From date</label>
                <input
                  id="filter-from"
                  type="date"
                  value={filterFromDate}
                  onChange={(e) => setFilterFromDate(e.target.value)}
                />
              </div>

              <div className="fm-field" style={{ marginBottom: 0 }}>
                <label htmlFor="filter-to">To date</label>
                <input
                  id="filter-to"
                  type="date"
                  value={filterToDate}
                  onChange={(e) => setFilterToDate(e.target.value)}
                />
              </div>

              <div className="fm-field" style={{ marginBottom: 0 }}>
                <label htmlFor="filter-search">Search merchant / note</label>
                <input
                  id="filter-search"
                  type="search"
                  placeholder="Search..."
                  value={filterSearch}
                  onChange={(e) => setFilterSearch(e.target.value)}
                />
              </div>

              <div className="fm-field" style={{ marginBottom: 0 }}>
                <label htmlFor="filter-sort">Sort order</label>
                <select
                  id="filter-sort"
                  value={filterSort}
                  onChange={(e) =>
                    setFilterSort(
                      e.target.value as
                        | 'transactionDate:desc'
                        | 'transactionDate:asc'
                        | 'amount:desc'
                        | 'amount:asc',
                    )
                  }
                >
                  <option value="transactionDate:desc">Newest date first</option>
                  <option value="transactionDate:asc">Oldest date first</option>
                  <option value="amount:desc">Highest amount first</option>
                  <option value="amount:asc">Lowest amount first</option>
                </select>
              </div>
            </div>

            {inspectedTx && (
              <div
                className="fm-row-card"
                role="region"
                aria-label="Selected transaction details"
                style={{ marginBottom: 14 }}
              >
                <div className="fm-stack-sm">
                  <div className="fm-row-title">
                    <strong>Transaction Detail:</strong>
                    <span className="fm-badge fm-badge-teal">{inspectedTx.txType}</span>
                    <span>
                      {inspectedTx.currency} {inspectedTx.amount} on {inspectedTx.transactionDate}
                    </span>
                  </div>
                  <div style={{ fontSize: '0.86rem', color: 'var(--fm-text-muted)' }}>
                    Category: <strong>{inspectedTx.categoryName}</strong> · Source:{' '}
                    <code>{inspectedTx.sourceType}</code> · Version:{' '}
                    <code>v{inspectedTx.version}</code>
                    {inspectedTx.merchant ? ` · Merchant: ${inspectedTx.merchant}` : ''}
                    {inspectedTx.investmentSymbolRef
                      ? ` · Symbol: ${inspectedTx.investmentSymbolRef}`
                      : ''}
                    {inspectedTx.note ? ` · Note: ${inspectedTx.note}` : ''}
                  </div>
                </div>
                <button
                  type="button"
                  className="fm-btn fm-btn-secondary"
                  onClick={() => setInspectedTx(null)}
                >
                  Close detail
                </button>
              </div>
            )}

            {transactions.length === 0 ? (
              <p style={{ color: 'var(--fm-text-muted)', margin: '8px 0 0' }}>
                No transactions match the current filters. Add a manual transaction above or import
                a CSV statement below.
              </p>
            ) : (
              <div className="fm-table-wrap">
                <table className="fm-table" aria-label="User transactions">
                  <thead>
                    <tr>
                      <th>Date</th>
                      <th>Type</th>
                      <th>Category</th>
                      <th>Merchant / Note</th>
                      <th>Amount</th>
                      <th>Source</th>
                      <th>Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {transactions.map((tx) => (
                      <tr key={tx.id}>
                        <td>{tx.transactionDate}</td>
                        <td>
                          <span className="fm-badge">{tx.txType}</span>
                        </td>
                        <td>{tx.categoryName}</td>
                        <td>
                          <strong>{tx.merchant ?? '—'}</strong>
                          {tx.note && (
                            <div style={{ fontSize: '0.8rem', color: 'var(--fm-text-muted)' }}>
                              {tx.note}
                            </div>
                          )}
                        </td>
                        <td>
                          <strong>
                            {tx.currency} {tx.amount}
                          </strong>
                        </td>
                        <td>
                          <span className="fm-badge">{tx.sourceType}</span>
                        </td>
                        <td>
                          <div className="fm-row-title">
                            <button
                              type="button"
                              className="fm-btn fm-btn-secondary"
                              aria-label={`View transaction ${tx.merchant ?? tx.id}`}
                              onClick={() => setInspectedTx(tx)}
                            >
                              Details
                            </button>
                            <button
                              type="button"
                              className="fm-btn fm-btn-secondary"
                              aria-label={`Edit transaction ${tx.merchant ?? tx.id}`}
                              onClick={() => startEdit(tx)}
                            >
                              Edit
                            </button>
                            <button
                              type="button"
                              className="fm-btn fm-btn-danger"
                              aria-label={`Delete transaction ${tx.merchant ?? tx.id}`}
                              onClick={() => setDeleteTarget(tx)}
                            >
                              Delete
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            {hasMore && (
              <div style={{ marginTop: 12 }}>
                <button
                  type="button"
                  className="fm-btn fm-btn-secondary"
                  disabled={loadingMore}
                  onClick={() => void handleLoadMore()}
                >
                  {loadingMore ? 'Loading more...' : 'Load next page'}
                </button>
              </div>
            )}
          </article>

          {/* Two-Step CSV Import Pipeline */}
          <CsvImportSection
            recentBatches={recentBatches}
            onImportCommitted={async () => {
              await Promise.all([loadWorkspace(true), invalidateBudgetAndAnalyticsQueries()]);
            }}
          />
        </>
      )}

      <ConfirmDialog
        open={deleteTarget !== null}
        title="Delete transaction?"
        description={
          deleteTarget
            ? `This will remove the ${deleteTarget.txType} transaction (${deleteTarget.currency} ${deleteTarget.amount} on ${deleteTarget.transactionDate}) from your active ledger.`
            : ''
        }
        confirmLabel="Confirm delete"
        busy={deleteBusy}
        destructive
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => setDeleteTarget(null)}
      />
    </section>
  );
};

export const ExpensesWorkspacePage: React.FC = () => (
  <OptionalQueryProvider>
    <ExpensesWorkspaceInner />
  </OptionalQueryProvider>
);

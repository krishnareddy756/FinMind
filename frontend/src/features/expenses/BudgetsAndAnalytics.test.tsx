import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ExpensesWorkspacePage } from './ExpensesWorkspacePage';
import { budgetAnalyticsApi } from './budgetAnalyticsApi';
import { expenseApi, type CategoryDto } from './expenseApi';

vi.mock('./expenseApi', () => ({
  expenseApi: {
    listCategories: vi.fn(),
    createCategory: vi.fn(),
    listTransactions: vi.fn(),
    getTransaction: vi.fn(),
    createTransaction: vi.fn(),
    updateTransaction: vi.fn(),
    deleteTransaction: vi.fn(),
    exportTransactionsCsv: vi.fn(),
    uploadImportCsv: vi.fn(),
    listImportBatches: vi.fn(),
    configureImportMapping: vi.fn(),
    getImportPreview: vi.fn(),
    commitImportBatch: vi.fn(),
    downloadImportRejectionsCsv: vi.fn(),
  },
}));

vi.mock('./budgetAnalyticsApi', () => ({
  budgetAnalyticsApi: {
    listBudgets: vi.fn(),
    createBudget: vi.fn(),
    updateBudget: vi.fn(),
    deleteBudget: vi.fn(),
    getBudgetStatus: vi.fn(),
    getExpenseSummary: vi.fn(),
    getExpenseBreakdown: vi.fn(),
    getSpendingComparison: vi.fn(),
    getDashboardTrends: vi.fn(),
    getDashboardSavings: vi.fn(),
  },
}));

const SEEDED_CATEGORIES: CategoryDto[] = [
  {
    id: '00000000-0000-4000-8000-000000000102',
    name: 'Food',
    categoryType: 'EXPENSE',
    isSystem: true,
    isActive: true,
    version: 0,
  },
  {
    id: '00000000-0000-4000-8000-000000000201',
    name: 'Salary',
    categoryType: 'INCOME',
    isSystem: true,
    isActive: true,
    version: 0,
  },
];

describe('Monthly Budgets & Deterministic Spending Analytics (M5)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(expenseApi.listCategories).mockResolvedValue({ items: SEEDED_CATEGORIES });
    vi.mocked(expenseApi.listTransactions).mockResolvedValue({
      items: [],
      page: { limit: 15, returnedCount: 0, nextCursor: null, hasMore: false },
    });
    vi.mocked(expenseApi.listImportBatches).mockResolvedValue({
      items: [],
      page: { limit: 8, returnedCount: 0, nextCursor: null, hasMore: false },
    });
  });

  it('creates, edits, renders over-budget progress bars, and deletes monthly budgets', async () => {
    const user = userEvent.setup({ delay: null });
    const currentYm = new Date().toISOString().slice(0, 7);

    vi.mocked(budgetAnalyticsApi.listBudgets)
      .mockResolvedValueOnce({ items: [] })
      .mockResolvedValue({
        items: [
          {
            id: 'b-food-1',
            categoryId: '00000000-0000-4000-8000-000000000102',
            categoryName: 'Food',
            periodYm: currentYm,
            limitAmount: '10000.0000',
            currency: 'INR',
            rolloverEnabled: false,
            version: 0,
          },
        ],
      });

    vi.mocked(budgetAnalyticsApi.getBudgetStatus)
      .mockResolvedValueOnce({
        periodYm: currentYm,
        isPeriodComplete: false,
        coverageDisclosure: `Partial month through ${currentYm}-17 (calendar-month basis; fiscal-year rules pending OQ-34).`,
        overallBudget: null,
        categoryBudgets: [],
      })
      .mockResolvedValue({
        periodYm: currentYm,
        isPeriodComplete: false,
        coverageDisclosure: `Partial month through ${currentYm}-17 (calendar-month basis; fiscal-year rules pending OQ-34).`,
        overallBudget: null,
        categoryBudgets: [
          {
            budgetId: 'b-food-1',
            categoryId: '00000000-0000-4000-8000-000000000102',
            categoryName: 'Food',
            periodYm: currentYm,
            currency: 'INR',
            limitAmount: '10000.0000',
            spentAmount: '12450.5000',
            remainingAmount: '-2450.5000',
            utilizationPct: '124.5050',
            isOverBudget: true,
          },
        ],
      });

    vi.mocked(budgetAnalyticsApi.createBudget).mockResolvedValue({
      id: 'b-food-1',
      categoryId: '00000000-0000-4000-8000-000000000102',
      categoryName: 'Food',
      periodYm: currentYm,
      limitAmount: '10000.0000',
      currency: 'INR',
      rolloverEnabled: false,
      version: 0,
    });
    vi.mocked(budgetAnalyticsApi.updateBudget).mockResolvedValue({
      id: 'b-food-1',
      categoryId: '00000000-0000-4000-8000-000000000102',
      categoryName: 'Food',
      periodYm: currentYm,
      limitAmount: '15000.0000',
      currency: 'INR',
      rolloverEnabled: false,
      version: 1,
    });
    vi.mocked(budgetAnalyticsApi.deleteBudget).mockResolvedValue(undefined);

    render(<ExpensesWorkspacePage />);
    await waitFor(() => expect(screen.getByRole('tab', { name: 'Monthly Budgets' })).toBeVisible());

    await user.click(screen.getByRole('tab', { name: 'Monthly Budgets' }));
    await waitFor(() =>
      expect(screen.getByText(`No budgets configured for ${currentYm}`)).toBeInTheDocument(),
    );
    expect(screen.getByText(/Incomplete reporting period:/i)).toBeInTheDocument();

    // INCOME categories must be excluded from spending budget dropdown
    const scopeSelect = screen.getByLabelText('Budget scope');
    expect(scopeSelect).not.toHaveTextContent('Salary');

    await user.selectOptions(scopeSelect, '00000000-0000-4000-8000-000000000102');
    await user.type(screen.getByLabelText(/Monthly limit amount/i), '10000.00');
    await user.click(screen.getByRole('button', { name: 'Save budget' }));

    await waitFor(() => expect(budgetAnalyticsApi.createBudget).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(screen.getByText('Over Budget')).toBeInTheDocument());
    expect(screen.getByText('124.51%')).toBeInTheDocument();

    // Edit budget limit
    await user.click(screen.getByRole('button', { name: /Edit budget Food/i }));
    const limitInput = screen.getByLabelText(/Monthly limit amount/i);
    await user.clear(limitInput);
    await user.type(limitInput, '15000.00');
    await user.click(screen.getByRole('button', { name: 'Update budget' }));
    await waitFor(() =>
      expect(budgetAnalyticsApi.updateBudget).toHaveBeenCalledWith('b-food-1', {
        limitAmount: '15000.00',
        rolloverEnabled: false,
        expectedVersion: 0,
      }),
    );

    // Delete budget with ConfirmDialog
    await user.click(screen.getByRole('button', { name: /Delete budget Food/i }));
    await user.click(screen.getByRole('button', { name: 'Delete budget' }));
    await waitFor(() => expect(budgetAnalyticsApi.deleteBudget).toHaveBeenCalledWith('b-food-1'));
  });

  it('renders 5-type per-currency summaries, category breakdown, MoM comparison, trends, and gated OQ-26 savings disclosure without fake zeros', async () => {
    const user = userEvent.setup({ delay: null });
    const currentYm = new Date().toISOString().slice(0, 7);

    vi.mocked(budgetAnalyticsApi.getExpenseSummary).mockResolvedValue({
      dataStatus: 'AVAILABLE',
      periodStart: `${currentYm}-01`,
      periodEnd: `${currentYm}-28`,
      isPeriodComplete: false,
      coverageDisclosure: 'Partial period through today (pending OQ-34).',
      currencyBreakdowns: [
        {
          currency: 'INR',
          totalIncome: '100000.0000',
          totalExpenses: '22000.0000',
          totalRefunds: '500.0000',
          totalTransfers: '10000.0000',
          totalInvestmentContributions: '15000.0000',
          netCashFlow: '78000.0000',
          transactionCount: 6,
        },
        {
          currency: 'USD',
          totalIncome: '0.0000',
          totalExpenses: '80.0000',
          totalRefunds: '0.0000',
          totalTransfers: '0.0000',
          totalInvestmentContributions: '0.0000',
          netCashFlow: '-80.0000',
          transactionCount: 1,
        },
      ],
      calculationDisclosure: {
        formulaVersion: 'CASHFLOW_INCOME_MINUS_EXPENSE_V1',
        formulaStatus: 'PROVISIONAL_PENDING_PO_APPROVAL',
        includedTypes: ['INCOME', 'EXPENSE'],
        excludedTypes: ['REFUND', 'TRANSFER', 'INVESTMENT_CONTRIBUTION'],
        pendingRuleRef: 'OQ-26',
        isPeriodComplete: false,
        coverageDisclosure: 'Partial period through today (pending OQ-34).',
      },
    });

    vi.mocked(budgetAnalyticsApi.getExpenseBreakdown).mockResolvedValue({
      dataStatus: 'AVAILABLE',
      periodStart: `${currentYm}-01`,
      periodEnd: `${currentYm}-28`,
      isPeriodComplete: false,
      coverageDisclosure: null,
      txType: 'EXPENSE',
      currencyGroups: [
        {
          currency: 'INR',
          totalAmount: '22000.0000',
          categories: [
            {
              categoryId: '00000000-0000-4000-8000-000000000102',
              categoryName: 'Food',
              amount: '22000.0000',
              sharePct: '100.0000',
              transactionCount: 4,
            },
          ],
        },
      ],
    });

    vi.mocked(budgetAnalyticsApi.getSpendingComparison).mockResolvedValue({
      dataStatus: 'AVAILABLE',
      currentPeriod: {
        periodYm: currentYm,
        periodStart: `${currentYm}-01`,
        periodEnd: `${currentYm}-28`,
        isPeriodComplete: false,
        coverageDisclosure: 'Current period incomplete.',
      },
      baselinePeriod: {
        periodYm: '2026-10',
        periodStart: '2026-10-01',
        periodEnd: '2026-10-31',
        isPeriodComplete: true,
        coverageDisclosure: null,
      },
      currencyComparisons: [
        {
          currency: 'INR',
          currentTotal: '22000.0000',
          baselineTotal: '0.0000',
          absoluteDelta: '22000.0000',
          percentageDelta: null,
          categoryDeltas: [
            {
              categoryId: '00000000-0000-4000-8000-000000000102',
              categoryName: 'Food',
              currentAmount: '22000.0000',
              baselineAmount: '0.0000',
              absoluteDelta: '22000.0000',
              percentageDelta: null,
            },
          ],
        },
      ],
      calculationDisclosure: {
        formulaVersion: 'MOM_EXPENSE_DELTA_V1',
        formulaStatus: 'APPROVED_DETERMINISTIC',
        includedTypes: ['EXPENSE'],
        excludedTypes: ['INCOME', 'REFUND', 'TRANSFER', 'INVESTMENT_CONTRIBUTION'],
        pendingRuleRef: 'OQ-34',
        isPeriodComplete: false,
        coverageDisclosure: 'Current period incomplete.',
      },
      freshness: {
        source: 'expense-service',
        dataStatus: 'AVAILABLE',
        isStale: false,
        valuationAt: '2026-12-17T10:00:00Z',
        retrievedAt: '2026-12-17T10:00:00Z',
        staleSince: null,
        delayClass: 'NOT_APPLICABLE',
        providerMessage: null,
      },
    });

    vi.mocked(budgetAnalyticsApi.getDashboardTrends).mockResolvedValue({
      dataStatus: 'AVAILABLE',
      fromDate: '2026-07-01',
      toDate: '2026-12-31',
      granularity: 'MONTHLY',
      reportingCurrency: 'INR',
      cashFlowSeries: [
        {
          periodKey: currentYm,
          periodStart: `${currentYm}-01`,
          periodEnd: `${currentYm}-28`,
          isPeriodComplete: false,
          currency: 'INR',
          income: '100000.0000',
          expenses: '22000.0000',
          netCashFlow: '78000.0000',
        },
      ],
      portfolioSeries: { dataStatus: 'UNAVAILABLE', points: [] },
      fxConversion: {
        fxStatus: 'FX_UNAVAILABLE_PER_CURRENCY_ONLY',
        reportingCurrency: 'INR',
        fxRatesUsed: [],
        disclosure: 'FX gated OQ-12',
      },
      freshness: {
        source: 'expense-service',
        dataStatus: 'AVAILABLE',
        isStale: false,
        valuationAt: '2026-12-17T10:00:00Z',
        retrievedAt: '2026-12-17T10:00:00Z',
        staleSince: null,
        delayClass: 'NOT_APPLICABLE',
        providerMessage: null,
      },
    });

    vi.mocked(budgetAnalyticsApi.getDashboardSavings).mockResolvedValue({
      dataStatus: 'UNAVAILABLE',
      periodStart: `${currentYm}-01`,
      periodEnd: `${currentYm}-28`,
      reportingCurrency: 'INR',
      savingsByCurrency: [],
      calculationDisclosure: {
        formulaVersion: 'SAVINGS_RATE_GATED_OQ_26',
        formulaStatus: 'PROVISIONAL_PENDING_PO_APPROVAL',
        includedTypes: [],
        excludedTypes: ['INCOME', 'EXPENSE', 'REFUND', 'TRANSFER', 'INVESTMENT_CONTRIBUTION'],
        pendingRuleRef: 'OQ-26',
        isPeriodComplete: false,
        coverageDisclosure:
          'Savings-rate calculation is gated pending Product-Owner approval of OQ-26.',
      },
      fxConversion: {
        fxStatus: 'SINGLE_CURRENCY_NO_FX_NEEDED',
        reportingCurrency: 'INR',
        fxRatesUsed: [],
        disclosure: null,
      },
      freshness: {
        source: 'analytics-service',
        dataStatus: 'UNAVAILABLE',
        isStale: false,
        valuationAt: null,
        retrievedAt: '2026-12-17T10:00:00Z',
        staleSince: null,
        delayClass: 'NOT_APPLICABLE',
        providerMessage: 'Gated OQ-26',
      },
    });

    render(<ExpensesWorkspacePage />);
    await waitFor(() =>
      expect(screen.getByRole('tab', { name: 'Spending Analytics' })).toBeVisible(),
    );

    await user.click(screen.getByRole('tab', { name: 'Spending Analytics' }));

    await waitFor(() => expect(screen.getByTestId('summary-INR')).toBeInTheDocument());
    expect(screen.getByTestId('summary-USD')).toBeInTheDocument();
    expect(screen.getByText(/Multi-currency isolation \(OQ-12 \/ BR-15\)/i)).toBeInTheDocument();
    expect(screen.getAllByText('N/A (no baseline spend)').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('Savings Rate (Gated — Pending OQ-26)')).toBeInTheDocument();
    expect(
      screen.getByText(
        /Savings-rate calculation is gated pending Product-Owner approval of OQ-26/i,
      ),
    ).toBeInTheDocument();
  });
});

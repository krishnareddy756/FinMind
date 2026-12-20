import { apiRequest, createCorrelationId } from '../../shared/api/httpClient';

export type DataAvailabilityStatus = 'AVAILABLE' | 'PARTIAL' | 'STALE' | 'UNAVAILABLE' | 'EMPTY';
export type FxStatus =
  'SINGLE_CURRENCY_NO_FX_NEEDED' | 'CONVERTED' | 'FX_UNAVAILABLE_PER_CURRENCY_ONLY';

export interface CalculationDisclosure {
  formulaVersion: string;
  formulaStatus: string;
  includedTypes: string[];
  excludedTypes: string[];
  pendingRuleRef: string | null;
  isPeriodComplete: boolean;
  coverageDisclosure: string | null;
}

export interface FxConversionMetadata {
  fxStatus: FxStatus;
  reportingCurrency: string;
  fxRatesUsed: Array<{
    baseCurrency: string;
    quoteCurrency: string;
    rate: string;
    rateSource: string;
    effectiveAt: string;
    retrievedAt: string;
  }>;
  disclosure: string | null;
}

export interface FreshnessMetadata {
  source: string;
  dataStatus: DataAvailabilityStatus;
  isStale: boolean;
  valuationAt: string | null;
  retrievedAt: string;
  staleSince: string | null;
  delayClass: string;
  providerMessage: string | null;
}

export interface BudgetDto {
  id: string;
  categoryId: string | null;
  categoryName: string | null;
  periodYm: string;
  limitAmount: string;
  currency: string;
  rolloverEnabled: boolean;
  version: number;
}

export interface CreateBudgetInput {
  categoryId?: string | null | undefined;
  periodYm: string;
  limitAmount: string;
  currency?: string | undefined;
  rolloverEnabled?: boolean | undefined;
}

export interface UpdateBudgetInput {
  limitAmount?: string | undefined;
  rolloverEnabled?: boolean | undefined;
  expectedVersion: number;
}

export interface BudgetUtilizationDto {
  budgetId: string;
  categoryId: string | null;
  categoryName: string | null;
  periodYm: string;
  currency: string;
  limitAmount: string;
  spentAmount: string;
  remainingAmount: string;
  utilizationPct: string;
  isOverBudget: boolean;
}

export interface BudgetStatusResponse {
  periodYm: string;
  isPeriodComplete: boolean;
  coverageDisclosure: string | null;
  overallBudget: BudgetUtilizationDto | null;
  categoryBudgets: BudgetUtilizationDto[];
}

export interface CurrencySummaryBreakdown {
  currency: string;
  totalIncome: string;
  totalExpenses: string;
  totalRefunds: string;
  totalTransfers: string;
  totalInvestmentContributions: string;
  netCashFlow: string;
  transactionCount: number;
}

export interface ExpensePeriodSummaryResponse {
  dataStatus: DataAvailabilityStatus;
  periodStart: string;
  periodEnd: string;
  isPeriodComplete: boolean;
  coverageDisclosure: string | null;
  currencyBreakdowns: CurrencySummaryBreakdown[];
  calculationDisclosure: CalculationDisclosure;
}

export interface CategoryBreakdownItem {
  categoryId: string;
  categoryName: string;
  amount: string;
  sharePct: string | null;
  transactionCount: number;
}

export interface CurrencyBreakdownGroup {
  currency: string;
  totalAmount: string;
  categories: CategoryBreakdownItem[];
}

export interface ExpenseBreakdownResponse {
  dataStatus: DataAvailabilityStatus;
  periodStart: string;
  periodEnd: string;
  isPeriodComplete: boolean;
  coverageDisclosure: string | null;
  txType: 'EXPENSE' | 'INCOME';
  currencyGroups: CurrencyBreakdownGroup[];
}

export interface PeriodWindowMeta {
  periodYm: string;
  periodStart: string;
  periodEnd: string;
  isPeriodComplete: boolean;
  coverageDisclosure: string | null;
}

export interface CategoryDeltaDto {
  categoryId: string;
  categoryName: string;
  currentAmount: string;
  baselineAmount: string;
  absoluteDelta: string;
  percentageDelta: string | null;
}

export interface CurrencySpendingComparisonDto {
  currency: string;
  currentTotal: string;
  baselineTotal: string;
  absoluteDelta: string;
  percentageDelta: string | null;
  categoryDeltas: CategoryDeltaDto[];
}

export interface SpendingComparisonResponse {
  dataStatus: DataAvailabilityStatus;
  currentPeriod: PeriodWindowMeta;
  baselinePeriod: PeriodWindowMeta;
  currencyComparisons: CurrencySpendingComparisonDto[];
  calculationDisclosure: CalculationDisclosure;
  freshness: FreshnessMetadata;
}

export interface CashFlowTrendPoint {
  periodKey: string;
  periodStart: string;
  periodEnd: string;
  isPeriodComplete: boolean;
  currency: string;
  income: string;
  expenses: string;
  netCashFlow: string;
}

export interface TrendsResponse {
  dataStatus: DataAvailabilityStatus;
  fromDate: string;
  toDate: string;
  granularity: 'MONTHLY' | 'WEEKLY';
  reportingCurrency: string;
  cashFlowSeries: CashFlowTrendPoint[];
  portfolioSeries: {
    dataStatus: DataAvailabilityStatus;
    points: Array<{ snapshotDate: string; currency: string; currentValue: string | null }>;
  };
  fxConversion: FxConversionMetadata;
  freshness: FreshnessMetadata;
}

export interface SavingsWidgetResponse {
  dataStatus: DataAvailabilityStatus;
  periodStart: string;
  periodEnd: string;
  reportingCurrency: string;
  savingsByCurrency: Array<{
    currency: string;
    incomeAmount: string;
    expenseAmount: string;
    savingsAmount: string;
    savingsRatePct: string | null;
  }>;
  calculationDisclosure: CalculationDisclosure;
  fxConversion: FxConversionMetadata;
  freshness: FreshnessMetadata;
}

function toQueryString(
  params: Record<string, string | number | boolean | null | undefined>,
): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') {
      sp.set(k, String(v));
    }
  }
  const qs = sp.toString();
  return qs ? `?${qs}` : '';
}

export const budgetAnalyticsApi = {
  listBudgets(periodYm?: string): Promise<{ items: BudgetDto[] }> {
    return apiRequest(`/api/v1/budgets${toQueryString({ periodYm })}`);
  },

  createBudget(
    input: CreateBudgetInput,
    idempotencyKey = createCorrelationId(),
  ): Promise<BudgetDto> {
    return apiRequest('/api/v1/budgets', {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        categoryId: input.categoryId ?? null,
        periodYm: input.periodYm,
        limitAmount: input.limitAmount,
        currency: input.currency ?? 'INR',
        rolloverEnabled: input.rolloverEnabled ?? false,
      }),
    });
  },

  updateBudget(budgetId: string, input: UpdateBudgetInput): Promise<BudgetDto> {
    return apiRequest(`/api/v1/budgets/${encodeURIComponent(budgetId)}`, {
      method: 'PATCH',
      headers: { 'If-Match': `W/"${input.expectedVersion}"` },
      body: JSON.stringify(input),
    });
  },

  deleteBudget(budgetId: string): Promise<void> {
    return apiRequest(`/api/v1/budgets/${encodeURIComponent(budgetId)}`, {
      method: 'DELETE',
    });
  },

  getBudgetStatus(periodYm: string): Promise<BudgetStatusResponse> {
    return apiRequest(`/api/v1/budgets/status${toQueryString({ periodYm })}`);
  },

  getExpenseSummary(params: {
    periodYm?: string | undefined;
    fromDate?: string | undefined;
    toDate?: string | undefined;
  }): Promise<ExpensePeriodSummaryResponse> {
    return apiRequest(
      `/api/v1/expenses/summary${toQueryString({
        periodYm: params.periodYm,
        fromDate: params.fromDate,
        toDate: params.toDate,
      })}`,
    );
  },

  getExpenseBreakdown(params: {
    periodYm?: string | undefined;
    fromDate?: string | undefined;
    toDate?: string | undefined;
    txType?: 'EXPENSE' | 'INCOME' | undefined;
    currency?: string | undefined;
  }): Promise<ExpenseBreakdownResponse> {
    return apiRequest(
      `/api/v1/expenses/breakdown${toQueryString({
        periodYm: params.periodYm,
        fromDate: params.fromDate,
        toDate: params.toDate,
        txType: params.txType ?? 'EXPENSE',
        currency: params.currency,
      })}`,
    );
  },

  getSpendingComparison(
    currentPeriodYm: string,
    baselinePeriodYm?: string,
    currency?: string,
  ): Promise<SpendingComparisonResponse> {
    return apiRequest(
      `/api/v1/analytics/spending-comparison${toQueryString({
        currentPeriodYm,
        baselinePeriodYm,
        currency,
      })}`,
    );
  },

  getDashboardTrends(
    fromDate: string,
    toDate: string,
    granularity: 'MONTHLY' | 'WEEKLY' = 'MONTHLY',
    reportingCurrency = 'INR',
  ): Promise<TrendsResponse> {
    return apiRequest(
      `/api/v1/dashboard/trends${toQueryString({
        fromDate,
        toDate,
        granularity,
        reportingCurrency,
      })}`,
    );
  },

  getDashboardSavings(params: {
    periodYm?: string | undefined;
    fromDate?: string | undefined;
    toDate?: string | undefined;
    reportingCurrency?: string | undefined;
  }): Promise<SavingsWidgetResponse> {
    return apiRequest(
      `/api/v1/dashboard/savings${toQueryString({
        periodYm: params.periodYm,
        fromDate: params.fromDate,
        toDate: params.toDate,
        reportingCurrency: params.reportingCurrency ?? 'INR',
      })}`,
    );
  },
};

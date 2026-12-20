export const queryKeys = {
  profile: ['me', 'profile'] as const,
  consents: ['consents'] as const,
  connections: ['connections'] as const,
  transactions: (filters: Record<string, string | undefined>) => ['transactions', filters] as const,
  budgetsRoot: (userId: string) => ['budgets', userId] as const,
  budgetsList: (userId: string, periodYm: string) => ['budgets', userId, 'list', periodYm] as const,
  budgetStatus: (userId: string, periodYm: string) =>
    ['budgets', userId, 'status', periodYm] as const,
  expenseAnalyticsRoot: (userId: string) => ['expense-analytics', userId] as const,
  expenseSummary: (userId: string, periodKey: string) =>
    ['expense-analytics', userId, 'summary', periodKey] as const,
  expenseBreakdown: (userId: string, periodKey: string, txType: string) =>
    ['expense-analytics', userId, 'breakdown', periodKey, txType] as const,
  spendingComparison: (userId: string, currentPeriodYm: string, baselinePeriodYm: string) =>
    ['expense-analytics', userId, 'comparison', currentPeriodYm, baselinePeriodYm] as const,
  spendingTrends: (userId: string, fromDate: string, toDate: string, granularity: string) =>
    ['expense-analytics', userId, 'trends', fromDate, toDate, granularity] as const,
  savingsWidget: (userId: string, periodKey: string) =>
    ['expense-analytics', userId, 'savings', periodKey] as const,
  dashboardOverview: (period: string) => ['dashboard', 'overview', period] as const,
  portfolioSummary: ['portfolio', 'summary'] as const,
  newsFeed: (market?: string) => ['news', 'feed', market ?? 'ALL'] as const,
  aiConversations: ['ai', 'conversations'] as const,
};

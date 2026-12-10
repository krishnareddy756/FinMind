export const queryKeys = {
  profile: ['me', 'profile'] as const,
  consents: ['consents'] as const,
  connections: ['connections'] as const,
  transactions: (filters: Record<string, string | undefined>) => ['transactions', filters] as const,
  dashboardOverview: (period: string) => ['dashboard', 'overview', period] as const,
  portfolioSummary: ['portfolio', 'summary'] as const,
  newsFeed: (market?: string) => ['news', 'feed', market ?? 'ALL'] as const,
  aiConversations: ['ai', 'conversations'] as const,
};

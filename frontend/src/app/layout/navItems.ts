export interface NavItem {
  to: string;
  label: string;
  shortLabel: string;
}

export const PRIMARY_NAV_ITEMS: readonly NavItem[] = [
  { to: '/overview', label: 'Overview', shortLabel: 'Home' },
  { to: '/portfolio', label: 'Portfolio', shortLabel: 'Portfolio' },
  { to: '/expenses', label: 'Expenses & Budgets', shortLabel: 'Expenses' },
  { to: '/news', label: 'Financial News', shortLabel: 'News' },
  { to: '/ai-cfo', label: 'AI CFO', shortLabel: 'AI CFO' },
  { to: '/settings', label: 'Settings', shortLabel: 'Settings' },
];

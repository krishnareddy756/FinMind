import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { MoneyDisplay } from './MoneyDisplay';
import { formatDecimalString } from './moneyFormat';
import {
  EmptyState,
  ErrorCallout,
  LoadingSkeleton,
  PartialDataNotice,
  StaleBanner,
  UnavailableCard,
} from '../states/FinancialStates';

describe('Financial Precision & Six-State UI Foundation', () => {
  it('formats INR and USD exact decimal strings without float arithmetic', () => {
    expect(formatDecimalString('1254300.5000', 'INR')).toBe('₹12,54,300.50');
    expect(formatDecimalString('-4500.2500', 'INR')).toBe('-₹4,500.25');
    expect(formatDecimalString('1234567.8900', 'USD', true)).toBe('+$1,234,567.89');
  });

  it('never renders zero currency when MoneyDisplay receives null (AC-13)', () => {
    render(<MoneyDisplay amount={null} currency="INR" />);
    const el = screen.getByTestId('money-unavailable');
    expect(el).toHaveTextContent('Data unavailable');
    expect(el.textContent).not.toContain('₹0');
  });

  it('renders standardized financial states with accessibility roles', () => {
    render(
      <div>
        <LoadingSkeleton />
        <EmptyState title="No expenses yet" description="Add your first expense." />
        <StaleBanner retrievedAt="2026-12-10T10:00:00Z" />
        <PartialDataNotice missingItems={['portfolio']} />
        <UnavailableCard title="Portfolio" reason="Provider gated pending approval." />
        <ErrorCallout
          title="Service Unavailable"
          detail="Try again later."
          correlationId="01941234-5678-7abc-8def-1234567890ab"
        />
      </div>,
    );

    expect(screen.getByLabelText('Loading financial data')).toHaveAttribute('aria-busy', 'true');
    expect(screen.getByText('No expenses yet')).toBeInTheDocument();
    expect(screen.getByText(/Last updated:/)).toHaveTextContent('2026-12-10T10:00:00Z');
    expect(screen.getByText(/Some sources are not included yet/)).toHaveTextContent('portfolio');
    expect(screen.getByText('Data unavailable')).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('01941234-5678-7abc-8def-1234567890ab');
  });
});

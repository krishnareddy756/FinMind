import React from 'react';
import { formatDecimalString } from './moneyFormat';

export interface MoneyDisplayProps {
  /** Exact decimal string from backend API (e.g. "125430.5000") or null when unavailable. */
  amount: string | null | undefined;
  currency: string;
  showPlusSign?: boolean;
  unavailableLabel?: string;
  className?: string;
}

export const MoneyDisplay: React.FC<MoneyDisplayProps> = ({
  amount,
  currency,
  showPlusSign = false,
  unavailableLabel = 'Data unavailable',
  className,
}) => {
  // AC-13: Never display ₹0.00 when data is null or unavailable.
  if (amount === null || amount === undefined || amount.trim() === '') {
    return (
      <span className={className} data-testid="money-unavailable">
        {unavailableLabel}
      </span>
    );
  }

  return (
    <span className={className ? `fm-money ${className}` : 'fm-money'} data-testid="money-value">
      {formatDecimalString(amount, currency, showPlusSign)}
    </span>
  );
};

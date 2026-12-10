const CURRENCY_SYMBOLS: Record<string, string> = {
  INR: '₹',
  USD: '$',
  EUR: '€',
  GBP: '£',
};

/**
 * Formats an exact decimal string without using IEEE-754 floating-point arithmetic (A-DQ-02 / BR-09).
 * Uses Indian numbering grouping (Lakhs/Crores) for INR and standard 3-digit grouping otherwise.
 */
export function formatDecimalString(
  rawAmount: string,
  currency: string,
  showPlusSign = false,
): string {
  const trimmed = rawAmount.trim();
  if (!/^[+-]?\d+(\.\d+)?$/.test(trimmed)) {
    throw new RangeError(`Invalid decimal monetary string: ${rawAmount}`);
  }

  const isNegative = trimmed.startsWith('-');
  const unsigned = trimmed.replace(/^[+-]/, '');
  const [rawInt = '0', rawFrac = ''] = unsigned.split('.');
  const normalizedInt = rawInt.replace(/^0+(?=\d)/, '');

  const groupedInt =
    currency === 'INR' ? groupIndianDigits(normalizedInt) : groupWesternDigits(normalizedInt);

  const fracTwoDigits = `${rawFrac}00`.slice(0, 2);
  const symbol = CURRENCY_SYMBOLS[currency] ?? `${currency} `;
  const sign = isNegative ? '-' : showPlusSign && !/^0+(\.0+)?$/.test(unsigned) ? '+' : '';

  return `${sign}${symbol}${groupedInt}.${fracTwoDigits}`;
}

function groupWesternDigits(digits: string): string {
  return digits.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
}

function groupIndianDigits(digits: string): string {
  if (digits.length <= 3) {
    return digits;
  }
  const lastThree = digits.slice(-3);
  const leading = digits.slice(0, -3).replace(/\B(?=(\d{2})+(?!\d))/g, ',');
  return `${leading},${lastThree}`;
}

export interface PasswordChecklist {
  minLength: boolean;
  maxLength: boolean;
  hasUpper: boolean;
  hasLower: boolean;
  hasDigit: boolean;
  hasSpecial: boolean;
  isValid: boolean;
}

export function evaluatePasswordPolicy(password: string): PasswordChecklist {
  const minLength = password.length >= 12;
  const maxLength = password.length <= 128;
  const hasUpper = /[A-Z]/.test(password);
  const hasLower = /[a-z]/.test(password);
  const hasDigit = /[0-9]/.test(password);
  const hasSpecial = /[^A-Za-z0-9]/.test(password);
  return {
    minLength,
    maxLength,
    hasUpper,
    hasLower,
    hasDigit,
    hasSpecial,
    isValid: minLength && maxLength && hasUpper && hasLower && hasDigit && hasSpecial,
  };
}

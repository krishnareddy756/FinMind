import React, { useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { FinMindApiError } from '../../shared/api/httpClient';
import { CURRENT_TOS_VERSION } from './authApi';
import { useAuth } from './useAuth';
import { evaluatePasswordPolicy } from './passwordValidation';

export const RegisterPage: React.FC = () => {
  const { register } = useAuth();
  const navigate = useNavigate();

  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [acceptedTos, setAcceptedTos] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const policy = evaluatePasswordPolicy(password);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    setErrorMessage(null);
    const localErrors: Record<string, string> = {};

    if (!displayName.trim()) {
      localErrors.displayName = 'Display name is required.';
    }
    if (!email.trim() || !email.includes('@')) {
      localErrors.email = 'Please enter a valid email address.';
    }
    if (!policy.isValid) {
      localErrors.password =
        'Password must be 12–128 characters and include uppercase, lowercase, digit, and special character.';
    }
    if (!acceptedTos) {
      localErrors.tosVersion =
        'You must accept the Terms of Service and Privacy Policy to continue.';
    }

    if (Object.keys(localErrors).length > 0) {
      setFieldErrors(localErrors);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      await register({
        displayName: displayName.trim(),
        email: email.trim(),
        password,
        tosVersion: CURRENT_TOS_VERSION,
        preferredCurrency: 'INR',
      });
      navigate(`/verify-pending?email=${encodeURIComponent(email.trim())}`, { replace: true });
    } catch (err) {
      if (err instanceof FinMindApiError) {
        setErrorMessage(err.problem.detail);
        if (err.problem.fieldErrors && err.problem.fieldErrors.length > 0) {
          const mapped: Record<string, string> = {};
          for (const fe of err.problem.fieldErrors) {
            mapped[fe.field] = fe.message;
          }
          setFieldErrors(mapped);
        }
      } else {
        setErrorMessage('Unable to create your account right now. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <main className="fm-auth-wrapper">
      <section className="fm-card fm-auth-card" aria-labelledby="register-heading">
        <div className="fm-auth-brand">
          <span className="fm-brand-mark" aria-hidden="true">
            FM
          </span>
          <strong>FinMind</strong>
        </div>
        <h1 id="register-heading" style={{ margin: '12px 0 4px' }}>
          Create your FinMind account
        </h1>
        <p style={{ marginTop: 0, color: 'var(--fm-text-muted)', fontSize: '0.92rem' }}>
          Read-only personal finance intelligence · Default reporting currency: INR
        </p>

        {errorMessage ? (
          <div className="fm-state-box fm-state-error" role="alert" style={{ marginBottom: 14 }}>
            {errorMessage}
          </div>
        ) : null}

        <form onSubmit={handleSubmit} noValidate>
          <div className="fm-field">
            <label htmlFor="register-name">Full name</label>
            <input
              id="register-name"
              name="displayName"
              type="text"
              autoComplete="name"
              required
              value={displayName}
              onChange={(e) => setDisplayName(e.target.value)}
              aria-invalid={Boolean(fieldErrors.displayName)}
            />
            {fieldErrors.displayName ? (
              <span className="fm-field-error" role="alert">
                {fieldErrors.displayName}
              </span>
            ) : null}
          </div>

          <div className="fm-field">
            <label htmlFor="register-email">Email address</label>
            <input
              id="register-email"
              name="email"
              type="email"
              autoComplete="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              aria-invalid={Boolean(fieldErrors.email)}
            />
            {fieldErrors.email ? (
              <span className="fm-field-error" role="alert">
                {fieldErrors.email}
              </span>
            ) : null}
          </div>

          <div className="fm-field">
            <label htmlFor="register-password">Password</label>
            <input
              id="register-password"
              name="password"
              type="password"
              autoComplete="new-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              aria-invalid={Boolean(fieldErrors.password)}
              aria-describedby="password-policy-list"
            />
            <ul id="password-policy-list" className="fm-policy-list">
              <li className={policy.minLength && policy.maxLength ? 'fm-ok' : ''}>
                12–128 characters
              </li>
              <li className={policy.hasUpper ? 'fm-ok' : ''}>At least 1 uppercase letter</li>
              <li className={policy.hasLower ? 'fm-ok' : ''}>At least 1 lowercase letter</li>
              <li className={policy.hasDigit ? 'fm-ok' : ''}>At least 1 digit</li>
              <li className={policy.hasSpecial ? 'fm-ok' : ''}>At least 1 special character</li>
            </ul>
            {fieldErrors.password ? (
              <span className="fm-field-error" role="alert">
                {fieldErrors.password}
              </span>
            ) : null}
          </div>

          <div className="fm-checkbox-row">
            <input
              id="register-tos"
              type="checkbox"
              checked={acceptedTos}
              onChange={(e) => setAcceptedTos(e.target.checked)}
              aria-invalid={Boolean(fieldErrors.tosVersion)}
            />
            <label htmlFor="register-tos">
              I accept the FinMind{' '}
              <Link to="/legal/terms" className="fm-link">
                Terms of Service
              </Link>{' '}
              and{' '}
              <Link to="/legal/privacy" className="fm-link">
                Privacy Policy
              </Link>{' '}
              (version <code>{CURRENT_TOS_VERSION}</code>).
            </label>
          </div>
          {fieldErrors.tosVersion ? (
            <div className="fm-field-error" role="alert" style={{ marginBottom: 12 }}>
              {fieldErrors.tosVersion}
            </div>
          ) : null}

          <button type="submit" className="fm-btn fm-btn-full" disabled={submitting}>
            {submitting ? 'Creating account...' : 'Create account'}
          </button>
        </form>

        <p className="fm-auth-footer">
          Already have an account?{' '}
          <Link to="/login" className="fm-link">
            Sign in
          </Link>
        </p>
      </section>
    </main>
  );
};

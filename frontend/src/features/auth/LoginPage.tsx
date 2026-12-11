import React, { useState } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router';
import { FinMindApiError } from '../../shared/api/httpClient';
import { useAuth } from './useAuth';

export const LoginPage: React.FC = () => {
  const { login, sessionExpiredNotice, clearSessionExpiredNotice } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams] = useSearchParams();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [errorCode, setErrorCode] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const fromPath =
    (location.state as { from?: string } | null)?.from &&
    (location.state as { from?: string }).from !== '/login'
      ? (location.state as { from?: string }).from!
      : '/overview';

  const expiredNotice =
    sessionExpiredNotice ??
    (searchParams.get('reason') === 'session_expired'
      ? 'Your session has expired. Please sign in again.'
      : null);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    setErrorCode(null);
    setErrorMessage(null);
    clearSessionExpiredNotice();

    if (!email.trim() || !password) {
      setErrorMessage('Please enter both your email address and password.');
      return;
    }

    setSubmitting(true);
    try {
      await login(email.trim(), password);
      navigate(fromPath, { replace: true });
    } catch (err) {
      if (err instanceof FinMindApiError) {
        setErrorCode(err.problem.errorCode);
        setErrorMessage(err.problem.detail);
      } else {
        setErrorMessage('Unable to sign in right now. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <main className="fm-auth-wrapper">
      <section className="fm-card fm-auth-card" aria-labelledby="login-heading">
        <div className="fm-auth-brand">
          <span className="fm-brand-mark" aria-hidden="true">
            FM
          </span>
          <strong>FinMind</strong>
        </div>
        <h1 id="login-heading" style={{ margin: '12px 0 4px' }}>
          Sign in to FinMind
        </h1>
        <p style={{ marginTop: 0, color: 'var(--fm-text-muted)', fontSize: '0.92rem' }}>
          Access your personal finance intelligence workspace.
        </p>

        {expiredNotice ? (
          <div className="fm-state-box fm-state-stale" role="status" style={{ marginBottom: 14 }}>
            {expiredNotice}
          </div>
        ) : null}

        {errorMessage ? (
          <div className="fm-state-box fm-state-error" role="alert" style={{ marginBottom: 14 }}>
            <p style={{ margin: 0 }}>{errorMessage}</p>
            {errorCode === 'EMAIL_NOT_VERIFIED' ? (
              <p style={{ margin: '8px 0 0' }}>
                <Link
                  to={`/verify-pending?email=${encodeURIComponent(email.trim())}`}
                  className="fm-link"
                >
                  Resend verification email
                </Link>
              </p>
            ) : null}
          </div>
        ) : null}

        <form onSubmit={handleSubmit} noValidate>
          <div className="fm-field">
            <label htmlFor="login-email">Email address</label>
            <input
              id="login-email"
              name="email"
              type="email"
              autoComplete="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
            />
          </div>

          <div className="fm-field">
            <label htmlFor="login-password">Password</label>
            <input
              id="login-password"
              name="password"
              type="password"
              autoComplete="current-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </div>

          <div style={{ textAlign: 'right', marginBottom: 14 }}>
            <Link to="/forgot-password" className="fm-link" style={{ fontSize: '0.86rem' }}>
              Forgot password?
            </Link>
          </div>

          <button type="submit" className="fm-btn fm-btn-full" disabled={submitting}>
            {submitting ? 'Signing in...' : 'Sign in'}
          </button>
        </form>

        <p className="fm-auth-footer">
          New to FinMind?{' '}
          <Link to="/register" className="fm-link">
            Create an account
          </Link>
        </p>
      </section>
    </main>
  );
};

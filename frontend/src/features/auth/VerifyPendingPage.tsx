import React, { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { FinMindApiError } from '../../shared/api/httpClient';
import { authApi } from './authApi';

export const VerifyPendingPage: React.FC = () => {
  const [searchParams] = useSearchParams();
  const [email, setEmail] = useState(searchParams.get('email') ?? '');
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleResend = async (event: React.FormEvent) => {
    event.preventDefault();
    setStatusMessage(null);
    setErrorMessage(null);
    if (!email.trim()) {
      setErrorMessage('Enter your email address to resend verification.');
      return;
    }
    setSubmitting(true);
    try {
      const resp = await authApi.resendVerification(email.trim());
      setStatusMessage(resp.message);
    } catch (err) {
      if (err instanceof FinMindApiError) {
        setErrorMessage(err.problem.detail);
      } else {
        setErrorMessage('Unable to resend verification email right now.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <main className="fm-auth-wrapper">
      <section className="fm-card fm-auth-card" aria-labelledby="verify-pending-heading">
        <p className="fm-eyebrow">Verification Required</p>
        <h1 id="verify-pending-heading" style={{ margin: '6px 0 8px' }}>
          Check your email
        </h1>
        <p style={{ color: 'var(--fm-text-muted)' }}>
          We sent a single-use verification link (valid for 24 hours). You must verify your email
          before signing in to FinMind.
        </p>

        {statusMessage ? (
          <div className="fm-state-box fm-state-partial" role="status" style={{ marginBottom: 14 }}>
            {statusMessage}
          </div>
        ) : null}
        {errorMessage ? (
          <div className="fm-state-box fm-state-error" role="alert" style={{ marginBottom: 14 }}>
            {errorMessage}
          </div>
        ) : null}

        <form onSubmit={handleResend} noValidate>
          <div className="fm-field">
            <label htmlFor="resend-email">Email address</label>
            <input
              id="resend-email"
              type="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
            />
          </div>
          <button type="submit" className="fm-btn fm-btn-full" disabled={submitting}>
            {submitting ? 'Sending...' : 'Resend verification email'}
          </button>
        </form>

        <p className="fm-auth-footer">
          Already verified?{' '}
          <Link to="/login" className="fm-link">
            Sign in
          </Link>{' '}
          ·{' '}
          <Link to="/verify-email" className="fm-link">
            Enter token manually
          </Link>
        </p>
      </section>
    </main>
  );
};

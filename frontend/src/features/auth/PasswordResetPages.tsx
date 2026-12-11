import React, { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { FinMindApiError } from '../../shared/api/httpClient';
import { authApi } from './authApi';
import { evaluatePasswordPolicy } from './passwordValidation';

export const ForgotPasswordPage: React.FC = () => {
  const [email, setEmail] = useState('');
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    setMessage(null);
    setError(null);
    if (!email.trim()) {
      setError('Please enter your email address.');
      return;
    }
    setSubmitting(true);
    try {
      const resp = await authApi.requestPasswordReset(email.trim());
      setMessage(resp.message);
    } catch (err) {
      setError(err instanceof FinMindApiError ? err.problem.detail : 'Unable to process request.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <main className="fm-auth-wrapper">
      <section className="fm-card fm-auth-card" aria-labelledby="forgot-heading">
        <h1 id="forgot-heading" style={{ marginTop: 0 }}>
          Reset your password
        </h1>
        <p style={{ color: 'var(--fm-text-muted)' }}>
          Enter your account email and we will send a single-use reset link valid for 1 hour.
        </p>

        {message ? (
          <div className="fm-state-box fm-state-partial" role="status" style={{ marginBottom: 14 }}>
            {message}
          </div>
        ) : null}
        {error ? (
          <div className="fm-state-box fm-state-error" role="alert" style={{ marginBottom: 14 }}>
            {error}
          </div>
        ) : null}

        <form onSubmit={handleSubmit} noValidate>
          <div className="fm-field">
            <label htmlFor="forgot-email">Email address</label>
            <input
              id="forgot-email"
              type="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
            />
          </div>
          <button type="submit" className="fm-btn fm-btn-full" disabled={submitting}>
            {submitting ? 'Sending...' : 'Send reset instructions'}
          </button>
        </form>

        <p className="fm-auth-footer">
          <Link to="/login" className="fm-link">
            Return to Sign in
          </Link>
        </p>
      </section>
    </main>
  );
};

export const ResetPasswordPage: React.FC = () => {
  const [searchParams] = useSearchParams();
  const [token, setToken] = useState(searchParams.get('token') ?? '');
  const [newPassword, setNewPassword] = useState('');
  const [done, setDone] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const policy = evaluatePasswordPolicy(newPassword);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    setError(null);
    if (!token.trim()) {
      setError('Reset token is required.');
      return;
    }
    if (!policy.isValid) {
      setError(
        'New password must be 12–128 characters with upper, lower, digit, and special character.',
      );
      return;
    }
    setSubmitting(true);
    try {
      await authApi.confirmPasswordReset(token.trim(), newPassword);
      setDone(true);
    } catch (err) {
      setError(err instanceof FinMindApiError ? err.problem.detail : 'Unable to reset password.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <main className="fm-auth-wrapper">
      <section className="fm-card fm-auth-card" aria-labelledby="reset-heading">
        <h1 id="reset-heading" style={{ marginTop: 0 }}>
          Set a new password
        </h1>

        {done ? (
          <div className="fm-state-box fm-state-partial" role="status">
            <strong>Password updated.</strong> All previous sessions have been revoked.
            <div style={{ marginTop: 14 }}>
              <Link to="/login" className="fm-btn">
                Sign in with new password
              </Link>
            </div>
          </div>
        ) : (
          <form onSubmit={handleSubmit} noValidate>
            {error ? (
              <div
                className="fm-state-box fm-state-error"
                role="alert"
                style={{ marginBottom: 14 }}
              >
                {error}
              </div>
            ) : null}
            <div className="fm-field">
              <label htmlFor="reset-token">Reset token</label>
              <input
                id="reset-token"
                type="text"
                required
                value={token}
                onChange={(e) => setToken(e.target.value)}
              />
            </div>
            <div className="fm-field">
              <label htmlFor="reset-password">New password</label>
              <input
                id="reset-password"
                type="password"
                autoComplete="new-password"
                required
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
              />
            </div>
            <button type="submit" className="fm-btn fm-btn-full" disabled={submitting}>
              {submitting ? 'Updating...' : 'Update password'}
            </button>
          </form>
        )}
      </section>
    </main>
  );
};

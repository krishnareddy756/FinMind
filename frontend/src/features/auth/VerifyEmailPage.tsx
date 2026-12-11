import React, { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { FinMindApiError } from '../../shared/api/httpClient';
import { authApi } from './authApi';

export const VerifyEmailPage: React.FC = () => {
  const [searchParams] = useSearchParams();
  const urlToken = searchParams.get('token') ?? '';
  const [manualToken, setManualToken] = useState(urlToken);
  const [status, setStatus] = useState<'idle' | 'verifying' | 'verified' | 'error'>(
    urlToken ? 'verifying' : 'idle',
  );
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const attemptedAutoVerify = useRef(false);

  const verify = async (tokenValue: string) => {
    setStatus('verifying');
    setErrorMessage(null);
    try {
      await authApi.verifyEmail(tokenValue.trim());
      setStatus('verified');
    } catch (err) {
      setStatus('error');
      if (err instanceof FinMindApiError) {
        setErrorMessage(err.problem.detail);
      } else {
        setErrorMessage('Verification failed. The token may be invalid or expired.');
      }
    }
  };

  useEffect(() => {
    if (urlToken && !attemptedAutoVerify.current) {
      attemptedAutoVerify.current = true;
      void verify(urlToken);
    }
  }, [urlToken]);

  const handleSubmit = (event: React.FormEvent) => {
    event.preventDefault();
    if (!manualToken.trim()) {
      setErrorMessage('Please paste the verification token from your email.');
      setStatus('error');
      return;
    }
    void verify(manualToken);
  };

  return (
    <main className="fm-auth-wrapper">
      <section className="fm-card fm-auth-card" aria-labelledby="verify-email-heading">
        <h1 id="verify-email-heading" style={{ marginTop: 0 }}>
          Email Verification
        </h1>

        {status === 'verifying' ? (
          <p role="status" aria-live="polite">
            Verifying your email address...
          </p>
        ) : null}

        {status === 'verified' ? (
          <div className="fm-state-box fm-state-partial" role="status">
            <strong>Email verified!</strong> Your FinMind account is now active.
            <div style={{ marginTop: 14 }}>
              <Link to="/login" className="fm-btn">
                Continue to Sign in
              </Link>
            </div>
          </div>
        ) : null}

        {status === 'error' ? (
          <div className="fm-state-box fm-state-error" role="alert" style={{ marginBottom: 14 }}>
            <p style={{ margin: 0 }}>{errorMessage}</p>
            <p style={{ margin: '8px 0 0' }}>
              <Link to="/verify-pending" className="fm-link">
                Request a new verification email
              </Link>
            </p>
          </div>
        ) : null}

        {status !== 'verified' ? (
          <form onSubmit={handleSubmit} noValidate>
            <div className="fm-field">
              <label htmlFor="verify-token">Verification token</label>
              <input
                id="verify-token"
                type="text"
                value={manualToken}
                onChange={(e) => setManualToken(e.target.value)}
                placeholder="Paste single-use verification token"
              />
            </div>
            <button type="submit" className="fm-btn fm-btn-full" disabled={status === 'verifying'}>
              Verify email
            </button>
          </form>
        ) : null}
      </section>
    </main>
  );
};

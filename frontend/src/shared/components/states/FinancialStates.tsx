import React from 'react';

export const LoadingSkeleton: React.FC<{ label?: string }> = ({
  label = 'Loading financial data',
}) => <div className="fm-skeleton" role="status" aria-busy="true" aria-label={label} />;

export const EmptyState: React.FC<{
  title: string;
  description: string;
  actionLabel?: string;
  onAction?: () => void;
}> = ({ title, description, actionLabel, onAction }) => (
  <section className="fm-state-box" aria-label={title}>
    <h3 style={{ marginTop: 0 }}>{title}</h3>
    <p style={{ color: 'var(--fm-text-muted)' }}>{description}</p>
    {actionLabel && onAction ? (
      <button type="button" className="fm-btn" onClick={onAction}>
        {actionLabel}
      </button>
    ) : null}
  </section>
);

export const StaleBanner: React.FC<{ retrievedAt: string; message?: string }> = ({
  retrievedAt,
  message = 'Showing cached snapshot while live refresh is unavailable.',
}) => (
  <div className="fm-state-box fm-state-stale" role="status" aria-live="polite">
    <strong>Stale data:</strong> {message} Last updated: <code>{retrievedAt}</code>
  </div>
);

export const PartialDataNotice: React.FC<{ missingItems: string[] }> = ({ missingItems }) => (
  <div className="fm-state-box fm-state-partial" role="status" aria-live="polite">
    <strong>Partial data:</strong> Some sources are not included yet ({missingItems.join(', ')}).
  </div>
);

export const UnavailableCard: React.FC<{ title: string; reason: string }> = ({ title, reason }) => (
  <section className="fm-state-box" aria-label={`${title} unavailable`}>
    <h3 style={{ marginTop: 0 }}>{title}</h3>
    <p style={{ marginBottom: 4, fontWeight: 600 }}>Data unavailable</p>
    <p style={{ margin: 0, color: 'var(--fm-text-muted)', fontSize: '0.9rem' }}>{reason}</p>
  </section>
);

export const ErrorCallout: React.FC<{
  title: string;
  detail: string;
  correlationId?: string;
  retryable?: boolean;
  onRetry?: () => void;
}> = ({ title, detail, correlationId, retryable = false, onRetry }) => (
  <div className="fm-state-box fm-state-error" role="alert">
    <strong>{title}</strong>
    <p style={{ margin: '6px 0' }}>{detail}</p>
    {correlationId ? (
      <p style={{ margin: '4px 0', fontSize: '0.82rem' }}>
        Correlation ID: <code>{correlationId}</code>
      </p>
    ) : null}
    {retryable && onRetry ? (
      <button type="button" className="fm-btn" onClick={onRetry}>
        Retry
      </button>
    ) : null}
  </div>
);

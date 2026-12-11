import React, { useCallback, useEffect, useRef, useState } from 'react';
import { FinMindApiError } from '../../shared/api/httpClient';
import { LoadingSkeleton } from '../../shared/components/states/FinancialStates';
import { ConfirmDialog } from './ConfirmDialog';
import {
  consentApi,
  dataRightsApi,
  type ConsentHistoryEntryDto,
  type ConsentRecordDto,
  type DataRightsRequestDto,
  type ExternalConnectionSummaryDto,
} from './consentApi';

const SCOPE_DESCRIPTIONS: Record<string, string> = {
  'portfolio:read': 'Read-only view of your investment holdings and portfolio balances.',
  'market:read': 'Read-only access to market valuation and delayed price quotes.',
};

const CURRENT_CONSENT_VERSION = 'v1.0';

function formatUtc(iso: string | null): string {
  if (!iso) {
    return '—';
  }
  return new Date(iso)
    .toISOString()
    .replace('T', ' ')
    .replace(/\.\d+Z$/, ' UTC');
}

export const SettingsGovernancePage: React.FC = () => {
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<{ kind: 'success' | 'error'; text: string } | null>(
    null,
  );

  const [connections, setConnections] = useState<ExternalConnectionSummaryDto[]>([]);
  const [consents, setConsents] = useState<ConsentRecordDto[]>([]);
  const [history, setHistory] = useState<ConsentHistoryEntryDto[]>([]);
  const [exportRequests, setExportRequests] = useState<DataRightsRequestDto[]>([]);
  const [deletionRequests, setDeletionRequests] = useState<DataRightsRequestDto[]>([]);

  // Explicit read-only consent form
  const [selectedScopes, setSelectedScopes] = useState<string[]>(['portfolio:read', 'market:read']);
  const [confirmReadOnlyConsent, setConfirmReadOnlyConsent] = useState(false);
  const [grantBusy, setGrantBusy] = useState(false);

  // Dialog states
  const [revokeTarget, setRevokeTarget] = useState<ConsentRecordDto | null>(null);
  const [disconnectTarget, setDisconnectTarget] = useState<ExternalConnectionSummaryDto | null>(
    null,
  );
  const [dialogBusy, setDialogBusy] = useState(false);

  // Data-rights forms
  const [exportFormat, setExportFormat] = useState<'JSON_BUNDLE' | 'CSV_ZIP'>('JSON_BUNDLE');
  const [exportBusy, setExportBusy] = useState(false);

  const [deletePhrase, setDeletePhrase] = useState('');
  const [deletePassword, setDeletePassword] = useState('');
  const [deleteConfirmOpen, setDeleteConfirmOpen] = useState(false);
  const [deleteBusy, setDeleteBusy] = useState(false);

  const mountedRef = useRef(true);
  const inFlightLoadRef = useRef<Promise<void> | null>(null);

  const loadAll = useCallback(async (force = false) => {
    if (!force && inFlightLoadRef.current) {
      return inFlightLoadRef.current;
    }

    const request = (async () => {
      if (mountedRef.current) {
        setLoading(true);
        setLoadError(null);
      }
      try {
        const [connRes, consentRes, historyRes, expRes, delRes] = await Promise.all([
          consentApi.listConnections(),
          consentApi.listConsents(),
          consentApi.listConsentHistory(25),
          dataRightsApi.listExportRequests(),
          dataRightsApi.listDeletionRequests(),
        ]);
        if (!mountedRef.current) {
          return;
        }
        setConnections(connRes.items);
        setConsents(consentRes.items);
        setHistory(historyRes.items);
        setExportRequests(expRes.items);
        setDeletionRequests(delRes.items);
      } catch (err) {
        if (!mountedRef.current) {
          return;
        }
        setLoadError(
          err instanceof FinMindApiError
            ? err.problem.detail
            : 'Unable to load consent and data-rights settings right now.',
        );
      } finally {
        if (mountedRef.current) {
          setLoading(false);
        }
        inFlightLoadRef.current = null;
      }
    })();

    inFlightLoadRef.current = request;
    return request;
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    void loadAll(false);
    return () => {
      mountedRef.current = false;
    };
  }, [loadAll]);

  const toggleScope = (scope: string) => {
    setSelectedScopes((prev) =>
      prev.includes(scope) ? prev.filter((item) => item !== scope) : [...prev, scope],
    );
  };

  const handleGrantConsent = async (event: React.FormEvent) => {
    event.preventDefault();
    setFeedback(null);
    if (selectedScopes.length === 0) {
      setFeedback({ kind: 'error', text: 'Select at least one read-only permission scope.' });
      return;
    }
    if (!confirmReadOnlyConsent) {
      setFeedback({
        kind: 'error',
        text: 'Please explicitly confirm read-only consent before continuing.',
      });
      return;
    }
    setGrantBusy(true);
    try {
      await consentApi.grantConsent({
        providerCode: 'INDMONEY_MCP',
        purpose: 'PORTFOLIO_READ_ONLY',
        consentVersion: CURRENT_CONSENT_VERSION,
        requestedScopes: selectedScopes,
      });
      setConfirmReadOnlyConsent(false);
      setFeedback({
        kind: 'success',
        text: 'Read-only consent recorded. Live INDmoney connection remains gated pending provider approval.',
      });
      await loadAll();
    } catch (err) {
      setFeedback({
        kind: 'error',
        text: err instanceof FinMindApiError ? err.problem.detail : 'Failed to record consent.',
      });
    } finally {
      setGrantBusy(false);
    }
  };

  const handleConfirmRevoke = async () => {
    if (!revokeTarget) {
      return;
    }
    setDialogBusy(true);
    setFeedback(null);
    try {
      await consentApi.revokeConsent(revokeTarget.id);
      setRevokeTarget(null);
      setFeedback({
        kind: 'success',
        text: 'Consent revoked, encrypted credentials purged, and revocation audit recorded.',
      });
      await loadAll();
    } catch (err) {
      setFeedback({
        kind: 'error',
        text: err instanceof FinMindApiError ? err.problem.detail : 'Failed to revoke consent.',
      });
    } finally {
      setDialogBusy(false);
    }
  };

  const handleConfirmDisconnect = async () => {
    if (!disconnectTarget) {
      return;
    }
    setDialogBusy(true);
    setFeedback(null);
    try {
      await consentApi.disconnectProvider('indmoney');
      setDisconnectTarget(null);
      setFeedback({
        kind: 'success',
        text: 'Provider disconnected and encrypted token vault entries purged.',
      });
      await loadAll();
    } catch (err) {
      setFeedback({
        kind: 'error',
        text:
          err instanceof FinMindApiError ? err.problem.detail : 'Failed to disconnect provider.',
      });
    } finally {
      setDialogBusy(false);
    }
  };

  const handleRequestExport = async (event: React.FormEvent) => {
    event.preventDefault();
    setExportBusy(true);
    setFeedback(null);
    try {
      await dataRightsApi.createExportRequest(exportFormat);
      setFeedback({
        kind: 'success',
        text: 'Personal data export request registered. Automated packaging remains gated pending OQ-20 / OQ-22 policy approval.',
      });
      await loadAll();
    } catch (err) {
      setFeedback({
        kind: 'error',
        text:
          err instanceof FinMindApiError
            ? err.problem.detail
            : 'Unable to submit data export request.',
      });
    } finally {
      setExportBusy(false);
    }
  };

  const handleOpenDeleteConfirm = (event: React.FormEvent) => {
    event.preventDefault();
    setFeedback(null);
    if (deletePhrase.trim() !== 'DELETE MY ACCOUNT') {
      setFeedback({
        kind: 'error',
        text: 'Type DELETE MY ACCOUNT exactly to register a deletion request.',
      });
      return;
    }
    if (!deletePassword.trim()) {
      setFeedback({ kind: 'error', text: 'Enter your current password to verify your identity.' });
      return;
    }
    setDeleteConfirmOpen(true);
  };

  const handleConfirmDeleteRequest = async () => {
    setDeleteBusy(true);
    setFeedback(null);
    try {
      await dataRightsApi.createDeletionRequest(deletePhrase.trim(), deletePassword);
      setDeleteConfirmOpen(false);
      setDeletePhrase('');
      setDeletePassword('');
      setFeedback({
        kind: 'success',
        text: 'Account deletion request registered and tracked. Irreversible deletion remains gated pending OQ-21 / OQ-22 approval.',
      });
      await loadAll();
    } catch (err) {
      setDeleteConfirmOpen(false);
      setFeedback({
        kind: 'error',
        text:
          err instanceof FinMindApiError
            ? err.problem.detail
            : 'Unable to register account deletion request.',
      });
    } finally {
      setDeleteBusy(false);
    }
  };

  const activeConsent = consents.find((c) => c.status === 'ACTIVE') ?? null;

  return (
    <section aria-labelledby="settings-heading" className="fm-stack">
      <div className="fm-card">
        <p className="fm-eyebrow">Privacy, Consent &amp; Data Rights</p>
        <h1 id="settings-heading" style={{ margin: '6px 0 8px' }}>
          Connected Accounts, Consents &amp; Data Rights
        </h1>
        <p style={{ margin: 0, color: 'var(--fm-text-muted)' }}>
          Manage explicit read-only provider permissions, inspect immutable consent history, and
          register personal data export or account deletion requests. FinMind never displays or
          stores raw provider secrets in your browser and prohibits all trading or write scopes.
        </p>
      </div>

      {feedback ? (
        <div
          className={`fm-state-box ${feedback.kind === 'error' ? 'fm-state-error' : 'fm-state-partial'}`}
          role={feedback.kind === 'error' ? 'alert' : 'status'}
        >
          {feedback.text}
        </div>
      ) : null}

      {loading ? <LoadingSkeleton label="Loading consent and data-rights settings" /> : null}

      {!loading && loadError ? (
        <div className="fm-state-box fm-state-error" role="alert">
          <p style={{ margin: '0 0 10px' }}>{loadError}</p>
          <button type="button" className="fm-btn" onClick={() => void loadAll()}>
            Retry
          </button>
        </div>
      ) : null}

      {!loading && !loadError ? (
        <>
          {/* 1. Connected Accounts */}
          <article className="fm-card" aria-labelledby="connected-accounts-heading">
            <h2 id="connected-accounts-heading" style={{ marginTop: 0 }}>
              Connected Accounts
            </h2>
            {connections.map((conn) => (
              <div key={conn.providerCode} className="fm-row-card">
                <div>
                  <div className="fm-row-title">
                    <strong>INDmoney MCP (Read-Only Portfolio)</strong>
                    <span className="fm-badge fm-badge-amber">
                      {conn.providerGateStatus === 'GATED_PENDING_APPROVAL'
                        ? 'Gated — Pending Provider Approval (DEC-14)'
                        : 'Enabled'}
                    </span>
                    <span className="fm-badge">{conn.status}</span>
                  </div>
                  <p
                    style={{ margin: '6px 0 0', color: 'var(--fm-text-muted)', fontSize: '0.9rem' }}
                  >
                    Live INDmoney OAuth connection is disabled until commercial multi-tenant terms
                    and OAuth registration are formally approved. Trading and{' '}
                    <code>insights:write</code> permissions are permanently prohibited.
                  </p>
                  {conn.grantedScopes.length > 0 ? (
                    <p style={{ margin: '6px 0 0', fontSize: '0.85rem' }}>
                      Recorded read-only scopes: <code>{conn.grantedScopes.join(', ')}</code>
                    </p>
                  ) : null}
                </div>
                <div>
                  {conn.status !== 'DISCONNECTED' && conn.status !== 'REVOKED' ? (
                    <button
                      type="button"
                      className="fm-btn fm-btn-danger"
                      onClick={() => setDisconnectTarget(conn)}
                    >
                      Disconnect provider
                    </button>
                  ) : activeConsent ? (
                    <button
                      type="button"
                      className="fm-btn fm-btn-secondary"
                      onClick={() => setDisconnectTarget(conn)}
                    >
                      Disconnect &amp; revoke consent
                    </button>
                  ) : (
                    <span style={{ fontSize: '0.85rem', color: 'var(--fm-text-muted)' }}>
                      Connection unavailable while gated
                    </span>
                  )}
                </div>
              </div>
            ))}
          </article>

          {/* 2. Consent Permissions Overview & Explicit Read-Only Grant */}
          <article className="fm-card" aria-labelledby="consents-heading">
            <h2 id="consents-heading" style={{ marginTop: 0 }}>
              Consent Permissions Overview
            </h2>

            {consents.length === 0 ? (
              <p style={{ color: 'var(--fm-text-muted)' }}>
                No external provider consents have been granted yet.
              </p>
            ) : (
              <div className="fm-stack-sm">
                {consents.map((consent) => (
                  <div key={consent.id} className="fm-row-card">
                    <div>
                      <div className="fm-row-title">
                        <strong>
                          {consent.providerCode} · {consent.purpose}
                        </strong>
                        <span
                          className={
                            consent.status === 'ACTIVE' ? 'fm-badge fm-badge-teal' : 'fm-badge'
                          }
                        >
                          {consent.status}
                        </span>
                      </div>
                      <p style={{ margin: '6px 0 2px', fontSize: '0.88rem' }}>
                        Scopes: <code>{consent.grantedScopes.join(', ')}</code> · Version:{' '}
                        <code>{consent.consentVersion}</code>
                      </p>
                      <p style={{ margin: 0, fontSize: '0.82rem', color: 'var(--fm-text-muted)' }}>
                        Granted: {formatUtc(consent.grantedAt)}
                        {consent.revokedAt ? ` · Revoked: ${formatUtc(consent.revokedAt)}` : ''}
                      </p>
                    </div>
                    {consent.status === 'ACTIVE' ? (
                      <button
                        type="button"
                        className="fm-btn fm-btn-danger"
                        onClick={() => setRevokeTarget(consent)}
                      >
                        Revoke consent
                      </button>
                    ) : null}
                  </div>
                ))}
              </div>
            )}

            {!activeConsent ? (
              <form
                onSubmit={handleGrantConsent}
                style={{
                  marginTop: 16,
                  paddingTop: 16,
                  borderTop: '1px solid var(--fm-border)',
                }}
              >
                <h3 style={{ margin: '0 0 8px', fontSize: '1rem' }}>
                  Record Explicit Read-Only Consent (Version {CURRENT_CONSENT_VERSION})
                </h3>
                <p
                  style={{ margin: '0 0 12px', fontSize: '0.88rem', color: 'var(--fm-text-muted)' }}
                >
                  Choose the strictly read-only scopes you consent to record. Write, order, or
                  investment execution scopes cannot be requested.
                </p>
                <fieldset style={{ border: 'none', padding: 0, margin: '0 0 12px' }}>
                  <legend className="fm-sr-only">Read-only permission scopes</legend>
                  {Object.entries(SCOPE_DESCRIPTIONS).map(([scope, desc]) => (
                    <label key={scope} className="fm-checkbox-row" style={{ marginBottom: 8 }}>
                      <input
                        type="checkbox"
                        checked={selectedScopes.includes(scope)}
                        onChange={() => toggleScope(scope)}
                      />
                      <span>
                        <code>{scope}</code> — {desc}
                      </span>
                    </label>
                  ))}
                </fieldset>
                <label className="fm-checkbox-row" style={{ marginBottom: 14 }}>
                  <input
                    type="checkbox"
                    checked={confirmReadOnlyConsent}
                    onChange={(e) => setConfirmReadOnlyConsent(e.target.checked)}
                  />
                  <span>
                    I explicitly grant read-only consent (version {CURRENT_CONSENT_VERSION}) and
                    understand I can revoke access at any time.
                  </span>
                </label>
                <button type="submit" className="fm-btn" disabled={grantBusy}>
                  {grantBusy ? 'Recording consent...' : 'Grant read-only consent'}
                </button>
              </form>
            ) : null}
          </article>

          {/* 3. Immutable Consent History */}
          <article className="fm-card" aria-labelledby="consent-history-heading">
            <h2 id="consent-history-heading" style={{ marginTop: 0 }}>
              Consent History
            </h2>
            {history.length === 0 ? (
              <p style={{ color: 'var(--fm-text-muted)' }}>No consent history recorded yet.</p>
            ) : (
              <div className="fm-table-wrap">
                <table className="fm-table">
                  <thead>
                    <tr>
                      <th>Action</th>
                      <th>Scopes</th>
                      <th>Version</th>
                      <th>Actor</th>
                      <th>Timestamp (UTC)</th>
                    </tr>
                  </thead>
                  <tbody>
                    {history.map((entry) => (
                      <tr key={entry.id}>
                        <td>
                          <strong>{entry.eventAction}</strong>
                        </td>
                        <td>
                          <code>{entry.scopesSnapshot.join(', ')}</code>
                        </td>
                        <td>{entry.consentVersion}</td>
                        <td>{entry.actorType}</td>
                        <td>{formatUtc(entry.createdAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </article>

          {/* 4. Data Rights: Data Export & Account Deletion (Gated Foundation — OQ-20..22) */}
          <div className="fm-grid">
            <article className="fm-card" aria-labelledby="data-export-heading">
              <h2 id="data-export-heading" style={{ marginTop: 0 }}>
                Personal Data Export
              </h2>
              <p style={{ color: 'var(--fm-text-muted)', fontSize: '0.9rem' }}>
                Register a request to export your FinMind records. Automated multi-service export
                packaging remains gated pending formal policy approval (<code>OQ-20</code>,{' '}
                <code>OQ-22</code>).
              </p>
              <form onSubmit={handleRequestExport}>
                <div className="fm-field">
                  <label htmlFor="export-format">Preferred export format</label>
                  <select
                    id="export-format"
                    value={exportFormat}
                    onChange={(e) => setExportFormat(e.target.value as 'JSON_BUNDLE' | 'CSV_ZIP')}
                  >
                    <option value="JSON_BUNDLE">JSON Bundle (structured)</option>
                    <option value="CSV_ZIP">CSV Archive (ZIP)</option>
                  </select>
                </div>
                <button type="submit" className="fm-btn" disabled={exportBusy}>
                  {exportBusy ? 'Submitting...' : 'Request data export'}
                </button>
              </form>

              <h3 style={{ marginTop: 18, fontSize: '0.95rem' }}>Export Request Status</h3>
              {exportRequests.length === 0 ? (
                <p style={{ color: 'var(--fm-text-muted)', fontSize: '0.88rem' }}>
                  No export requests submitted yet.
                </p>
              ) : (
                <ul className="fm-status-list">
                  {exportRequests.map((req) => (
                    <li key={req.requestId} className="fm-status-item">
                      <div>
                        <strong>{req.status}</strong> · <code>{req.exportFormat}</code>
                        {req.executionGated ? (
                          <span className="fm-badge fm-badge-amber" style={{ marginLeft: 8 }}>
                            Execution Gated ({req.policyRefs.join(', ')})
                          </span>
                        ) : null}
                      </div>
                      <div style={{ fontSize: '0.82rem', color: 'var(--fm-text-muted)' }}>
                        Requested: {formatUtc(req.requestedAt)} · Services tracked:{' '}
                        {req.serviceTasks.length}
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </article>

            <article className="fm-card" aria-labelledby="account-deletion-heading">
              <h2 id="account-deletion-heading" style={{ marginTop: 0 }}>
                Account Deletion Request
              </h2>
              <p style={{ color: 'var(--fm-text-muted)', fontSize: '0.9rem' }}>
                Register an auditable account deletion request. Irreversible account purge remains
                gated pending grace-period and statutory retention approval (<code>OQ-21</code>,{' '}
                <code>OQ-22</code>).
              </p>
              <form onSubmit={handleOpenDeleteConfirm} noValidate>
                <div className="fm-field">
                  <label htmlFor="delete-phrase">
                    Type <code>DELETE MY ACCOUNT</code> to confirm
                  </label>
                  <input
                    id="delete-phrase"
                    type="text"
                    value={deletePhrase}
                    onChange={(e) => setDeletePhrase(e.target.value)}
                    placeholder="DELETE MY ACCOUNT"
                  />
                </div>
                <div className="fm-field">
                  <label htmlFor="delete-password">Current password</label>
                  <input
                    id="delete-password"
                    type="password"
                    autoComplete="current-password"
                    value={deletePassword}
                    onChange={(e) => setDeletePassword(e.target.value)}
                  />
                </div>
                <button type="submit" className="fm-btn fm-btn-danger" disabled={deleteBusy}>
                  {deleteBusy ? 'Registering...' : 'Request account deletion'}
                </button>
              </form>

              <h3 style={{ marginTop: 18, fontSize: '0.95rem' }}>Deletion Request Status</h3>
              {deletionRequests.length === 0 ? (
                <p style={{ color: 'var(--fm-text-muted)', fontSize: '0.88rem' }}>
                  No account deletion requests submitted.
                </p>
              ) : (
                <ul className="fm-status-list">
                  {deletionRequests.map((req) => (
                    <li key={req.requestId} className="fm-status-item">
                      <div>
                        <strong>{req.status}</strong>
                        {req.executionGated ? (
                          <span className="fm-badge fm-badge-amber" style={{ marginLeft: 8 }}>
                            Execution Gated ({req.policyRefs.join(', ')})
                          </span>
                        ) : null}
                      </div>
                      <div style={{ fontSize: '0.82rem', color: 'var(--fm-text-muted)' }}>
                        Requested: {formatUtc(req.requestedAt)} · Services tracked:{' '}
                        {req.serviceTasks.length}
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </article>
          </div>
        </>
      ) : null}

      <ConfirmDialog
        open={revokeTarget !== null}
        title="Revoke read-only consent?"
        description="Revoking this consent immediately destroys any encrypted provider credentials in the token vault and records an immutable revocation entry."
        confirmLabel="Confirm revoke consent"
        busy={dialogBusy}
        onConfirm={() => void handleConfirmRevoke()}
        onCancel={() => setRevokeTarget(null)}
      />

      <ConfirmDialog
        open={disconnectTarget !== null}
        title="Disconnect external provider?"
        description="Disconnecting revokes your linked consent, purges encrypted provider tokens, and emits a revocation event to halt future syncs."
        confirmLabel="Confirm disconnect"
        busy={dialogBusy}
        onConfirm={() => void handleConfirmDisconnect()}
        onCancel={() => setDisconnectTarget(null)}
      />

      <ConfirmDialog
        open={deleteConfirmOpen}
        title="Register account deletion request?"
        description="This registers and audits your deletion request across FinMind services. Your account will not be irreversibly purged until OQ-21 / OQ-22 retention policies are formally approved."
        confirmLabel="Confirm deletion request"
        busy={deleteBusy}
        onConfirm={() => void handleConfirmDeleteRequest()}
        onCancel={() => setDeleteConfirmOpen(false)}
      />
    </section>
  );
};

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { SettingsGovernancePage } from './SettingsGovernancePage';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('M3 SettingsGovernancePage — Consent, Connected Accounts & Gated Data Rights', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('displays gated INDmoney provider without active Connect button, grants & revokes consent with confirmation dialog', async () => {
    const user = userEvent.setup();
    let consentsState: Array<Record<string, unknown>> = [];
    let historyState: Array<Record<string, unknown>> = [];

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = (init?.method ?? 'GET').toUpperCase();

      if (url.endsWith('/api/v1/connections') && method === 'GET') {
        return jsonResponse({
          items: [
            {
              connectionId: null,
              providerCode: 'INDMONEY_MCP',
              providerGateStatus: 'GATED_PENDING_APPROVAL',
              status: 'DISCONNECTED',
              consentRecordId: consentsState[0]?.id ?? null,
              grantedScopes:
                consentsState[0]?.status === 'ACTIVE' ? ['portfolio:read', 'market:read'] : [],
              connectedAt: null,
              lastTokenRefreshAt: null,
              disconnectedAt: null,
              lastErrorCode: null,
            },
          ],
        });
      }
      if (url.endsWith('/api/v1/consents') && method === 'GET') {
        return jsonResponse({ items: consentsState });
      }
      if (url.endsWith('/api/v1/consents') && method === 'POST') {
        consentsState = [
          {
            id: '11111111-1111-1111-1111-111111111111',
            providerCode: 'INDMONEY_MCP',
            purpose: 'PORTFOLIO_READ_ONLY',
            consentVersion: 'v1.0',
            grantedScopes: ['portfolio:read', 'market:read'],
            status: 'ACTIVE',
            grantedAt: '2026-12-11T10:00:00Z',
            expiresAt: null,
            revokedAt: null,
            version: 0,
          },
        ];
        historyState = [
          {
            id: '22222222-2222-2222-2222-222222222222',
            consentRecordId: '11111111-1111-1111-1111-111111111111',
            eventAction: 'GRANTED',
            consentVersion: 'v1.0',
            scopesSnapshot: ['portfolio:read', 'market:read'],
            actorType: 'USER',
            correlationId: '33333333-3333-3333-3333-333333333333',
            createdAt: '2026-12-11T10:00:00Z',
          },
        ];
        return jsonResponse(consentsState[0], 201);
      }
      if (url.includes('/api/v1/consents/11111111') && method === 'DELETE') {
        consentsState = [
          {
            ...consentsState[0],
            status: 'REVOKED',
            revokedAt: '2026-12-11T10:05:00Z',
          },
        ];
        historyState = [
          {
            id: '44444444-4444-4444-4444-444444444444',
            consentRecordId: '11111111-1111-1111-1111-111111111111',
            eventAction: 'REVOKED_BY_USER',
            consentVersion: 'v1.0',
            scopesSnapshot: ['portfolio:read', 'market:read'],
            actorType: 'USER',
            correlationId: '55555555-5555-5555-5555-555555555555',
            createdAt: '2026-12-11T10:05:00Z',
          },
          ...historyState,
        ];
        return jsonResponse({
          consentId: '11111111-1111-1111-1111-111111111111',
          providerCode: 'INDMONEY_MCP',
          status: 'REVOKED',
          revokedAt: '2026-12-11T10:05:00Z',
          disconnectedAt: '2026-12-11T10:05:00Z',
          tokenPurged: true,
          providerRevokeStatus: 'NOT_APPLICABLE',
          cleanupPolicyRef: 'OQ-38',
        });
      }
      if (url.includes('/api/v1/consents/history')) {
        return jsonResponse({
          items: historyState,
          page: { nextCursor: null, hasMore: false, limit: 25 },
        });
      }
      if (url.endsWith('/api/v1/me/export-requests')) {
        return jsonResponse({ items: [] });
      }
      if (url.endsWith('/api/v1/me/deletion-requests')) {
        return jsonResponse({ items: [] });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    render(
      <MemoryRouter>
        <SettingsGovernancePage />
      </MemoryRouter>,
    );

    await waitFor(() =>
      expect(screen.getByText(/Gated — Pending Provider Approval/i)).toBeInTheDocument(),
    );
    // No active INDmoney Connect button is rendered while gated (DEC-14)
    expect(screen.queryByRole('button', { name: /connect indmoney/i })).not.toBeInTheDocument();

    // Grant read-only consent after explicit confirmation
    await user.click(screen.getByLabelText(/I explicitly grant read-only consent/i));
    await user.click(screen.getByRole('button', { name: /Grant read-only consent/i }));

    await waitFor(() => expect(screen.getByText('GRANTED')).toBeInTheDocument());

    // Open accessible Revoke confirmation dialog and confirm
    await user.click(screen.getByRole('button', { name: 'Revoke consent' }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Confirm revoke consent' }));

    await waitFor(() => expect(screen.getByText('REVOKED_BY_USER')).toBeInTheDocument());
  });

  it('registers gated data export and account deletion requests with status display and confirmation dialog', async () => {
    const user = userEvent.setup();
    let exportsList: Array<Record<string, unknown>> = [];
    let deletionsList: Array<Record<string, unknown>> = [];

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = (init?.method ?? 'GET').toUpperCase();

      if (url.endsWith('/api/v1/connections')) {
        return jsonResponse({ items: [] });
      }
      if (url.endsWith('/api/v1/consents')) {
        return jsonResponse({ items: [] });
      }
      if (url.includes('/api/v1/consents/history')) {
        return jsonResponse({ items: [], page: { nextCursor: null, hasMore: false, limit: 25 } });
      }
      if (url.endsWith('/api/v1/me/export-requests') && method === 'GET') {
        return jsonResponse({ items: exportsList });
      }
      if (url.endsWith('/api/v1/me/export-requests') && method === 'POST') {
        const created = {
          requestId: 'aaaa1111-1111-1111-1111-111111111111',
          requestType: 'EXPORT',
          status: 'REQUESTED',
          exportFormat: 'JSON_BUNDLE',
          executionGated: true,
          policyRefs: ['OQ-20', 'OQ-22'],
          gateDisclosure: 'Execution gated',
          serviceTasks: [
            {
              targetService: 'consent-service',
              status: 'PENDING',
              errorCode: null,
              updatedAt: '2026-12-11T10:00:00Z',
            },
          ],
          requestedAt: '2026-12-11T10:00:00Z',
          completedAt: null,
          downloadUrl: null,
          expiresAt: null,
        };
        exportsList = [created];
        return jsonResponse(created, 202);
      }
      if (url.endsWith('/api/v1/me/deletion-requests') && method === 'GET') {
        return jsonResponse({ items: deletionsList });
      }
      if (url.endsWith('/api/v1/me/deletion-requests') && method === 'POST') {
        const created = {
          requestId: 'bbbb2222-2222-2222-2222-222222222222',
          requestType: 'DELETION',
          status: 'REQUESTED',
          exportFormat: null,
          executionGated: true,
          policyRefs: ['OQ-21', 'OQ-22'],
          gateDisclosure: 'Execution gated',
          serviceTasks: [
            {
              targetService: 'consent-service',
              status: 'PENDING',
              errorCode: null,
              updatedAt: '2026-12-11T10:00:00Z',
            },
          ],
          requestedAt: '2026-12-11T10:00:00Z',
          completedAt: null,
          downloadUrl: null,
          expiresAt: null,
        };
        deletionsList = [created];
        return jsonResponse(created, 202);
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    render(
      <MemoryRouter>
        <SettingsGovernancePage />
      </MemoryRouter>,
    );

    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Request data export' })).toBeInTheDocument(),
    );

    await user.click(screen.getByRole('button', { name: 'Request data export' }));
    await waitFor(() =>
      expect(screen.getByText(/Execution Gated \(OQ-20, OQ-22\)/)).toBeInTheDocument(),
    );

    await user.type(screen.getByLabelText(/DELETE MY ACCOUNT/i), 'DELETE MY ACCOUNT');
    await user.type(screen.getByLabelText('Current password'), 'FinMind#Browser2026!');
    await user.click(screen.getByRole('button', { name: 'Request account deletion' }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Confirm deletion request' }));

    await waitFor(() =>
      expect(screen.getByText(/Execution Gated \(OQ-21, OQ-22\)/)).toBeInTheDocument(),
    );
  });

  it('shows accessible error alert and retry button when API load fails', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        jsonResponse(
          {
            type: 'https://api.finmind.app/errors/service-unavailable',
            title: 'Service Unavailable',
            status: 503,
            detail: 'Consent service temporarily unreachable.',
            errorCode: 'SERVICE_UNAVAILABLE',
            retryable: true,
          },
          503,
        ),
      ),
    );

    render(
      <MemoryRouter>
        <SettingsGovernancePage />
      </MemoryRouter>,
    );

    await waitFor(() =>
      expect(screen.getByRole('alert')).toHaveTextContent(
        'Consent service temporarily unreachable.',
      ),
    );
    expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument();
  });
});

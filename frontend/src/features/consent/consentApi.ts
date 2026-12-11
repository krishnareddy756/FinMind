import { apiRequest, createCorrelationId } from '../../shared/api/httpClient';

export interface ConsentRecordDto {
  id: string;
  providerCode: 'INDMONEY_MCP';
  purpose: 'PORTFOLIO_READ_ONLY';
  consentVersion: string;
  grantedScopes: string[];
  status: 'ACTIVE' | 'EXPIRED' | 'REVOKED';
  grantedAt: string;
  expiresAt: string | null;
  revokedAt: string | null;
  version: number;
}

export interface ConsentHistoryEntryDto {
  id: string;
  consentRecordId: string;
  eventAction: string;
  consentVersion: string;
  scopesSnapshot: string[];
  actorType: string;
  correlationId: string;
  createdAt: string;
}

export interface ExternalConnectionSummaryDto {
  connectionId: string | null;
  providerCode: 'INDMONEY_MCP';
  providerGateStatus: 'GATED_PENDING_APPROVAL' | 'ENABLED';
  status: 'DISCONNECTED' | 'PENDING_AUTH' | 'CONNECTED' | 'REFRESH_REQUIRED' | 'REVOKED' | 'ERROR';
  consentRecordId: string | null;
  grantedScopes: string[];
  connectedAt: string | null;
  lastTokenRefreshAt: string | null;
  disconnectedAt: string | null;
  lastErrorCode: string | null;
}

export interface RevocationResponse {
  consentId: string | null;
  providerCode: 'INDMONEY_MCP';
  status: 'REVOKED';
  revokedAt: string | null;
  disconnectedAt: string | null;
  tokenPurged: boolean;
  providerRevokeStatus: string;
  cleanupPolicyRef: string;
}

export interface DataRightsServiceTaskDto {
  targetService: string;
  status: 'PENDING' | 'COMPLETED' | 'FAILED';
  errorCode: string | null;
  updatedAt: string;
}

export interface DataRightsRequestDto {
  requestId: string;
  requestType: 'EXPORT' | 'DELETION';
  status: 'REQUESTED' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED';
  exportFormat: string | null;
  executionGated: boolean;
  policyRefs: string[];
  gateDisclosure: string;
  serviceTasks: DataRightsServiceTaskDto[];
  requestedAt: string;
  completedAt: string | null;
  downloadUrl: string | null;
  expiresAt: string | null;
}

export const consentApi = {
  listConsents: () => apiRequest<{ items: ConsentRecordDto[] }>('/api/v1/consents'),

  grantConsent: (payload: {
    providerCode: 'INDMONEY_MCP';
    purpose: 'PORTFOLIO_READ_ONLY';
    consentVersion: string;
    requestedScopes: string[];
  }) =>
    apiRequest<ConsentRecordDto>('/api/v1/consents', {
      method: 'POST',
      headers: { 'Idempotency-Key': createCorrelationId() },
      body: JSON.stringify(payload),
    }),

  listConsentHistory: (limit = 25) =>
    apiRequest<{
      items: ConsentHistoryEntryDto[];
      page: { nextCursor: string | null; hasMore: boolean; limit: number };
    }>(`/api/v1/consents/history?limit=${limit}`),

  revokeConsent: (consentId: string) =>
    apiRequest<RevocationResponse>(`/api/v1/consents/${encodeURIComponent(consentId)}`, {
      method: 'DELETE',
    }),

  listConnections: () =>
    apiRequest<{ items: ExternalConnectionSummaryDto[] }>('/api/v1/connections'),

  disconnectProvider: (providerSlug: string) =>
    apiRequest<RevocationResponse>(`/api/v1/connections/${encodeURIComponent(providerSlug)}`, {
      method: 'DELETE',
    }),
};

export const dataRightsApi = {
  listExportRequests: () =>
    apiRequest<{ items: DataRightsRequestDto[] }>('/api/v1/me/export-requests'),

  createExportRequest: (exportFormat: 'JSON_BUNDLE' | 'CSV_ZIP') =>
    apiRequest<DataRightsRequestDto>('/api/v1/me/export-requests', {
      method: 'POST',
      headers: { 'Idempotency-Key': createCorrelationId() },
      body: JSON.stringify({ exportFormat }),
    }),

  listDeletionRequests: () =>
    apiRequest<{ items: DataRightsRequestDto[] }>('/api/v1/me/deletion-requests'),

  createDeletionRequest: (confirmationText: string, currentPassword: string) =>
    apiRequest<DataRightsRequestDto>('/api/v1/me/deletion-requests', {
      method: 'POST',
      headers: { 'Idempotency-Key': createCorrelationId() },
      body: JSON.stringify({ confirmationText, currentPassword }),
    }),
};

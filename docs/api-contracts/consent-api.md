# FinMind — Consent & External Connections Public REST API Contract (`/api/v1/consents`, `/api/v1/connections`)

| Field | Value |
|---|---|
| Owning Service | `consent-service` (`consent_audit_db` · **NO Redis** per `ADR-005`) |
| OpenAPI 3.1 Spec | [public-consent.v1.yaml](../../contracts/openapi/public-consent.v1.yaml) |
| Endpoint Count | **9** public `/api/v1/` endpoints |
| Data Model Ref | [consent-service-data-model.md](../data-models/consent-service-data-model.md) |
| External Gate | **GATED (`DEC-14`)** — INDmoney OAuth endpoints return `503 PROVIDER_NOT_APPROVED_GATED` until commercial multi-tenant ToS & live Spike 2 Phase B are approved (`OQ-06`) |
| BRD Requirements | `IAM-07`, `PORT-01`, `PORT-08`, `MCP-02`, `MCP-03`, `MCP-06`, `MCP-07`, `BR-01`–`03`, `A-SEC-09`, `A-SEC-13`–`16`, `AC-02`, `AC-07`, `AC-15`, `AC-18` |
| Unresolved OQs Preserved | `OQ-06` (INDmoney ToS & `/register`), `OQ-19` (email-verified gate scope), `OQ-23` (platform ToS), `OQ-38` (post-disconnect snapshot cleanup), `OQ-54` (user-visible audit log scope) |

---

## 1. Security, Read-Only Scope & Zero-Token-Leakage Guarantees

1. **Email Verification Gate (`IAM-01`, `OQ-19`):** Creating provider consents or initiating external OAuth requires JWT claim `email_verified = true`; otherwise returns `403 EMAIL_NOT_VERIFIED`.
2. **Strict Read-Only Scope Enforcement (`BR-02`, `MCP-03`, Spike 2):** Requests containing `insights:write` or any write/trade scope are unconditionally rejected with `403 SCOPE_VIOLATION_WRITE_FORBIDDEN` (mirrored by DB constraint `CHECK (NOT (granted_scopes ? 'insights:write'))`).
3. **Zero Token Leakage (`A-SEC-09`, `AC-15`):** No response from `consent-service` ever returns OAuth access tokens, refresh tokens, KMS DEKs, or provider secrets to the browser.
4. **Anti-IDOR (`BR-01`, `AC-02`):** Every lookup scopes by `(id, sub)`; foreign consent IDs return `404 RESOURCE_NOT_FOUND`.

---

## 2. Endpoint Specifications

#### 1. `GET /api/v1/consents`
- **Purpose:** List authenticated user's provider consent records (active, expired, revoked) with exact granted scopes and disclosure version (`IAM-07`, `AC-18`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Query Parameters:** `providerCode` (optional enum `INDMONEY_MCP`), `status` (optional `ACTIVE | EXPIRED | REVOKED`).
- **Response (`200 OK`):** `{ items: ConsentRecordDto[] }` where each item includes `{ id, providerCode, purpose, consentVersion, grantedScopes[], status, grantedAt, expiresAt, revokedAt, version }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `IAM-07`, `BR-01`, `BR-03`, `AC-18`.

#### 2. `POST /api/v1/consents`
- **Purpose:** Record explicit, purpose-specific, versioned user consent prior to initiating a provider connection (`BR-03`, `A-SEC-13`, `A-SEC-14`). Appends an immutable `GRANTED` entry to `consent_history`.
- **Auth / AuthZ:** Authenticated JWT (`email_verified = true` required).
- **Headers / Request Schema:** **Required** `Idempotency-Key` (`uuid`); `{ providerCode ("INDMONEY_MCP"), purpose ("PORTFOLIO_READ_ONLY"), consentVersion (string, 1..32), requestedScopes (string[], non-empty; allowlist: ["portfolio:read", "market:read"]) }`.
- **Response (`201 Created`):** `ConsentRecordDto`.
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `401`, `403 EMAIL_NOT_VERIFIED`, `403 SCOPE_VIOLATION_WRITE_FORBIDDEN` (e.g., if `insights:write` requested), `409 DUPLICATE_RESOURCE` (active consent already exists), `409 IDEMPOTENCY_KEY_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** **Mandatory `Idempotency-Key`** · `30 req/min` per user.
- **Requirements:** `IAM-07`, `PORT-01`, `MCP-03`, `BR-02`, `BR-03`, `A-SEC-13`, `A-SEC-14`, `AC-18`.

#### 3. `GET /api/v1/consents/history`
- **Purpose:** Retrieve cursor-paginated immutable audit history of consent grants, renewals, expirations, and revocations (`A-SEC-14`, `OQ-54`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Query Parameters:** `providerCode` (optional), `limit` (`1..100`, default `25`), `cursor` (opaque Base64URL).
- **Response (`200 OK`):** `CursorPage<ConsentHistoryEntryDto>` `{ items: [{ id, consentRecordId, eventAction, consentVersion, scopesSnapshot[], actorType, correlationId, createdAt }], page }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `IAM-07`, `A-SEC-14`, `OQ-54`.

#### 4. `DELETE /api/v1/consents/{consentId}`
- **Purpose:** Revoke a consent record in a single local ACID transaction: marks `consent_records.status = 'REVOKED'`, appends `consent_history`, marks linked `external_connections.status = 'REVOKED'`, **physically deletes `encrypted_token_secrets`**, triggers RFC 7009 provider `/revoke`, and enqueues `consent.revoked.v1` in `outbox_events` (`AC-07`, `PORT-08`, `MCP-07`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(consentId, sub)` enforced (`404` on foreign ID).
- **Path Parameters:** `consentId` (`uuid`, required).
- **Response (`200 OK`):** `{ consentId, status: "REVOKED", revokedAt, tokenPurged: true, providerRevokeStatus, cleanupPolicyRef: "OQ-38" }`.
- **Status & Errors:** `200`, `401`, `404 RESOURCE_NOT_FOUND`, `429`, `500`.
- **Idempotency / Rate Limit:** Idempotent (revoking an already-revoked consent returns `200` with existing `revokedAt`) · `30 req/min` per user.
- **Requirements:** `IAM-07`, `PORT-08`, `MCP-07`, `BR-03`, `A-SEC-15`, `AC-07`, `AC-18`, `OQ-38`.

#### 5. `GET /api/v1/connections`
- **Purpose:** List all supported external providers, whether each provider is currently enabled or gated (`DEC-14`), and the user's connection status (`IAM-07`, `MCP-06`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Response (`200 OK`):** `{ items: ExternalConnectionSummaryDto[] }` where each item includes `{ connectionId (nullable if never connected), providerCode, providerGateStatus ("GATED_PENDING_APPROVAL" | "ENABLED"), status ("DISCONNECTED" | "PENDING_AUTH" | "CONNECTED" | "REFRESH_REQUIRED" | "REVOKED" | "ERROR"), consentRecordId, grantedScopes[], connectedAt, lastTokenRefreshAt, disconnectedAt, lastErrorCode }`.
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `IAM-07`, `PORT-01`, `MCP-06`, `DEC-14`.

#### 6. `GET /api/v1/connections/{provider}/status`
- **Purpose:** Retrieve authorization, consent, and token-health status for a specific provider (`PORT-01`, `MCP-06`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Path Parameters:** `provider` (enum `indmoney`, mapped to `INDMONEY_MCP`).
- **Response (`200 OK`):** `ExternalConnectionSummaryDto`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-01`, `MCP-06`, `AC-06`.

#### 7. `POST /api/v1/connections/{provider}/initiate`
- **Purpose:** Initiate OAuth 2.1 Authorization Code + PKCE (`S256`) handshake with an approved external provider (`PORT-01`, `MCP-02`). Verifies active read-only `ConsentRecord` exists first (`BR-03`) and strips forbidden write scopes (`insights:write`). Returns provider redirect URL and opaque `state` *(ephemeral PKCE binding tracked via `PF-04`)*.
- **Auth / AuthZ:** Authenticated JWT (`email_verified = true` + active `ConsentRecord` required).
- **Path Parameters / Request Schema:** `provider` (`indmoney`); `{ consentRecordId (uuid, required), returnPath (optional safe relative SPA path) }`.
- **Response (`200 OK`):** `{ connectionId, providerCode, authorizationUrl (https://...), state, requestedScopes: ["portfolio:read", "market:read"], expiresAt }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `403 EMAIL_NOT_VERIFIED`, `403 CONSENT_REQUIRED`, `409 DUPLICATE_RESOURCE`, `429`, **`503 PROVIDER_NOT_APPROVED_GATED`** (while `DEC-14` gate is active).
- **Idempotency / Rate Limit:** Non-idempotent (mints fresh PKCE `state`) · `15 req/min` per user.
- **Requirements:** `PORT-01`, `MCP-02`, `MCP-03`, `BR-02`, `BR-03`, `DEC-14`, `OQ-06`.

#### 8. `POST /api/v1/connections/{provider}/callback`
- **Purpose:** Complete OAuth 2.1 PKCE authorization code exchange server-side: validates `state`, verifies granted scopes contain NO write scopes (`insights:write`), encrypts tokens via AWS KMS envelope encryption into `encrypted_token_secrets`, transitions `external_connections.status = 'CONNECTED'`, and emits `consent.granted.v1` via outbox (`PORT-01`, `MCP-02`, `Journey 9.2`).
- **Auth / AuthZ:** Authenticated JWT · `state` MUST bind to the same authenticated `sub` (prevents OAuth login-CSRF).
- **Path Parameters / Request Schema:** `provider` (`indmoney`); `{ code (required, writeOnly), state (required) }`.
- **Response (`200 OK`):** `ExternalConnectionSummaryDto` *(zero raw tokens returned — `AC-15`)*.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `403 CONSENT_REQUIRED`, `403 SCOPE_VIOLATION_WRITE_FORBIDDEN`, `422 TOKEN_EXPIRED_OR_CONSUMED` (expired/unknown `state`), `429`, `503 PROVIDER_NOT_APPROVED_GATED`, `504 UPSTREAM_TIMEOUT`.
- **Idempotency / Rate Limit:** Single-use (`state` & `code` consumed once) · `15 req/min` per user.
- **Requirements:** `PORT-01`, `MCP-02`, `MCP-03`, `A-SEC-09`, `AC-15`, `AC-18`, `DEC-14`, `OQ-06`.

#### 9. `DELETE /api/v1/connections/{provider}`
- **Purpose:** Disconnect external provider by provider slug (`PORT-08`, `MCP-07`, `AC-07`): atomically revokes linked consent & connection, **physically deletes `encrypted_token_secrets`**, invokes provider RFC 7009 `/revoke`, and emits `consent.revoked.v1` so `portfolio-service`, `analytics-service`, and `news-service` halt syncs and apply cleanup (`OQ-38`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Path Parameters:** `provider` (`indmoney`).
- **Response (`200 OK`):** `{ providerCode, status: "REVOKED", disconnectedAt, tokenPurged: true, providerRevokeStatus, cleanupPolicyRef: "OQ-38" }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `404 RESOURCE_NOT_FOUND` (no active connection), `429`.
- **Idempotency / Rate Limit:** Idempotent · `30 req/min` per user.
- **Requirements:** `PORT-08`, `MCP-07`, `BR-03`, `A-SEC-15`, `A-SEC-16`, `AC-07`, `AC-18`, `OQ-38`.

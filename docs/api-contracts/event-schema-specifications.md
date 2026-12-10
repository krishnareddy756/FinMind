# FinMind — Event Schema Specifications (JSON Schema Draft 2020-12)

| Field | Value |
|---|---|
| SDD Phase | Phase 3 — API and Event Contract Specifications |
| Status | **Proposed — Pending Product-Owner & Engineering Review** |
| Date | 10 December 2026 |
| Schema Standard | **JSON Schema Draft 2020-12** (`https://json-schema.org/draft/2020-12/schema`) |
| Machine-Readable Files | [contracts/events/](../../contracts/events/) (`1` shared envelope + `11` versioned event schemas = `12` JSON Schema files) |
| Related Catalog | [rabbitmq-event-catalog.md](rabbitmq-event-catalog.md) |

---

## 1. Canonical Event Envelope (`event-envelope.v1.schema.json`)

Every RabbitMQ message published to `finmind.events` MUST conform to [event-envelope.v1.schema.json](../../contracts/events/event-envelope.v1.schema.json).

| Field | Type | Required | Constraints / Semantics |
|---|---|---|---|
| `eventId` | `string` (`uuid`) | Yes | Unique UUIDv4 per published event; primary consumer deduplication key (`processed_events.event_id`). |
| `eventType` | `string` | Yes | Exact routing key (e.g., `"consent.revoked.v1"`). |
| `schemaVersion` | `string` | Yes | Constant `"v1"` for all v1 contracts (breaking changes require `.v2` routing key). |
| `occurredAt` | `string` (`date-time`) | Yes | UTC ISO-8601 instant when the domain event occurred (`BR-14`). |
| `producer` | `string` (enum) | Yes | Owning microservice (`identity-service`, `consent-service`, `expense-service`, `analytics-service`, `portfolio-service`, `news-service`, `ai-cfo-service`). |
| `aggregateType` | `string` | Yes | Domain aggregate name (e.g., `ConsentRecord`, `Transaction`, `PortfolioSnapshot`, `DataRightsRequest`). |
| `aggregateId` | `string` (`uuid`) | Yes | Owning aggregate root UUID. |
| `userId` | `string` (`uuid`) \| `null` | Yes | Canonical subject `userId` (`null` permitted ONLY on `audit.event.v1` anonymous pre-auth login failures). |
| `correlationId` | `string` (`uuid`) | Yes | End-to-end request correlation UUID (`A-ERR-11`, `A-OBS-05`). |
| `causationId` | `string` (`uuid`) \| `null` | Yes | Immediate triggering command/event UUID (e.g., reply event sets `causationId` = parent request `eventId`; `null` for root HTTP commands). |
| `traceparent` | `string` \| `null` | No | Optional W3C Trace Context header (`00-<32hex>-<16hex>-<2hex>`). |
| `payload` | `object` | Yes | Event-specific payload validated against the event's JSON Schema (`additionalProperties: false`). |

### Hard Security & Payload Minimization Rules (`A-SEC-10`, `A-OBS-06`, `AC-15`)
- Event payloads MUST **NEVER** contain passwords, password hashes, JWT access/refresh tokens, external OAuth tokens, KMS DEKs, `GEMINI_API_KEY`, raw bank/broker JSON dumps, or unnecessary bulk financial arrays.
- Whenever a consumer needs detailed domain figures, the event carries **entity IDs / affected periods** and lets the consumer refresh via authorized internal logic or pre-aggregated metadata.

---

## 2. Per-Event Payload Specifications (`11` Versioned Event Schemas)

### 2.1 `audit.event.v1` ([audit-event.v1.schema.json](../../contracts/events/audit-event.v1.schema.json))
- **Purpose:** Durable compliance audit ingestion into `consent_audit_db.audit_events` (`A-MCS-07`, `EXP-02`, `IAM-06`).
- **Payload Fields:**
  - `actorType` (`"USER" | "SYSTEM" | "EXTERNAL_WEBHOOK"`, required)
  - `action` (`string`, `1..96`, required — e.g., `USER_REGISTERED`, `CONSENT_GRANTED`, `TOKEN_BROKER_ISSUED`, `TRANSACTION_DELETED`, `MCP_TOOL_INVOKED`, `ACCOUNT_DELETION_REQUESTED`)
  - `resourceType` (`string`, `1..64`, required)
  - `resourceId` (`string | null`, max `128`)
  - `outcome` (`"SUCCESS" | "DENIED" | "FAILURE"`, required)
  - `redactedMetadata` (`object`, required — scrubbed key/value pairs; zero secrets/tokens/PII)

### 2.2 `consent.granted.v1` ([consent-granted.v1.schema.json](../../contracts/events/consent-granted.v1.schema.json))
- **Purpose:** Notifies `portfolio-service` that a user completed read-only provider OAuth so it creates/updates `provider_connection_refs` and enqueues an initial sync (`PORT-01`, `Journey 9.2`).
- **Payload Fields:**
  - `consentRecordId` (`uuid`, required)
  - `externalConnectionId` (`uuid`, required)
  - `providerCode` (`"INDMONEY_MCP"`, required)
  - `purpose` (`"PORTFOLIO_READ_ONLY"`, required)
  - `consentVersion` (`string`, `1..32`, required)
  - `grantedScopes` (`string[]`, items strictly enum `["portfolio:read", "market:read"]` — **JSON Schema rejects `insights:write`**!)
  - `connectedAt` (`date-time` UTC, required)

### 2.3 `consent.revoked.v1` ([consent-revoked.v1.schema.json](../../contracts/events/consent-revoked.v1.schema.json))
- **Purpose:** Fan-out cleanup to `portfolio-service`, `analytics-service`, and `news-service` (`PF-01`) upon user disconnect, consent revocation, or account deletion (`PORT-08`, `MCP-07`, `AC-07`, `OQ-38`).
- **Payload Fields:**
  - `consentRecordId` (`uuid`, required)
  - `externalConnectionId` (`uuid | null`)
  - `providerCode` (`"INDMONEY_MCP"`, required)
  - `revocationReason` (`"USER_DISCONNECT" | "CONSENT_REVOKED" | "PROVIDER_REVOKED" | "ACCOUNT_DELETION"`, required)
  - `cleanupAction` (`"HALT_SYNC_ONLY" | "PURGE_CACHED_SNAPSHOTS" | "PENDING_OQ_38_POLICY"`, required — keeps `OQ-38` explicitly configurable)
  - `revokedAt` (`date-time` UTC, required)

### 2.4 `expense.transactions.changed.v1` ([expense-transactions-changed.v1.schema.json](../../contracts/events/expense-transactions-changed.v1.schema.json))
- **Purpose:** Signals `analytics-service` to invalidate Redis `ana:dash:<userId>:*` and refresh affected period summaries after manual CRUD or committed CSV/Excel import (`A-IMP-08`, `DASH-03`).
- **Payload Fields:**
  - `changeType` (`"TRANSACTION_CREATED" | "TRANSACTION_UPDATED" | "TRANSACTION_DELETED" | "IMPORT_BATCH_COMMITTED"`, required)
  - `affectedPeriodsYm` (`string[]` matching `^\d{4}-(0[1-9]|1[0-2])$`, minItems `1`, maxItems `60`, required)
  - `affectedCurrencies` (`string[]` ISO 4217 `^[A-Z]{3}$`, minItems `1`, required)
  - `importBatchId` (`uuid | null`)
  - `changedRowCount` (`integer >= 1`, required)

### 2.5 `portfolio.snapshot.updated.v1` ([portfolio-snapshot-updated.v1.schema.json](../../contracts/events/portfolio-snapshot-updated.v1.schema.json))
- **Purpose:** Signals `analytics-service` to update `dashboard_projections` and `net_worth_snapshots` after a portfolio sync completes (`DASH-02`, `DASH-07`).
- **Payload Fields:**
  - `snapshotId` (`uuid`, required)
  - `connectionRefId` (`uuid`, required)
  - `providerCode` (`"INDMONEY_MCP"`, required)
  - `freshnessStatus` (`"FRESH" | "STALE" | "PARTIAL"`, required)
  - `partialPayload` (`boolean`, required)
  - `currenciesUpdated` (`string[]` ISO 4217, minItems `1`, required)
  - `valuationAt` (`date-time | null`)
  - `retrievedAt` (`date-time` UTC, required)

### 2.6 `portfolio.sync.requested.v1` ([portfolio-sync-requested.v1.schema.json](../../contracts/events/portfolio-sync-requested.v1.schema.json))
- **Purpose:** Offloads multi-tool external MCP calls and rate-limit backoff onto `portfolio-service` background workers (`MCP-05`, `PORT-02`).
- **Payload Fields:**
  - `connectionRefId` (`uuid`, required)
  - `providerCode` (`"INDMONEY_MCP"`, required)
  - `triggerSource` (`"USER_MANUAL_REFRESH" | "INITIAL_CONNECT" | "SCHEDULED_SYNC"`, required)
  - `requestedAt` (`date-time` UTC, required)

### 2.7 `identity.user.export-requested.v1` ([identity-user-export-requested.v1.schema.json](../../contracts/events/identity-user-export-requested.v1.schema.json))
- **Purpose:** Initiates the `IAM-06` multi-service personal data export fan-out across all 6 downstream microservices (`OQ-20`).
- **Payload Fields:**
  - `requestId` (`uuid`, required)
  - `exportFormat` (`"JSON_BUNDLE" | "CSV_ZIP"`, required)
  - `requestedAt` (`date-time` UTC, required)
  - `deadlineAt` (`date-time | null`, SLA target per `OQ-20`)

### 2.8 `datarights.service-export.completed.v1` ([datarights-service-export-completed.v1.schema.json](../../contracts/events/datarights-service-export-completed.v1.schema.json))
- **Purpose:** Per-service completion reply back to `identity-service` updating `data_rights_service_tasks` (`IAM-06`, `PAC-04`, `PF-02`).
- **Payload Fields:**
  - `requestId` (`uuid`, required)
  - `sourceService` (`"consent-service" | "expense-service" | "analytics-service" | "portfolio-service" | "news-service" | "ai-cfo-service"`, required)
  - `status` (`"COMPLETED" | "FAILED"`, required)
  - `artifactRef` (`string | null`, max `512` — encrypted object-store reference, zero raw inline PII)
  - `recordCount` (`integer >= 0`, required)
  - `errorCode` (`string | null`, max `64`)
  - `completedAt` (`date-time` UTC, required)

### 2.9 `identity.user.deletion-requested.v1` ([identity-user-deletion-requested.v1.schema.json](../../contracts/events/identity-user-deletion-requested.v1.schema.json))
- **Purpose:** Initiates the `IAM-06` multi-service account deletion fan-out across all 6 downstream microservices (`OQ-21`, `OQ-22`).
- **Payload Fields:**
  - `requestId` (`uuid`, required)
  - `deletionMode` (`"IMMEDIATE_HARD_PURGE" | "GRACE_PERIOD_LOCK_THEN_PURGE"`, required — preserves `OQ-21` pending PO/Legal choice)
  - `gracePeriodEndsAt` (`date-time | null`)
  - `requestedAt` (`date-time` UTC, required)

### 2.10 `datarights.service-deletion.completed.v1` ([datarights-service-deletion-completed.v1.schema.json](../../contracts/events/datarights-service-deletion-completed.v1.schema.json))
- **Purpose:** Per-service verifiable deletion proof reply back to `identity-service` (`IAM-06`, `PAC-04`).
- **Payload Fields:**
  - `requestId` (`uuid`, required)
  - `sourceService` (`"consent-service" | "expense-service" | "analytics-service" | "portfolio-service" | "news-service" | "ai-cfo-service"`, required)
  - `status` (`"COMPLETED" | "FAILED"`, required)
  - `purgedEntitiesSummary` (`object` — map of entity name → purged row count; zero PII)
  - `statutoryRetainedNote` (`string | null` — e.g., pseudonymized audit logs retained per `OQ-22`)
  - `errorCode` (`string | null`, max `64`)
  - `completedAt` (`date-time` UTC, required)

### 2.11 `identity.session.revoked.v1` *(Conditional / Optional)* ([identity-session-revoked.v1.schema.json](../../contracts/events/identity-session-revoked.v1.schema.json))
- **Purpose:** Optional fast propagation of revoked access-token `jti` entries to `api-gateway` if deployed without shared Redis `id:rev:<jti>` (`IAM-03`).
- **Payload Fields:**
  - `sessionId` (`uuid`, required)
  - `revokedAccessJtis` (`string[]` of UUIDs, required)
  - `revokedReason` (`"USER_LOGOUT" | "REVOKE_ALL" | "PASSWORD_RESET" | "TOKEN_REUSE_DETECTED" | "ACCOUNT_DELETION"`, required)
  - `expiresAt` (`date-time` UTC, required — tells gateway when local denylist entry may expire)

---

## 3. Versioning & Schema Evolution Policy

1. **Backward-Compatible Evolution (Within `.v1`):** Adding optional fields (not in `required`) or widening documentation descriptions stays in `.v1`. Consumers MUST ignore unknown additive fields during rolling upgrades while producers validate strictly against `additionalProperties: false`.
2. **Breaking Changes (`.v2`):** Renaming/removing required fields, changing types, or narrowing enums requires a new routing key (`<domain>.<entity>.<action>.v2`) and new schema file (`*.v2.schema.json`), dual-published during migration windows until all consumers cut over.

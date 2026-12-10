# FinMind — API Design Standards and Financial Response Semantics

| Field | Value |
|---|---|
| SDD Phase | Phase 3 — API and Event Contract Specifications *(Contracts only — zero Java/React code or Flyway SQL)* |
| Status | **Proposed — Pending Product-Owner, Security & Engineering Review** |
| Date | 10 December 2026 |
| OpenAPI Version | **OpenAPI 3.1.0** (`contracts/openapi/*.yaml`) |
| Governing Inputs | Phase 1 [Communication Architecture](../architecture/communication-architecture.md), [Security Architecture](../architecture/security-architecture.md), [ADR-004..013](../architecture/architecture-decisions.md) · Phase 2 [Data Modeling Standards](../data-models/data-modeling-standards.md), [DMD-001..014](../data-models/data-model-decisions.md) |

---

## 1. Preflight Review Findings (Phase 1 & Phase 2 Alignment)

Before defining REST and event contracts, all Phase 1 architecture documents, Phase 2 data models, and the BRD/RTM were cross-checked. No approved Phase 2 tables were silently altered. Five minor alignment items are surfaced transparently for Product-Owner / Engineering confirmation:

| ID | Area | Finding | Smallest Proposed Alignment (For Review) |
|---|---|---|---|
| **PF-01** | `consent.revoked.v1` consumers | Phase 1 [communication-architecture.md](../architecture/communication-architecture.md) listed `portfolio-service` & `analytics-service`, while Phase 2 [cross-service-data-ownership.md §4](../data-models/cross-service-data-ownership.md#4-iam-06-account-deletion-and-data-export-impact-map-across-all-7-databases) requires `news-service` to clear `HOLDING_REF` matches on disconnect. | **Reconciled in Phase 4:** Added `q.news.consent-revoked` binding to Phase 1 `communication-architecture.md`, `service-interaction-matrix.md`, and `microservice-boundaries.md` + Phase 3 [rabbitmq-event-catalog.md](rabbitmq-event-catalog.md). |
| **PF-02** | `analytics-service` `IAM-06` export | Phase 1 [microservice-boundaries.md](../architecture/microservice-boundaries.md) (§2.5) omitted `datarights.service-export.completed.v1`, while Phase 2 exports `period_financial_summaries` and `net_worth_snapshots`. | **Reconciled in Phase 4:** Updated Phase 1 `microservice-boundaries.md` & `service-interaction-matrix.md` so `analytics-service` symmetrically consumes/publishes both export and deletion events. |
| **PF-03** | Global AI memory toggle (`A-MEM-04`) | `ai_cfo_db` tracks per-item `approval_status = 'DISABLED'` and per-conversation `history_enabled`, but has no user-level global `memory_enabled` boolean column. | **Reconciled in Phase 4 (`DMD-015` — Proposed for PO confirmation alongside `OQ-43`):** Added `ai_user_preferences` table (`user_id PK`, `memory_enabled`, `default_history_enabled`) to Phase 2 `ai_cfo_db` specs backing `GET/PATCH /api/v1/ai/memory/settings`. |
| **PF-04** | OAuth 2.1 PKCE transient `state` (`PORT-01`) | `consent-service` intentionally excludes Redis (`ADR-005`), yet OAuth 2.1 PKCE requires short-lived (~10 min) `state` + `code_verifier` binding between `/initiate` and `/callback`. | **Reconciled in Phase 4 (`DMD-016` — Proposed; INDmoney remains gated `DEC-14`/`OQ-06`):** Added ephemeral KMS-encrypted `oauth_auth_states` table to Phase 2 `consent_audit_db` specs (zero Redis added). |
| **PF-05** | RabbitMQ workflow count reconciliation | Phase 1 `service-interaction-matrix.md §3` listed 6 rows combining Export+Deletion into 1 row while splitting Expense/Portfolio dashboard triggers into 2 rows, whereas `communication-architecture.md §4.2` enumerated 11 routing keys. | **Reconciled in Phase 4:** Synchronized Phase 1 `communication-architecture.md`, `service-interaction-matrix.md`, and `microservice-boundaries.md` with Phase 3's **6 canonical workflows** (`10` mandatory + `1` conditional `identity.session.revoked.v1`; `expense.import.parse-requested.v1` deferred pending `OQ-29`). |

---

## 2. URI Structure, Versioning & Exposure Boundaries

1. **Public Browser-Facing API (`/api/v1/`):**
   - Exclusively routed through `api-gateway` over HTTPS (TLS 1.2+).
   - Resource-oriented plural nouns in `kebab-case` (e.g., `/api/v1/transactions`, `/api/v1/ai/conversations/{conversationId}/messages`, `/api/v1/me/export-requests`).
   - Breaking contract changes increment the major path segment (`/api/v2/`); additive optional JSON response fields are non-breaking within `v1`.
2. **Internal Service-to-Service API (`/internal/v1/`):**
   - Strictly restricted to private Docker network / AWS VPC security groups.
   - **`api-gateway` MUST block all external requests to `/internal/**` and `/actuator/**` (HTTP `404` or `403` at edge).**
   - Documented separately in [internal-service-apis.md](internal-service-apis.md) and `contracts/openapi/internal-services.v1.yaml`.
3. **Media Types:**
   - Standard JSON: `application/json` (UTF-8, Jackson 3 `tools.jackson.*` serialization).
   - Errors: `application/problem+json` (RFC 9457).
   - File upload: `multipart/form-data` (CSV/XLSX imports only).
   - File export / rejection reports: `text/csv; charset=utf-8` or `application/json` (`EXP-12`, `A-IMP-07`).

---

## 3. Request and Response Format Standards

| Element | Standard Format | Validation / Serialization Rule | Source |
|---|---|---|---|
| **JSON Property Naming** | `camelCase` | Strictly `camelCase` for JSON keys; `snake_case` remains internal to PostgreSQL columns. Query parameters use `camelCase` (e.g., `fromDate`, `txType`, `pageSize`). | Standard |
| **Identifiers (`UUID`)** | RFC 4122 / 9562 lowercase hyphenated string (`format: uuid`) | Application-generated `UUIDv7` for entities; `UUIDv4` for correlation/idempotency tokens. Never expose sequential integers. | `DMD-001` |
| **System / Event / Valuation Timestamps** | ISO-8601 UTC instant (`YYYY-MM-DDTHH:mm:ssZ`, `format: date-time`) | Always serialized in UTC (`Z` suffix); clients render in the user's `timeZone` (`IAM-04`). | `BR-14`, `DMD-003` |
| **Transaction Calendar Dates & Period Bounds** | ISO-8601 calendar date (`YYYY-MM-DD`, `format: date`) | `LocalDate` semantics — no time component, no timezone offset. | `ADR-012`, `OQ-34`, `DMD-003` |
| **Monthly Period Keys** | `YYYY-MM` (`pattern: ^\d{4}-(0[1-9]\|1[0-2])$`) | Used for budgets (`EXP-09`) and monthly summaries (`EXP-08`). | `DMD-003` |
| **ISO 4217 Currency Codes** | 3-letter uppercase string (`pattern: ^[A-Z]{3}$`) | Mandatory on every monetary object; default reporting currency `'INR'`. | `DEC-12`, `BR-15` |
| **Monetary Amounts & Decimal Quantities** | **Exact decimal string** (`type: string`, `pattern: ^-?\d+(\.\d{1,8})?$`) | **NEVER JSON binary floating-point (`number`/`float`/`double`)** for monetary amounts, quantities, FX rates, or return percentages so JavaScript `Number` (IEEE-754) and Jackson cannot lose precision (`A-DQ-02`). Money uses up to 4 decimals (`NUMERIC(19,4)`); quantities/FX rates up to 8 decimals (`NUMERIC(20,8)` / `NUMERIC(18,8)`). | `A-DQ-02`, `DMD-002` |
| **Enumerations** | `UPPER_SNAKE_CASE` string | Explicit finite enum lists matching Phase 2 PostgreSQL `CHECK` constraints (`DMD-004`). | `DMD-004` |
| **Null vs Missing Semantics** | **Responses:** Always serialize explicitly known nullable domain fields as `null` (especially unavailable financial totals like `"totalValue": null`) rather than omitting them.<br>**`PATCH` Requests:** JSON Merge Patch (`application/json`) — omitted field = unchanged; explicit `null` = clear nullable field (e.g., clearing `note` or `merchant`). | Prevents ambiguity between `"not provided"` and `"unavailable"`. | `BR-12`, `AC-13` |
| **Optional vs Required Fields** | Every OpenAPI schema explicitly declares `required: [...]` and `additionalProperties: false` on request DTOs (rejecting unknown client fields with `400`). | Prevents mass-assignment & injection of forbidden fields (like `userId`!). | `A-SEC-03` |

### Reusable `Money` Object (`#/components/schemas/Money`)
```json
{
  "amount": "125430.5000",
  "currency": "INR"
}
```
- Positive-only ledger fields (`transactions.amount`, `budgets.limitAmount`) enforce positive pattern `^(?!0+(\.0+)?$)\d+(\.\d{1,4})?$`.
- Signed derived metrics (`netCashFlow`, `unrealizedPnl`, `savingsAmount`) permit a leading `-`.

---

## 4. Pagination, Sorting and Filtering Conventions (`A-NFR-03`, `DMD-014`)

### 4.1 Cursor (Keyset) Pagination Standard *(High-Volume Feeds)*
Used for `/api/v1/transactions`, `/api/v1/news`, `/api/v1/news/search`, `/api/v1/news/relevant`, `/api/v1/ai/conversations`, `/api/v1/ai/conversations/{id}/messages`, and `/api/v1/consents/history`:
- **Query Parameters:**
  - `limit`: integer, default `25`, minimum `1`, maximum **`100`** (server rejects `> 100` with `400 VALIDATION_ERROR`).
  - `cursor`: opaque Base64URL-encoded keyset token representing `(sortValue, id)` of the last item returned.
- **Stable Ordering:** Every cursor query appends `, id DESC` (or `, id ASC` for chat transcripts) as a deterministic tie-breaker.
- **Standard Envelope (`CursorPage<T>`):**
```json
{
  "items": [],
  "page": {
    "limit": 25,
    "returnedCount": 25,
    "nextCursor": "eyJ0eERhdGUiOiIyMDI2LTExLTI5IiwiaWQiOiIwMTkzLi4uIn0",
    "hasMore": true
  }
}
```

### 4.2 Bounded List / Offset Pagination *(Small Bounded Collections)*
Used only for bounded collections where total items per user are small (`categories`, `budgets`, `watchlists`, `sessions`, `connections`, `financial_memories`, `import_staged_rows` preview):
- `page` (0-indexed integer, default `0`) and `size` (default `50`, max `100`, capped at `200` for `import_staged_rows` preview).
- Returns `items[]` + `page: { page, size, totalElements, totalPages }`.

### 4.3 Sorting and Filtering Rules
- `sort`: explicit allowlisted `<field>:<asc|desc>` values per endpoint (never raw client SQL column names).
- Date filters: `fromDate` and `toDate` (inclusive ISO `YYYY-MM-DD`, validated `toDate >= fromDate`); timestamp filters: `from` and `to` (UTC ISO-8601).
- Free-text search: `q` trimmed, max length `120` chars, escaped safely for parameterized queries.

---

## 5. Concurrency, Idempotency, Resilience and Limits

### 5.1 Idempotency (`A-NFR-04`)
- **Header:** `Idempotency-Key: <UUIDv4>` (required on `POST /api/v1/imports/{importId}/commit`, `POST /api/v1/me/export-requests`, `POST /api/v1/me/deletion-requests`, `POST /api/v1/consents`, and `POST /api/v1/ai/conversations/{id}/messages`; strongly recommended on `POST /api/v1/transactions`).
- **Behavior:**
  - Same `Idempotency-Key` + same request hash within the retention window (24h or permanent on `import_batches` / `data_rights_requests`) returns the original `200`/`201`/`202` response without re-executing the mutation.
  - Same `Idempotency-Key` + different request payload returns **`409 IDEMPOTENCY_KEY_CONFLICT`**.
  - Concurrent in-flight duplicate returns **`409 IDEMPOTENCY_IN_PROGRESS`** (`retryable: true`).

### 5.2 Optimistic Locking (`DMD-005`)
- All mutable aggregate roots return `"version": <int64>` in JSON responses AND `ETag: W/"<version>"`.
- `PATCH` / `PUT` mutations on versioned resources accept either `If-Match: W/"<version>"` header or `expectedVersion` in the request body (documented per endpoint).
- Version mismatch returns **`409 OPTIMISTIC_LOCK_CONFLICT`** with the current resource version in problem details so the client can reload and retry cleanly.

### 5.3 Correlation ID, Tracing & Security Headers
- **Request:** Optional client `X-Correlation-Id` (UUIDv4) and W3C `traceparent`; if absent or malformed, `api-gateway` mints a fresh UUIDv4 `X-Correlation-Id`.
- **Response:** Every HTTP response (2xx, 4xx, 5xx) echoes `X-Correlation-Id` (`A-ERR-11`).
- **Forged Header Rejection:** `api-gateway` strips `X-User-Id`, `X-User-Roles`, `X-Internal-*`, `X-Forwarded-User` unconditionally; downstream services ignore any unsigned identity headers and verify JWT signatures independently (`ADR-007`).

### 5.4 Request Size Limits & Timeouts
- Standard JSON request body limit: **`256 KB`** (`413 PAYLOAD_TOO_LARGE`).
- AI chat user message length limit: **`4,000` characters** (prevents prompt stuffing & runaway token cost `OQ-45`).
- CSV/XLSX multipart upload limit: configurable via `OQ-29` / `OQ-32` (proposed baseline cap **`10 MB`** and **`10,000` rows**, flagged pending PO approval).
- Gateway route timeouts: `5s` standard CRUD/reads, `10s` import upload/commit, `30s` AI CFO turn. Internal timeouts/retries/circuit breakers follow Phase 1 [communication-architecture.md §6](../architecture/communication-architecture.md#6-timeout-retry-circuit-breaker-and-fallback-policy-matrix).

---

## 6. Reusable Financial Response Semantics (`BR-04`, `BR-05`, `BR-12`, `BR-15`, `AC-13`)

> [!IMPORTANT]
> **Non-Negotiable Financial Truthfulness Rule:** Unavailable, disconnected, or unconvertible financial data MUST **NEVER** be coerced to `"0.0000"`. Unavailable monetary values are ALWAYS JSON `null`, paired with an explicit `dataStatus` enum and `freshness` / `completeness` metadata.

### 6.1 Standard `DataAvailabilityStatus` Enum
| Value | Meaning | Monetary Value Rule | UI / AI Behavior |
|---|---|---|---|
| `AVAILABLE` | Fresh, authoritative data retrieved cleanly. | Exact decimal string (`"0.0000"` ONLY if legitimately zero!). | Render normally with currency & timestamp. |
| `PARTIAL` | Some sources or fields succeeded while others are missing/disconnected/unconverted. | Available sub-values populated; missing sub-values `null`; `missingSources[]` / `missingCategories[]` non-empty. | Show explicit partial badge (`BR-05`, `AI-15`). |
| `STALE` | Live provider failed/timed out; serving last cached snapshot (`A-ERR-01`). | Cached decimal values preserved; `isStale: true`, `retrievedAt` & `staleSince` populated. | Display prominent stale banner & last refresh time. |
| `UNAVAILABLE` | Provider disconnected, never synced, or downstream service failed with no cache (`AC-13`). | Monetary totals strictly **`null`** (never `"0.0000"`). | Display disconnected/unavailable state; never treat as zero. |
| `EMPTY` | Source is connected and available, and legitimately contains zero records (e.g., new user with zero recorded expenses). | Explicit `"0.0000"` allowed ONLY with `recordCount: 0` and `dataStatus: "EMPTY"`. | Display onboarding empty state (`Journey 9.1`, `A-UX-02`). |

### 6.2 Reusable `FreshnessMetadata` Object
```json
{
  "source": "INDMONEY_MCP",
  "dataStatus": "STALE",
  "isStale": true,
  "valuationAt": "2026-12-10T09:15:00Z",
  "retrievedAt": "2026-12-10T09:16:02Z",
  "delayClass": "DELAYED",
  "providerMessage": "Live provider timeout; displaying last cached snapshot."
}
```
- `delayClass`: `REAL_TIME | DELAYED | END_OF_DAY | UNKNOWN | NOT_APPLICABLE` (`PORT-07`, `PAC-07`).

### 6.3 Reusable `FxConversionMetadata` & Missing FX Rule (`BR-15`, `OQ-12`)
When an endpoint aggregates multi-currency values (e.g., `INR` + `USD` holdings or expenses):
- **When a sourced FX rate exists:**
```json
{
  "fxStatus": "CONVERTED",
  "reportingCurrency": "INR",
  "fxRate": {
    "baseCurrency": "USD",
    "quoteCurrency": "INR",
    "rate": "84.52000000",
    "rateSource": "<APPROVED_FX_PROVIDER>",
    "effectiveAt": "2026-12-10T09:00:00Z",
    "retrievedAt": "2026-12-10T09:01:00Z"
  }
}
```
- **When no sourced FX provider is approved or rate is unavailable (`OQ-12` currently PENDING):**
```json
{
  "fxStatus": "FX_UNAVAILABLE_PER_CURRENCY_ONLY",
  "reportingCurrency": "INR",
  "fxRate": null,
  "consolidatedTotal": null,
  "currencySubtotals": [
    { "currency": "INR", "amount": "450000.0000" },
    { "currency": "USD", "amount": "5200.0000" }
  ],
  "disclosure": "Consolidated multi-currency total is omitted because no sourced FX conversion rate is currently configured (OQ-12)."
}
```

### 6.4 Unresolved Calculation Formula Disclosure (`OQ-26`, `OQ-34`, `OQ-36`, `OQ-49`)
Every derived financial summary (`DASH-04` savings, `EXP-10` MoM comparison, `PORT-04` returns) MUST include a `calculationDisclosure` block so unresolved business rules are never disguised as finalized:
```json
{
  "formulaVersion": "savings.v1-provisional",
  "formulaStatus": "PROVISIONAL_PENDING_PO_APPROVAL",
  "includedTypes": ["INCOME", "EXPENSE"],
  "excludedTypes": ["TRANSFER", "INVESTMENT_CONTRIBUTION"],
  "pendingRuleRef": "OQ-26",
  "isPeriodComplete": false,
  "coverageDisclosure": "Partial month coverage: 2026-12-01 through 2026-12-10."
}
```

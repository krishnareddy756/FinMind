# FinMind — Standardized Error Contracts (RFC 9457 Problem Details)

| Field | Value |
|---|---|
| SDD Phase | Phase 3 — API and Event Contract Specifications |
| Status | **Proposed — Pending Product-Owner & Security Review** |
| Date | 10 December 2026 |
| Media Type | `application/problem+json` (RFC 9457 with FinMind extensions) |
| Governing Standards | [Communication Architecture](../architecture/communication-architecture.md) (§3.2) · [Security Architecture §4](../architecture/security-architecture.md#4-authorization-idor-protection-and-tenant-isolation) · `A-ERR-01`–`11`, `AC-15`, `AC-16` |

---

## 1. Canonical Error Envelope (`ProblemDetail`)

Every non-2xx HTTP response returned by `api-gateway` or any of the 7 microservices (both `/api/v1/` and `/internal/v1/`) uses `Content-Type: application/problem+json` and conforms to the `ProblemDetail` schema in [common-components.v1.yaml](../../contracts/openapi/common-components.v1.yaml):

```json
{
  "type": "https://api.finmind.app/errors/validation-error",
  "title": "Request validation failed",
  "status": 400,
  "detail": "One or more fields failed validation. Please review the highlighted fields.",
  "instance": "/api/v1/transactions",
  "errorCode": "VALIDATION_ERROR",
  "correlationId": "7f3c9d10-8e4b-4b2a-9a1e-1d2c3b4a5e6f",
  "timestamp": "2026-12-10T09:30:00Z",
  "retryable": false,
  "retryAfterSeconds": null,
  "fieldErrors": [
    {
      "field": "amount",
      "code": "MUST_BE_POSITIVE",
      "message": "Transaction amount must be greater than 0."
    }
  ],
  "failedSources": []
}
```

### Mandatory Field Definitions
| Field | Type | Required | Description |
|---|---|---|---|
| `type` | `string` (URI) | Yes | Stable documentation URI identifying the error class (`https://api.finmind.app/errors/<slug>`). |
| `title` | `string` | Yes | Short, constant human-readable summary of the problem type. |
| `status` | `integer` | Yes | Exact HTTP status code mirrored in the body. |
| `detail` | `string` | Yes | Safe, actionable user-facing explanation (**never** contains stack traces, SQL, hostnames, tokens, or secrets — `AC-15`). |
| `instance` | `string` | No | Request path that produced the error (query strings stripped to avoid leaking sensitive search terms or tokens). |
| `errorCode` | `string` (`UPPER_SNAKE_CASE`) | Yes | Stable machine-readable code for frontend branching and automated test assertions. |
| `correlationId` | `string` (`uuid`) | Yes | Matches `X-Correlation-Id` response header for support/trace lookup (`A-ERR-11`). |
| `timestamp` | `string` (`date-time` UTC) | Yes | Exact UTC instant the error was produced (`BR-14`). |
| `retryable` | `boolean` | Yes | Explicit client/caller guidance on whether retrying the same request may succeed. |
| `retryAfterSeconds` | `integer \| null` | No | Present on `429` rate-limit and `503` backoff responses (mirrors `Retry-After` HTTP header). |
| `fieldErrors` | `FieldError[]` | No | Present on `400`/`422` validation errors; each item has `{ field, code, message }`. |
| `failedSources` | `string[]` | No | Present when an upstream domain/provider dependency failed (`["INDMONEY_MCP"]`, `["GEMINI_API"]`). |

---

## 2. Hard Security & Spring Security 7 Rules

1. **Zero Secret / Internal Leakage (`AC-15`, `A-OBS-06`):** Error bodies MUST NEVER include `GEMINI_API_KEY`, OAuth access/refresh tokens, JWT strings, password hashes, PostgreSQL table/column names, Java class names, stack traces, or internal container hostnames.
2. **Anti-IDOR Non-Existence Masking (`BR-01`, `AC-02`, Spike 4):** When User A requests a resource ID belonging to User B (`transactions/{id}`, `budgets/{id}`, `consents/{id}`, `connections/{id}`, `conversations/{id}`, `memory/{id}`, `holdings/{id}`), services MUST return **`404 RESOURCE_NOT_FOUND`** — never `403` revealing that the ID exists for another account.
3. **Spring Security `7.2` Error-Dispatch Invariant (Spike 4 Finding):** Every service MUST handle domain exceptions via centralized `@RestControllerAdvice` returning explicit `ResponseEntity<ProblemDetail>` (and allow `DispatcherType.ERROR`) so `400`, `404`, `409`, and `422` errors are never silently rewritten to `401 Unauthorized`.

---

## 3. Canonical HTTP Status & Machine Error Code Registry

### 3.1 Authentication, Authorization & Security (`401`, `403`, `404`)
| HTTP | `errorCode` | Retryable | Owning Service(s) | Trigger & Guidance |
|---:|---|---|---|---|
| `401` | `UNAUTHORIZED` | No | Gateway, All | Missing, malformed, or expired access JWT. Client attempts refresh or prompts sign-in. |
| `401` | `TOKEN_REVOKED` | No | Gateway, `identity-service` | Access token `jti` found in Redis revocation denylist (`IAM-03`). Client clears session. |
| `401` | `INVALID_CREDENTIALS` | No | `identity-service` | Wrong email or password (uniform generic message preventing account enumeration). |
| `401` | `REFRESH_TOKEN_REUSE_DETECTED` | No | `identity-service` | Rotated refresh token replayed; entire token family revoked immediately (`ADR-007`). |
| `403` | `EMAIL_NOT_VERIFIED` | No | `consent-service`, `identity-service` | User attempted external provider connection before verifying email (`IAM-01`, `OQ-19`). |
| `403` | `CONSENT_REQUIRED` | No | `consent-service`, `portfolio-service` | Operation requires an active purpose-specific `ConsentRecord` (`BR-03`). |
| `403` | `SCOPE_VIOLATION_WRITE_FORBIDDEN` | No | `consent-service`, `portfolio-service`, `ai-cfo-service` | Requested scope or tool violates read-only policy (e.g., `insights:write` or trade action — `BR-02`, `AC-08`). |
| `403` | `ACCOUNT_LOCKED` | Yes* | `identity-service` | Temporary brute-force lockout active (`A-SEC-05`, `OQ-17`); includes `retryAfterSeconds`. |
| `403` | `INTERNAL_ROUTE_FORBIDDEN` | No | `api-gateway` | External client attempted to access `/internal/**` or `/actuator/**`. |
| `404` | `RESOURCE_NOT_FOUND` | No | All | Entity does not exist OR belongs to another user (anti-IDOR masking — `BR-01`, `AC-02`). |

### 3.2 Client Validation, Business Rules & Concurrency (`400`, `409`, `413`, `422`)
| HTTP | `errorCode` | Retryable | Owning Service(s) | Trigger & Guidance |
|---:|---|---|---|---|
| `400` | `VALIDATION_ERROR` | No | All | Schema, regex, required-field, unknown-property, or pagination `limit > max` error (`fieldErrors[]` populated). |
| `400` | `UNSUPPORTED_CURRENCY` | No | `expense-service`, `analytics-service`, `identity-service` | Non-ISO-4217 currency code (`BR-15`). |
| `400` | `INVALID_DATE_RANGE` | No | `expense-service`, `analytics-service`, `news-service` | `toDate < fromDate` or range exceeds allowed span. |
| `400` | `INVALID_IMPORT_FILE` | No | `expense-service` | Unsupported file extension/MIME type, corrupt CSV/XLSX, or unknown worksheet (`A-IMP-01`). |
| `409` | `EMAIL_ALREADY_EXISTS` | No | `identity-service` | Registration attempted with an existing active email (`IAM-01`). |
| `409` | `IDENTITY_LINK_VERIFICATION_REQUIRED` | No | `identity-service` | Google OIDC email matches an unverified/unlinked local account (`IAM-02`, `OQ-18`). |
| `409` | `OPTIMISTIC_LOCK_CONFLICT` | Yes | All mutable services | `If-Match` / `expectedVersion` does not match current DB `version` (`DMD-005`). Reload and retry. |
| `409` | `IDEMPOTENCY_KEY_CONFLICT` | No | All mutating services | Same `Idempotency-Key` reused with a different payload. |
| `409` | `IDEMPOTENCY_IN_PROGRESS` | Yes | All mutating services | Previous request with same `Idempotency-Key` is still executing. |
| `409` | `DUPLICATE_RESOURCE` | No | `expense-service`, `news-service`, `consent-service` | Duplicate category name, monthly budget, watchlist symbol, or active connection. |
| `409` | `IMPORT_INVALID_STATE` | No | `expense-service` | Attempted to commit an import batch not in `PREVIEW_READY` or with unresolved `DUPLICATE_CANDIDATE` rows (`BR-07`, `BR-08`). |
| `413` | `PAYLOAD_TOO_LARGE` | No | Gateway, `expense-service`, `ai-cfo-service` | JSON > `256 KB`, upload > configured file/row cap (`OQ-29`), or AI message > `4,000` chars. |
| `422` | `CATEGORY_IN_USE` | No | `expense-service` | Attempted to delete a category referenced by transactions where policy requires deactivation/reassignment (`OQ-27`). |
| `422` | `UNRESOLVABLE_DUPLICATES` | No | `expense-service` | Commit payload omits explicit resolution (`IMPORT` / `SKIP_DUPLICATE` / `KEEP_BOTH`) for flagged duplicate candidates (`BR-08`). |
| `422` | `MEMORY_APPROVAL_REQUIRED` | No | `ai-cfo-service` | Attempted to activate a financial memory without explicit user approval (`A-MEM-02`, `PAC-17`). |
| `422` | `TOKEN_EXPIRED_OR_CONSUMED` | No | `identity-service` | Single-use email verification or password reset token is expired or already used (`IAM-05`). |

### 3.3 Rate Limiting, External Providers & Fault Isolation (`429`, `502`, `503`, `504`)
| HTTP | `errorCode` | Retryable | Owning Service(s) | Trigger & Guidance |
|---:|---|---|---|---|
| `429` | `RATE_LIMIT_EXCEEDED` | Yes | `api-gateway` | Edge IP or user burst limit exceeded (`A-SEC-05`); includes `Retry-After`. |
| `429` | `AI_QUOTA_EXCEEDED` | Yes | `ai-cfo-service` | User exceeded daily AI message or token cap (`DEC-11`, `OQ-45`); includes reset timestamp. |
| `429` | `UPSTREAM_RATE_LIMITED` | Yes | `portfolio-service`, `news-service` | External provider quota exhausted (`MCP-05`, `NEWS-01`); includes `Retry-After`. |
| `502` | `EXTERNAL_PROVIDER_MALFORMED_RESPONSE` | Yes | `portfolio-service`, `news-service` | External payload failed schema validation or exceeded size cap (`A-ERR-04`, Spike 6). |
| `503` | `PROVIDER_NOT_APPROVED_GATED` | No | `consent-service`, `portfolio-service`, `news-service` | External provider feature flag is disabled because `DEC-14` (INDmoney) or `DEC-15` (News) gate is not yet cleared. |
| `503` | `PROVIDER_RECONNECT_REQUIRED` | No | `portfolio-service`, `consent-service` | External OAuth token expired/revoked upstream; user must reconnect (`A-ERR-05`). |
| `503` | `AI_SERVICE_UNAVAILABLE` | Yes | `ai-cfo-service` | Gemini API outage or circuit breaker open (`A-ERR-03`, `AC-16`); non-AI routes remain `200 OK`. |
| `503` | `SERVICE_UNAVAILABLE` | Yes | `api-gateway`, All | Downstream microservice unavailable or circuit breaker open (`BR-16`). |
| `504` | `UPSTREAM_TIMEOUT` | Yes | `api-gateway`, All | Downstream service or external provider exceeded timeout budget (`ADR-013`). |
| `500` | `INTERNAL_SERVER_ERROR` | Yes | All | Unexpected unhandled server failure; safe generic message + `correlationId` (`A-ERR-11`). |

---

## 4. Internal Error Propagation Standard (`/internal/v1/` → `/api/v1/`)

1. **No Raw Cascading 500s (`BR-16`, `AC-13`):** When an orchestrating service (`analytics-service`, `news-service`, `ai-cfo-service`) receives `429`, `502`, `503`, `504`, or a circuit-open error from a downstream optional/degradable service (`portfolio-service`, `news-service`):
   - It MUST NOT fail the entire user request with `500`.
   - Instead, it returns **`200 OK`** with `dataStatus: "PARTIAL"` (or `"STALE"` / `"UNAVAILABLE"`), sets unavailable monetary totals to `null`, and lists the degraded domain in `failedSources[]` (`AI-15`, `DASH-01`).
2. **Auth Error Pass-Through:** If a downstream internal call returns `401 UNAUTHORIZED` or `401 TOKEN_REVOKED`, the caller MUST immediately propagate `401` back to the browser rather than silently downgrading to partial data.
3. **Correlation Preservation:** Every internal error response carries the exact ingress `correlationId` for end-to-end tracing (`A-OBS-05`).

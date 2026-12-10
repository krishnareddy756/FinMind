# FinMind — Communication Architecture

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Status | **Proposed — Pending Product-Owner Architecture Review** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [DEC-03](../decisions/decision-register.md#dec-03), [ADR-004](architecture-decisions.md#adr-004), [ADR-013](architecture-decisions.md#adr-013) |

---

## 1. Communication Principles

1. **Synchronous REST by default** for user-facing requests, deterministic analytics queries, and AI tool calls where immediate request/response semantics are required (`DEC-03`).
2. **Asynchronous RabbitMQ strictly where justified** (`DEC-03`): used only for durable decoupling, fan-out across multiple database owners, offloading long-running I/O (provider sync, multi-service export/deletion), and non-blocking compliance audit ingestion. RabbitMQ is **never** used to simulate synchronous RPC reads.
3. **Zero-trust propagation:** Every internal REST call carries the authenticated user's signed JWT (`Authorization: Bearer ...`) and tracing/correlation headers. Unsigned identity headers (e.g., `X-User-Id`) are stripped at the edge and rejected downstream.
4. **Failure containment:** Every cross-service and external call has explicit connect/read timeouts, bounded retries (idempotent operations only), circuit breakers, and safe degraded envelopes (`BR-16`, `MCP-05`, Spike 6).

---

## 2. API Gateway (`api-gateway`) Responsibilities

### In Scope
- **Single External Ingress:** Routes `/api/v1/**` paths to the owning microservice; blocks direct external access to `/internal/v1/**` and `/actuator/**`.
- **Header Hygiene (Anti-Spoofing):** Unconditionally strips incoming `X-User-Id`, `X-User-Roles`, `X-Internal-*`, and untrusted proxy headers before forwarding.
- **Correlation & Trace Initialization:** Accepts or mints a UUIDv4 `X-Correlation-Id` and W3C `traceparent` header on every ingress request and echoes `X-Correlation-Id` in every response (`A-ERR-11`).
- **Edge Rate Limiting (Redis-backed):** Applies tiered limits: strict brute-force limits on `/api/v1/auth/**` (`A-SEC-05`), standard per-user/IP quotas on CRUD/read routes, and tighter per-user quotas on `/api/v1/ai/**` (`OQ-45`).
- **Defense-in-Depth Edge JWT Check:** Validates JWT signature against cached `identity-service` JWKS and checks Redis `jti` revocation denylist on protected paths, rejecting invalid tokens early at the edge (while downstream services still re-validate independently).
- **CORS & Security Headers:** Enforces explicit allowed web origins, HSTS, `X-Content-Type-Options: nosniff`, and CSP boundaries.

### Explicit Non-Responsibilities
- No business logic, financial calculations, database access, response aggregation across services, or direct calls to Gemini/INDmoney/News.

---

## 3. Synchronous REST Architecture

### 3.1 URI & Contract Conventions (Conceptual — Detailed OpenAPI Belongs to Phase 2)
- **External API prefix:** `/api/v1/<domain-resource>` (routed via `api-gateway`).
- **Internal service-to-service prefix:** `/internal/v1/<domain-resource>` (reachable only inside private Docker network / AWS VPC security groups; never routed by `api-gateway`).
- **Pagination & Bounded Queries (`A-NFR-03`):** Every collection endpoint (`transactions`, `holdings`, `news`, `conversations`) enforces server-side maximum page size and deterministic sort order.
- **Serialization Standard:** Jackson 3 (`tools.jackson.*`) JSON with ISO-8601 UTC instants (`2026-12-10T07:21:58Z`), ISO-8601 `YYYY-MM-DD` local transaction dates (`OQ-34`), ISO-4217 3-letter currency codes (`INR`, `USD`), and JSON string/decimal representation preserving fixed `BigDecimal` scale (never binary floating-point — `A-DQ-02`).

### 3.2 Standardized Error Envelope & Spring Security 7 Rule
Every non-2xx error returns an RFC 9457 Problem Details-compatible JSON payload containing:
- `type`, `title`, `status`, `errorCode` (machine-readable), `message` (user-safe, actionable), `correlationId` (`A-ERR-11`), `timestamp`, and optional `fieldErrors[]`.
- **Never includes** stack traces, SQL errors, internal hostnames, tokens, or provider secrets (`AC-15`).
- **Spike 4 Spring Security `7.2` Rule:** Every microservice must handle domain errors (`400`, `403`, `404`, `409`, `503`) via centralized `@RestControllerAdvice` / explicit `ResponseEntity` responses (and permit `DispatcherType.ERROR` appropriately) so internal `/error` dispatches are never masked as `401 Unauthorized`.

### 3.3 Idempotency for Mutations
- Bulk CSV/Excel import commits (`EXP-04`, `A-NFR-04`), consent grants, and data-rights requests (`IAM-06`) require a client-supplied `Idempotency-Key` header (or batch UUID) stored in the owning service's database/Redis so retries never create duplicate transactions or duplicate sagas.

---

## 4. Asynchronous RabbitMQ Architecture (Conceptual Topology)

### 4.1 Exchange, Queue, and Routing-Key Design

```mermaid
flowchart LR
    PUB["Producing Services<br/>(Transactional Outbox)"] -->|"AMQP Publish<br/>(routing key: domain.entity.action.v1)"| EX(("Topic Exchange:<br/>finmind.events"))

    EX -->|"audit.event.v1"| Q_AUD["Queue: q.consent.audit-events"]
    EX -->|"consent.granted.v1"| Q_CGR_P["Queue: q.portfolio.consent-granted"]
    EX -->|"consent.revoked.v1"| Q_CREV_P["Queue: q.portfolio.consent-revoked"]
    EX -->|"consent.revoked.v1"| Q_CREV_A["Queue: q.analytics.consent-revoked"]
    EX -->|"consent.revoked.v1"| Q_CREV_N["Queue: q.news.consent-revoked (PF-01)"]
    EX -->|"expense.transactions.changed.v1"| Q_EXP_A["Queue: q.analytics.expense-changed"]
    EX -->|"portfolio.snapshot.updated.v1"| Q_PORT_A["Queue: q.analytics.portfolio-updated"]
    EX -->|"portfolio.sync.requested.v1"| Q_SYNC["Queue: q.portfolio.sync-worker"]
    EX -->|"identity.user.deletion-requested.v1<br/>identity.user.export-requested.v1"| Q_DR["Per-Service Data-Rights Queues<br/>q.&lt;svc&gt;.datarights (6 queues)"]
    EX -->|"datarights.service-*.completed.v1"| Q_DR_ID["Queue: q.identity.datarights-replies"]

    Q_AUD & Q_CREV_P & Q_EXP_A & Q_SYNC & Q_DR -.->|"On Failure (Retry Exhausted)"| DLX(("Dead-Letter Exchange:<br/>finmind.dlx"))
    DLX --> DLQ["Per-Consumer DLQs<br/>dlq.&lt;consumer&gt;.&lt;purpose&gt;"]
```

### 4.2 Conceptual Event Catalogue and Ownership

| Event Routing Key | Event Owner (Producer) | Consumer(s) | Why Asynchronous? |
|---|---|---|---|
| `audit.event.v1` | All 7 domain services | `consent-service` | High-volume compliance writes decoupled from user latency; durable buffering (`A-MCS-07`). |
| `consent.granted.v1` | `consent-service` | `portfolio-service` | Triggers initial background portfolio sync after user grants OAuth consent (`Journey 9.2`). |
| `consent.revoked.v1` | `consent-service` | `portfolio-service`, `analytics-service`, `news-service` *(reconciled `PF-01`)* | Decoupled multi-service cleanup, cache purge, and `HOLDING_REF` match clearing upon provider disconnect (`PORT-08`, `MCP-07`, `NEWS-05`). |
| `expense.transactions.changed.v1` | `expense-service` | `analytics-service` | Asynchronous refresh/invalidation of dashboard read projections after CRUD or CSV commit. |
| `portfolio.snapshot.updated.v1` | `portfolio-service` | `analytics-service` | Updates consolidated dashboard portfolio & net-worth projections after background sync. |
| `portfolio.sync.requested.v1` | `portfolio-service` | `portfolio-service` | Offloads slow external MCP calls & rate-limit backoff off synchronous HTTP threads (`MCP-05`). |
| `identity.session.revoked.v1` | `identity-service` | `api-gateway` *(optional if not reading shared Redis)* | Fast propagation of explicit sign-out / session revocation (`IAM-03`). |
| `identity.user.deletion-requested.v1` / `identity.user.export-requested.v1` | `identity-service` | `consent-service`, `expense-service`, `analytics-service`, `portfolio-service`, `news-service`, `ai-cfo-service` | Cross-service multi-DB saga (`IAM-06`) requiring durable retries and verifiable completion across 7 PostgreSQL DBs. |
| `datarights.service-deletion.completed.v1` / `datarights.service-export.completed.v1` | All 6 downstream services *(incl. `analytics-service` symmetrically — `PF-02`)* | `identity-service` | Reports per-service saga completion back to `DataRightsRequest` coordinator. |

*(Reconciled in Phase 3/4 `PF-05`: These **10 mandatory events + 1 conditional event** (`identity.session.revoked.v1`) implement exactly **6 canonical asynchronous workflows** — Audit Ingestion, Consent Grant/Revocation Cleanup, Dashboard Projection Refresh, Portfolio Background Sync, Account Data Export, and Account Deletion. See [rabbitmq-event-catalog.md](../api-contracts/rabbitmq-event-catalog.md).)*

### 4.3 Event Envelope, Versioning, and Transactional Outbox
- **Standard Envelope Fields:** `eventId` (UUIDv4, idempotency key), `eventType`, `schemaVersion` (`v1`), `occurredAt` (UTC ISO-8601), `producer`, `correlationId`, `traceparent`, `userId` (UUID), and minimal `payload` (**strictly excluding raw secrets, tokens, or unnecessary sensitive financial arrays** — carry entity/period IDs wherever practical per `A-SEC-10` / `A-OBS-06`).
- **Schema Evolution Rules:** Additive optional fields remain within `.v1`. Breaking changes require a new versioned routing key (`.v2`) published concurrently during migration windows.
- **Transactional Outbox Pattern:** Services emitting critical state-change events (`consent.revoked.v1`, `expense.transactions.changed.v1`, `identity.user.deletion-requested.v1`) persist an outbox row in the same local PostgreSQL transaction as the domain mutation and relay it to RabbitMQ asynchronously — preventing lost events on broker outage or crash between DB commit and AMQP publish.

### 4.4 Retry, Dead-Letter Queue (DLQ), and Idempotency Strategy
- **Consumer Idempotency (`A-NFR-04`):** Every consumer records processed `eventId` values (in its local PostgreSQL `processed_events` table or TTL-bounded Redis set where appropriate) so redelivered messages are safely skipped.
- **Bounded Retries with Exponential Backoff:** Transient failures route through bounded retry queues (e.g., `5s` → `30s` → `120s`, max 3 retries) via TTL + dead-letter routing back to the main queue; non-retryable deserialization/schema errors route directly to the DLQ without retry storms.
- **DLQ Monitoring & Replay:** Every consumer owns a dedicated `dlq.<consumer>.<purpose>`. DLQ depth > 0 triggers an operational alert (`A-OBS-02`). Operators inspect correlation IDs (without raw PII in logs) and replay after fixing the root cause.

---

## 5. Correlation ID and Distributed Tracing Propagation

1. `api-gateway` generates `X-Correlation-Id` (UUIDv4) if absent and starts an OpenTelemetry span (`traceparent`).
2. Every synchronous `RestClient` call propagates `X-Correlation-Id` and `traceparent` automatically via Micrometer Tracing / OpenTelemetry interceptors (`A-OBS-05`).
3. Every RabbitMQ producer copies `X-Correlation-Id` and `traceparent` into AMQP message headers; every consumer restores them into SLF4J MDC before logging or invoking downstream actions.
4. Log encoders run a mandatory **secret/PII redaction converter** (`A-OBS-06`, `AC-15`) across all structured JSON logs before shipping to CloudWatch / local stdout.

---

## 6. Timeout, Retry, Circuit Breaker, and Fallback Policy Matrix

*(Grounded in [Spike 6](../validation/resilience-spike.md) Resilience4j `2.3.0`/`2.4.0` verification.)*

| Call Class | Connect / Read Timeout | Max Retries | Circuit Breaker Policy | Fallback / Degraded Behaviour |
|---|---|---|---|---|
| **Internal Service Reads (`GET`)** | `500ms` / `2–3s` | 1 retry (50–150ms jitter) | Sliding window `10`, min calls `5`, failure rate `50%`, open `30s` | Return cached/stale value if permitted, or explicit `partial=true` + `failedSources[]` |
| **Internal Service Mutations (`POST/PATCH/DELETE`)** | `500ms` / `4s` | **0 automatic retries** (unless caller passes explicit `Idempotency-Key`) | Same breaker; fast-fail when open | Return safe `503` with `correlationId` (`A-ERR-08`/`11`) |
| **External Portfolio MCP (`INDmoney`, Gated)** | `1s` / `5s` | 1 bounded retry on network/5xx (never on 401/403/429 without `Retry-After`) | Sliding window `5`, failure rate `50%`, open `60s` + payload cap (`64 KB`–`1 MB`, tunable per `MCP-01`) | Serve stale snapshot labelled `stale=true` + `retrievedAt` (`A-ERR-01`); or `UNAVAILABLE` (`totalValue=null`, `AC-13`) |
| **External News API (Gated)** | `1s` / `4s` | 1 bounded retry on network/5xx | Sliding window `5`, failure rate `50%`, open `60s` | Serve Redis/DB cached headlines with last-updated timestamp; disclose missing live news to AI (`A-ERR-02`) |
| **External Gemini Developer API** | `1s` / `20s` *(per turn; TBD after live Spike 1 benchmark `OQ-05`)* | 1 retry on transient `503`/`504` only | Sliding window `5`, failure rate `50%`, open `30s` | Graceful `503 AI_SERVICE_UNAVAILABLE` with `correlationId`; **all non-AI features remain `200 OK` (`BR-16`, `AC-16`)** |

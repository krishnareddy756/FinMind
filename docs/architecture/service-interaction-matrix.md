# FinMind — Service Interaction Matrix and Dependency Graph

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Status | **Proposed — Pending Product-Owner Architecture Review** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [DEC-03](../decisions/decision-register.md#dec-03), [ADR-002](architecture-decisions.md#adr-002), [ADR-004](architecture-decisions.md#adr-004) |

---

## 1. Microservice Interaction Diagram (Strictly Acyclic DAG)

```mermaid
flowchart LR
    WEB["Web Client<br/>(React + Vite + TS)"]
    GW["api-gateway"]

    subgraph Layer4["Layer 4: Conversational Orchestration (No Callers Except Gateway)"]
        AI["ai-cfo-service"]
    end

    subgraph Layer3["Layer 3: Cross-Domain Aggregation & News"]
        ANA["analytics-service"]
        NEWS["news-service"]
    end

    subgraph Layer2["Layer 2: Core Financial Domain Services"]
        EXP["expense-service"]
        PORT["portfolio-service"]
    end

    subgraph Layer1["Layer 1: Foundation & Security Services (Zero Sync Outbound Calls)"]
        ID["identity-service"]
        CON["consent-service"]
    end

    RMQ[["RabbitMQ<br/>(Justified Async Flows)"]]

    subgraph Ext["External Systems"]
        GOAUTH["Google OIDC"]
        GEMINI["Gemini API"]
        IND["INDmoney MCP<br/>[GATED]"]
        EXTN["News Provider<br/>[GATED]"]
        FX["FX Provider<br/>[PENDING]"]
    end

    WEB ==>|"HTTPS REST (Browser)"| GW

    GW -->|"REST"| ID
    GW -->|"REST"| CON
    GW -->|"REST"| EXP
    GW -->|"REST"| ANA
    GW -->|"REST"| PORT
    GW -->|"REST"| NEWS
    GW -->|"REST"| AI

    AI -->|"REST (User JWT)"| ANA
    AI -->|"REST (User JWT)"| EXP
    AI -->|"REST (User JWT)"| PORT
    AI -->|"REST (User JWT)"| NEWS
    AI -->|"REST (User JWT)"| ID

    ANA -->|"REST (User JWT)"| EXP
    ANA -->|"REST (User JWT · Optional)"| PORT
    ANA -->|"REST (User JWT)"| ID

    NEWS -->|"REST (User JWT · Optional Symbols)"| PORT
    PORT -->|"REST (User JWT · Token Broker)"| CON

    ID -.->|"AMQP: deletion, export, session-revoked, audit"| RMQ
    CON -.->|"AMQP: consent-revoked/granted · consumes audit"| RMQ
    EXP -.->|"AMQP: tx-changed, audit, data-rights"| RMQ
    PORT -.->|"AMQP: snapshot-updated, sync-req, audit, data-rights"| RMQ
    ANA -.->|"AMQP: consumes tx/snapshot/revoked/deletion"| RMQ
    NEWS -.->|"AMQP: audit, consumes deletion/export"| RMQ
    AI -.->|"AMQP: audit, consumes deletion/export"| RMQ

    ID ==>|"HTTPS OIDC"| GOAUTH
    AI ==>|"HTTPS Spring AI"| GEMINI
    PORT -.->|"HTTPS MCP [Gated]"| IND
    NEWS -.->|"HTTPS REST/MCP [Gated]"| EXTN
    ANA -.->|"HTTPS REST [Pending]"| FX
```

### Acyclicity Proof (Zero Circular Dependencies)
Every synchronous REST edge flows **strictly downward** across the four dependency layers:
- **Layer 4 (`ai-cfo-service`)** → Layers 3, 2, 1
- **Layer 3 (`analytics-service`, `news-service`)** → Layers 2, 1
- **Layer 2 (`expense-service`, `portfolio-service`)** → Layer 1 only (`expense-service` has **zero** sync dependencies!)
- **Layer 1 (`identity-service`, `consent-service`)** → **Zero** synchronous internal dependencies (services validate JWTs via cached `identity-service` JWKS public keys without calling back in a request loop).

Cross-service reactions flowing upward or sideways (e.g., `consent.revoked.v1` → `portfolio-service`/`analytics-service`, `identity.user.deletion-requested.v1` → all services, `audit.event.v1` → `consent-service`) occur **strictly asynchronously over RabbitMQ**.

---

## 2. Synchronous REST Interaction Matrix

| Caller | Callee | Conceptual Capability | Auth Context | Timeout Budget | Retry Policy | Circuit Breaker / Fallback | Criticality |
|---|---|---|---|---|---|---|---|
| `web-client` | `api-gateway` | All public `/api/v1/**` calls | HTTPS + JWT Bearer (or public auth endpoints) | Per route (`5s` standard, `30s` AI) | Client-side TanStack Query safe GET retries only | Graceful UI error/stale state (`A-UX-02`) | Critical |
| `api-gateway` | `identity-service` | Fetch `/.well-known/jwks.json` | Public JWKS | `2s` | 2 retries on startup/refresh | Serve last cached JWKS keys until TTL expires | Critical |
| `api-gateway` | All 7 services | Proxy `/api/v1/**` routes | Verified JWT + `X-Correlation-Id` (forged headers stripped) | `5s` CRUD/read · `10s` import · `30s` AI | None at gateway for mutations | Route-scoped `503` with `correlationId`; other routes unaffected | Critical |
| `ai-cfo-service` | `expense-service` | Period summary, category breakdown, budget status (`AI-04`) | Propagated User JWT | `2.5s` | 1 retry (GET idempotent) | Circuit opens → AI marks `partial=true`, `failedSources=["expenses"]` | High |
| `ai-cfo-service` | `analytics-service` | Deterministic calc tools (`AI-11`, `BR-09`) | Propagated User JWT | `2.5s` | 1 retry (GET idempotent) | Circuit opens → AI refuses arithmetic fabrication (`BR-12`) | High |
| `ai-cfo-service` | `portfolio-service` | Holdings, summary, allocation (`AI-03`) | Propagated User JWT | `3s` | 1 retry (GET idempotent) | Stale cached snapshot (`stale=true`) or `UNAVAILABLE` (`totalValue=null`, `AC-13`) | Medium (Degradable) |
| `ai-cfo-service` | `news-service` | Search news, relevant holding/watchlist metadata (`AI-05`) | Propagated User JWT | `3s` | 1 retry (GET idempotent) | Cached news or `partial=true`, `failedSources=["news"]` (`A-ERR-02`) | Medium (Degradable) |
| `ai-cfo-service` | `identity-service` | User locale, time zone, currency preferences | Propagated User JWT (short cache) | `1.5s` | 1 retry | Fall back to JWT claims / default `INR` + disclose assumption | Medium |
| `analytics-service` | `expense-service` | Cash flow, monthly totals, MoM comparison (`DASH-03`, `EXP-10`) | Propagated User JWT | `2.5s` | 1 retry | Dashboard expense widget error; does not crash other widgets | High |
| `analytics-service` | `portfolio-service` | Portfolio value, holdings & freshness (`DASH-02`, `DASH-07`) | Propagated User JWT | `3s` | 1 retry | Stale snapshot or `portfolio: UNAVAILABLE` (`BR-05`, `BR-16`) | Medium (Degradable) |
| `analytics-service` | `identity-service` | Reporting currency & time zone (`IAM-04`, `BR-14`) | Propagated User JWT (short cache) | `1.5s` | 1 retry | Default `INR` / UTC with explicit UI label | Medium |
| `news-service` | `portfolio-service` | User holding tickers/ISINs for `NEWS-05` matching | Propagated User JWT | `2s` | 1 retry | **Graceful fallback to watchlist-only matching** (never blocks news feed) | Low (Optional enrichment) |
| `portfolio-service` | `consent-service` | Verify active `portfolio:read` consent & fetch short-lived scoped access token | Service auth + Propagated User JWT | `2s` | 1 retry | Fail closed (do not call provider); return stale cache or prompt reconnect (`A-ERR-05`) | High (for sync) |
| `portfolio-service` | `consent-service` | Trigger provider disconnect/revocation (`PORT-08`, `MCP-07`) | Propagated User JWT | `4s` | Bounded retry | Revoke local token immediately; queue async provider `/revoke` retry on transient provider failure | High |

---

## 3. Asynchronous RabbitMQ Interaction Matrix

Only **six justified asynchronous workflows** use RabbitMQ (`DEC-03`). All synchronous user queries remain REST.

| Routing Key / Event | Producer | Consumer(s) | Justification for Asynchronous RabbitMQ | Idempotency & Ordering |
|---|---|---|---|---|
| `audit.event.v1` | All 7 domain services | `consent-service` (Audit Store) | Decouples high-volume compliance audit writes (`A-MCS-07`) from user request latency; guarantees durable delivery if audit store restarts. | Deduplicated by `eventId` (UUID); append-only. |
| `consent.revoked.v1` | `consent-service` | `portfolio-service`, `analytics-service` | Fan-out cleanup across services when a user disconnects a provider (`PORT-08`, `MCP-07`, `OQ-38`) without coupling `consent-service` synchronously to downstream consumers. | Idempotent by `(userId, provider, consentVersion)`. |
| `expense.transactions.changed.v1` | `expense-service` | `analytics-service` | Triggers asynchronous invalidation/refresh of precomputed dashboard read projections & Redis caches after manual edits or bulk CSV commits without slowing CRUD/import commits. | Idempotent recompute by `(userId, period)`; out-of-order safe via event timestamp/version. |
| `portfolio.snapshot.updated.v1` | `portfolio-service` | `analytics-service` | Updates dashboard portfolio & net-worth read projections asynchronously after a background or manual portfolio sync completes. | Idempotent upsert by `(userId, provider, snapshotTimestamp)`. |
| `portfolio.sync.requested.v1` | `portfolio-service` (or `consent-service` on `consent.granted.v1`) | `portfolio-service` (sync worker) | Offloads multi-tool external MCP network calls & rate-limit backoff (`MCP-05`) off HTTP request threads. | Idempotent coalescing by `(userId, provider)` with Redis/DB in-flight lock. |
| `identity.user.deletion-requested.v1` & `identity.user.export-requested.v1` (+ `datarights.service-*.completed.v1`) | `identity-service` ↔ all data-owning services | `consent-service`, `expense-service`, `analytics-service`, `portfolio-service`, `news-service`, `ai-cfo-service` → status replies to `identity-service` | Long-running multi-service saga (`IAM-06`) spanning 7 separate PostgreSQL databases (`DEC-05`); requires durable retries, completion tracking, and auditable proof without blocking an HTTP request. | Strictly idempotent by `requestId` (`UUID`); every service tracks processed `requestId`. |

---

## 4. Core User Journey Interaction Walkthroughs (BRD §9)

1. **Onboarding & Manual Expense Start (Journey 9.1 & 9.3):**
   `web-client` → `api-gateway` → `identity-service` (registers user + default `INR` profile, verifies email) → `expense-service` (manual CRUD & two-step CSV preview/commit) → publishes `expense.transactions.changed.v1` & `audit.event.v1` to RabbitMQ. **Zero calls to `portfolio-service`, `news-service`, or `ai-cfo-service` (`BR-16`).**
2. **Overview Dashboard Load (BRD §6.2):**
   `web-client` → `api-gateway` → `analytics-service` → reads fresh/cached expense summary (`expense-service`) + portfolio summary (`portfolio-service`, degrading gracefully to `UNAVAILABLE` if disconnected) → applies sourced FX if mixed currencies (`BR-15`, `OQ-12`) → returns widgets with `completeness=PARTIAL` and per-widget `freshness` timestamps (`DASH-08`).
3. **AI CFO Cross-Domain Query (Journey 9.4 & 9.5):**
   `web-client` → `api-gateway` → `ai-cfo-service` (verifies JWT, loads conversation + approved memory, invokes Gemini via Spring AI) → Gemini selects allowlisted read-only tools → `ai-cfo-service` propagates user JWT over REST to `expense-service`, `analytics-service`, `portfolio-service`, and `news-service` → wraps external text in `<untrusted_data>` → validates Gemini's grounded response via Output Policy Guard (`BR-13`, `AC-15`) → persists conversation & emits `audit.event.v1`.
4. **Provider Disconnect (`PORT-08`, `MCP-07`):**
   `web-client` → `api-gateway` → `consent-service` (marks consent `REVOKED`, calls provider `/revoke`, deletes encrypted OAuth token) → publishes `consent.revoked.v1` → `portfolio-service` halts future syncs & executes documented cleanup policy (`OQ-38`) and `analytics-service` clears portfolio cache.

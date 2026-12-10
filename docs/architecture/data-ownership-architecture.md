# FinMind — Data Ownership Architecture

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification *(Conceptual ownership only — NO SQL tables or migrations in Phase 1)* |
| Status | **Proposed — Pending Product-Owner Architecture Review** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-05](../decisions/decision-register.md#dec-05), [DEC-06](../decisions/decision-register.md#dec-06), [DEC-12](../decisions/decision-register.md#dec-12), [DEC-13](../decisions/decision-register.md#dec-13), [ADR-005](architecture-decisions.md#adr-005), [ADR-012](architecture-decisions.md#adr-012) |

---

## 1. Database-per-Service Charter (`DEC-05`)

1. **Exclusive Data Ownership:** Every stateful microservice owns its own dedicated **PostgreSQL** database, connection credentials (least-privilege DB user scoped strictly to that database), and Flyway schema migration history.
2. **Zero Cross-Service Database Access:** No microservice — especially `ai-cfo-service` and `analytics-service` — may open a JDBC connection to, query tables in, or join across another microservice's database.
3. **Selective Redis Mandate (`DEC-06`):** Redis is used **only where explicitly justified** (distributed rate limiting, short-lived revocation checks, bounded stale-aware caches, idempotency/in-flight locks). Redis is **never** a primary system of record; losing Redis must degrade performance or trigger safe fallback, never lose committed financial data.
4. **Tenant Isolation at Every Data Access Path (`BR-01`, `A-SEC-03`):** Every user-owned entity carries a mandatory `userId` owner key, and every repository read/update/delete enforces `userId` scoping from the verified server-side JWT.

---

## 2. Per-Service Data Ownership and Storage Matrix

| Microservice | PostgreSQL DB? | Redis? & Explicit Justification | Conceptual Owned Entities (BRD §11) | Sensitivity / Encryption Posture | Cross-Service Access Pattern |
|---|---|---|---|---|---|
| **`api-gateway`** | **No** | **Yes** — Distributed edge rate limiting (`A-SEC-05`, `OQ-45`), JWKS public-key cache, fast `jti` token revocation lookup (`IAM-03`). | None persistent. | Low (ephemeral counters & public keys only; zero financial payloads). | Proxies REST; never persists domain state. |
| **`identity-service`** | **Yes** (`identity_db`) | **Yes** — Login brute-force lockout counters (`A-SEC-05`), active `jti` revocation denylist (`IAM-03`), short-lived verification/reset throttling. | `User`, `UserProfile`, `AuthIdentity`, `RefreshSession`, `VerificationToken`, `DataRightsRequest`, `OutboxEvent`. | **High PII** (hashed passwords only `A-SEC-04`; TLS + RDS encryption at rest; single-use hashed tokens). | Exposes `/internal/v1/users/me/preferences` (REST); orchestrates `IAM-06` via RabbitMQ. |
| **`consent-service`** | **Yes** (`consent_audit_db`) | **No** *(not justified — consent decisions & token decryption must be strongly consistent against PostgreSQL + KMS)*. | `ConsentRecord`, `ExternalConnection`, `EncryptedTokenSecret`, `AuditEvent` (append-only, redacted), `ProcessedEvent`, `OutboxEvent`. | **Critical Secrets + Compliance** (KMS envelope encryption for external OAuth tokens `A-SEC-09`; append-only redacted audit logs `A-MCS-07`). | Exposes authenticated token-broker REST endpoint solely to `portfolio-service`; consumes `audit.event.v1` from RabbitMQ. |
| **`expense-service`** | **Yes** (`expense_db`) | **No** *(not justified for MVP — PostgreSQL indexes serve user-scoped CRUD & paginated history well under `2s` p95 `A-NFR-01`; avoids cache-invalidation risk on financial ledger edits)*. | `Transaction` (5 `DEC-13` types), `Category`, `Budget`, `ImportBatch`, `ImportRowPreview`, `ProcessedEvent`, `OutboxEvent`. | **High Financial PII** (encrypted at rest; strict `userId` scoping; fixed-precision `BigDecimal`). | Exposes deterministic internal REST summaries to `analytics-service` & `ai-cfo-service`; publishes `expense.transactions.changed.v1`. |
| **`analytics-service`** | **Yes** (`analytics_db`) | **Yes** — Short-TTL cached dashboard overview responses (`A-NFR-01` p95 < 2s target) and sourced FX rate cache (`BR-15`, `OQ-12`). | `DashboardReadProjection` (materialized user summaries + freshness metadata), `FxRateSnapshot` (rate, source, timestamp), `ProcessedEvent`. | **High Financial Derived Data** (user-scoped read projections; never authoritative over `expense-service` or `portfolio-service`). | Reads `expense-service`, `portfolio-service`, `identity-service` via REST; updates projections via RabbitMQ events; serves deterministic calc REST tools to `ai-cfo-service`. |
| **`portfolio-service`** | **Yes** (`portfolio_db`) | **Yes** — Stale-aware snapshot cache (`A-ERR-01`), in-flight sync coalescing lock, and provider rate-limit budget tracker (`MCP-05`). | `PortfolioSnapshot`, `Holding`, `Instrument`, `MarketDataPoint`, `ProviderCapabilityMap`, `ProcessedEvent`, `OutboxEvent`. | **High Financial PII** (read-only holdings; retains original provider IDs, valuation time, retrieval time, delay class `BR-04`). | Fetches short-lived access token from `consent-service` via REST; serves read-only holdings/symbols via REST to `analytics-service`, `news-service`, `ai-cfo-service`; publishes `portfolio.snapshot.updated.v1`. |
| **`news-service`** | **Yes** (`news_db`) | **Yes** — Shared India/US feed & ticker-search cache to protect external provider daily/minute quotas (`NEWS-01`, `R-07`). | `NewsArticle` (metadata + permitted short snippet + attribution URL only — `A-NMC-02`), `WatchlistItem`, `ArticleBookmark`, `EntityAliasMap`, `ProcessedEvent`. | **Mixed** (`NewsArticle` is shared public licensed metadata; `WatchlistItem` & `ArticleBookmark` are private user-scoped `NEWS-04`/`09`). | Reads holding symbols optionally from `portfolio-service` via REST; serves attributed news tools via REST to `ai-cfo-service`. |
| **`ai-cfo-service`** | **Yes** (`ai_cfo_db`) | **Yes** — Per-user daily AI message & token quota enforcement (`OQ-45`, `R-08`) to cap platform-paid Gemini API costs (`DEC-11`). | `Conversation`, `ChatMessage` (messages, citations, model/token metadata, redacted tool refs `OQ-43`), `FinancialMemory` (explicitly user-approved context items `AI-07`), `ProcessedEvent`. | **High Sensitive Financial Context** (encrypted at rest; zero raw provider tokens; memory minimization `A-MEM-05`; user inspect/edit/delete/disable `AC-14`). | Calls domain services strictly via REST tools; **zero other services read `ai_cfo_db`**. |

*(Note: `news-service` stores `NewsArticle` metadata shared across users within provider licensing limits `A-NMC-03`, while `WatchlistItem` and `ArticleBookmark` are strictly user-isolated under `BR-01`.)*

---

## 3. Cross-Service Data Access Strategy

| Pattern | Where Used | Architectural Rule |
|---|---|---|
| **1. Synchronous REST Query (Authoritative Read)** | `ai-cfo-service` → domain services; `analytics-service` → `expense-service`/`portfolio-service`; `news-service` → `portfolio-service` symbols | Always passes verified user JWT; protected by timeouts, circuit breakers, and explicit `UNAVAILABLE`/`STALE` contracts (`AC-13`). |
| **2. Event-Driven Read Projection (CQRS-Lite)** | `expense.transactions.changed.v1` & `portfolio.snapshot.updated.v1` → `analytics-service` | Keeps Overview Dashboard fast (`A-NFR-01` p95 < 2s) without cross-DB SQL joins. On cache miss or projection lag, `analytics-service` falls back cleanly to live REST calls and attaches `asOf` freshness timestamps (`DASH-08`). |
| **3. Asynchronous Multi-Service Saga (`IAM-06`)** | `identity.user.deletion-requested.v1` & `identity.user.export-requested.v1` → all 6 downstream data-owning services | Because user data spans 7 PostgreSQL databases (`DEC-05`), `identity-service` orchestrates an idempotent RabbitMQ fan-out saga and tracks per-service completion receipts (`datarights.service-*.completed.v1`) for auditable proof (`PAC-04`, `OQ-20`, `OQ-21`). |
| **4. Forbidden Anti-Pattern** | **Nowhere** | Cross-service SQL views, shared database schemas, direct `ai-cfo-service` JDBC reads against `expense_db`/`portfolio_db`, or storing unapproved live portfolio dumps in long-lived AI memory (`A-MEM-03`, `A-MEM-05`). |

---

## 4. Data Consistency Model

### 4.1 Strongly Consistent (Local ACID within One PostgreSQL DB)
- User registration + initial default profile creation (`identity-service`).
- Consent grant/revocation + encrypted token write/delete (`consent-service`).
- Manual transaction create/edit/delete, category updates, budget updates, and confirmed CSV/Excel import batch commit (`expense-service` — preview rows never commit until explicit confirmation `BR-07`).
- Conversation message append and explicit user approval/deletion of `FinancialMemory` (`ai-cfo-service`).

### 4.2 Eventually Consistent (Bounded & Explicitly Disclosed)
- **Dashboard overview projections (`analytics-service`):** Converges asynchronously within seconds of `expense.transactions.changed.v1` or `portfolio.snapshot.updated.v1`; every widget displays exact `retrievedAt`/`asOf` timestamp (`DASH-08`).
- **Centralized audit log (`consent-service`):** Converges durably via RabbitMQ `audit.event.v1` + transactional outbox (zero audit loss on transient restart).
- **Provider disconnect cleanup (`consent.revoked.v1`):** `consent-service` revokes access synchronously so **future provider calls stop immediately (`AC-07`)**; cached snapshot purging in `portfolio-service` and `analytics-service` completes asynchronously per `OQ-38`.
- **Account deletion & data export (`IAM-06`):** Async multi-service saga completing within a documented SLA (`OQ-20`, `OQ-21`); `identity-service` immediately revokes user login sessions so access terminates right away while downstream purge finishes.
- **External portfolio & news freshness:** Inherently eventually consistent relative to INDmoney/exchanges/news wires; every value carries explicit freshness/delay classification (`PORT-07`, `BR-04`, `NEWS-07`).

---

## 5. Financial Data Integrity, Currency, Time, and Retention Standards

1. **Monetary Precision (`A-DQ-02`):** Every monetary value across all services and JSON contracts uses fixed-precision decimal (`BigDecimal`, scale preserved, `HALF_UP` rounding for derived rates/percentages) — **never `float`/`double`**.
2. **Explicit Currency & Sourced FX (`DEC-12`, `BR-15`, `A-DQ-03`):** Every monetary record stores an explicit ISO-4217 code (`INR` default reporting currency). Cross-currency consolidation (e.g., Indian stocks in `INR` + US stocks in `USD`) is permitted **only** when accompanied by a sourced FX rate, provider name, and effective timestamp (`FxRateSnapshot`); until an FX source is selected (`OQ-12`), mixed-currency views display separate per-currency subtotals without fabricated conversion.
3. **Transaction Type Separation (`DEC-13`):** `expense-service` persists `income`, `expense`, `transfer`, `refund`, and `investment_contribution` distinctly. Exact inclusion/netting rules for `DASH-04` savings remain explicitly flagged to Product Owner confirmation (`OQ-26`).
4. **Time Representation (`BR-14`, `A-DQ-04`, `OQ-34`):** System/event/valuation/publication timestamps are stored as UTC `Instant` and rendered in the user's configured time zone (`IAM-04`). Transaction calendar dates are proposed as ISO `LocalDate` (`OQ-34` / `I-09`) to prevent UTC offsets from shifting expenses across month boundaries.
5. **Provenance & Batch Metadata (`A-DQ-01`, `A-DQ-05`, `A-DQ-06`):** External holdings retain original provider IDs alongside canonical IDs, plus `source`, `valuationTime`, `retrievedAt`, and `delayClass`. Imported transactions retain `importBatchId` and `source=CSV|EXCEL|MANUAL`.
6. **Unresolved Retention & Deletion Policies (Explicitly Not Guessed):** Exact retention durations for deleted transactions, raw provider payloads, portfolio snapshots, chat messages/tool outputs, audit logs, and encrypted backups remain **Pending Legal + Security confirmation** (`OQ-21`, `OQ-22`, `OQ-38`, `OQ-43`).

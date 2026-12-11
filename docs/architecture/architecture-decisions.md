# FinMind — Architecture Decision Records (ADRs)

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Date | 10 December 2026 |
| Cross-Reference | [Decision Register](../decisions/decision-register.md) (`DEC-01`–`DEC-15`) · [Open Questions](../requirements/open-questions.md) |

---

## ADR Summary Index

| ADR ID | Title | Status | Linked DEC / OQ |
|---|---|---|---|
| [ADR-001](#adr-001) | Physical Microservices Architecture from Day One (Superseding BRD Appendix A.1) | **Approved** | `DEC-01`, `OQ-01` |
| [ADR-002](#adr-002) | Finalized Eight-Service Decomposition and MVP Deferral of Notification Service | **Proposed** | `DEC-01`, `OQ-33`, `OQ-57` |
| [ADR-003](#adr-003) | Single Git Monorepo with Independently Buildable and Deployable Services | **Approved** | `DEC-02` |
| [ADR-004](#adr-004) | Synchronous REST and Justified Asynchronous RabbitMQ Communication | **Approved** | `DEC-03` |
| [ADR-005](#adr-005) | PostgreSQL Database-per-Service Ownership and Selective Redis Usage | **Approved** | `DEC-05`, `DEC-06` |
| [ADR-006](#adr-006) | Backend Technology Baseline (Java 21, Spring Boot 4.2.0, Spring AI 2.1.0, Spring Cloud 2026.0.0) | **Proposed** | `DEC-07`, `DEC-09`, `OQ-02` |
| [ADR-007](#adr-007) | Centralized Identity with Asymmetric JWT/JWKS Propagation and Downstream Verification | **Approved** *(10 Dec 2026)* | `OQ-03`, `OQ-17`–`19`, `OQ-23` |
| [ADR-008](#adr-008) | Isolated Consent Service, KMS Envelope Encryption for Provider Tokens and Async Audit Trail | **Approved** *(11 Dec 2026)* | `IAM-07`, `A-SEC-09`, `A-MCS-07` |
| [ADR-009](#adr-009) | AI CFO Orchestration via Spring AI and Platform-Managed Gemini Developer API (Paid Tier) | **Approved** *(Model selection Proposed)* | `DEC-09`, `DEC-11`, `OQ-13`, `OQ-14` |
| [ADR-010](#adr-010) | Deterministic Calculation Ownership and Zero-`userId` Read-Only AI Tool Guardrails | **Approved** | `BR-01`, `BR-02`, `BR-09`, `AI-16` |
| [ADR-011](#adr-011) | Anti-Corruption Adapter Boundaries and Release Gates for INDmoney MCP and Financial News | **Approved** | `DEC-10`, `DEC-14`, `DEC-15`, `OQ-06`, `OQ-08` |
| [ADR-012](#adr-012) | Financial Precision, INR Default Currency, Sourced FX and Five Transaction Types | **Approved** *(FX provider Proposed)* | `DEC-12`, `DEC-13`, `OQ-12`, `OQ-25`, `OQ-26` |
| [ADR-013](#adr-013) | Resilience, Fault Isolation and Graceful Degradation Standard | **Proposed** | `BR-16`, `MCP-05`, `AC-16` |
| [ADR-014](#adr-014) | Local Docker-First Development and Future AWS ECS Fargate Deployment Topology | **Approved** *(AWS specifics Proposed)* | `DEC-04`, `OQ-04`, `OQ-05` |

---

### <a id="adr-001"></a>ADR-001: Physical Microservices Architecture from Day One
- **Decision ID:** `ADR-001`
- **Status:** **Approved** *(Mandatory Product-Owner Direction — Explicitly Supersedes BRD Appendix A.1 & §7.1)*
- **Context:** BRD Appendix A.1 recommended starting with a modular monolith, while Product Owner direction mandates physical microservices from day one (`DEC-01`) to isolate high-risk external/AI domains from core manual finance workflows (`BR-16`) and establish clean service ownership early.
- **Considered Alternatives:**
  1. Modular monolith (single deployable Spring Boot JAR with package boundaries — BRD Appendix A.1).
  2. Hybrid (core monolith + separate `ai-cfo-service`).
  3. Physical microservices from day one aligned to domain boundaries.
- **Chosen Approach:** Adopt physical microservices from day one with independent builds, databases, and deployment boundaries.
- **Rationale:** Provides hard runtime fault isolation between core manual expenses (`expense-service`) and volatile external/AI workloads (`portfolio-service`, `news-service`, `ai-cfo-service`), enforces least-privilege secret isolation (e.g., KMS only in `consent-service`, `GEMINI_API_KEY` only in `ai-cfo-service`), and matches approved Product Owner direction.
- **Consequences:** Increases distributed-systems complexity (network hops, JWT propagation, distributed tracing, async multi-DB sagas for `IAM-06`, higher local/cloud resource footprint — `R-12`). Mitigated by strict DAG boundaries, standardized observability, and selective Docker Compose dev profiles.

---

### <a id="adr-002"></a>ADR-002: Finalized Eight-Service Decomposition and MVP Deferral of Notification Service
- **Decision ID:** `ADR-002`
- **Status:** **Proposed**
- **Context:** Nine candidate services were evaluated (`api-gateway`, `identity`, `user-profile-consent`, `expense`, `budget-analytics`, `portfolio`, `news`, `ai-cfo`, `notification`). Excessive fragmentation introduces circular calls and distributed onboarding transactions without business value.
- **Considered Alternatives:**
  1. 9 separate microservices (splitting Profile from Identity, Budgets from Expenses, and adding a standalone Notification Service).
  2. 8 focused microservices consolidating tightly coupled 1:1 entities and deferring Notification Service until multi-service notifications exist.
- **Chosen Approach:** Finalize **8 services**: `api-gateway`, `identity-service` (absorbing User Profile `IAM-04` and Data Rights orchestration), `consent-service` (Consent + KMS External Token Vault + Audit Store), `expense-service` (absorbing Budgets `EXP-09`), `analytics-service`, `portfolio-service`, `news-service`, and `ai-cfo-service`. Explicitly **defer `notification-service` to post-MVP (`M11`)**.
- **Rationale:**
  - `User` + `UserProfile` share an atomic 1:1 registration lifecycle (`Journey 9.1`).
  - `Budget` depends tightly on `Category` and `Transaction` inside `expense-service`; separating Budgets into `analytics-service` would create cross-DB category drift or circular calls.
  - Separating `consent-service` isolates KMS-encrypted external OAuth tokens and immutable compliance audit records from login credentials.
  - MVP requires only 2 auth emails (`IAM-01`, `IAM-05`); a standalone notification microservice is unwarranted until `M11` alerts/reports arrive.
- **Consequences:** Yields a strictly acyclic 4-layer dependency DAG with zero circular dependencies and clean 1:1 traceability to BRD Appendix A.2 and the RTM. Extracting `notification-service` later requires only adding a RabbitMQ consumer.

---

### <a id="adr-003"></a>ADR-003: Single Git Monorepo with Independently Buildable and Deployable Services
- **Decision ID:** `ADR-003`
- **Status:** **Approved**
- **Context:** Managing 8 microservices, a React SPA, shared wire primitives, and infrastructure configs across separate repositories slows cross-service contract evolution during SDD development.
- **Considered Alternatives:**
  1. Polyrepo (one Git repo per microservice + frontend + infra).
  2. Single Git monorepo with independent per-service build/deploy pipelines.
- **Chosen Approach:** Single Git monorepo (`frontend/`, `services/*`, `libs/`, `infra/`, `docs/`) where every service maintains an independent Maven build, Dockerfile, and path-filtered CI/CD pipeline (`DEC-02`).
- **Rationale:** Simplifies atomic architecture/spec updates, unified secret scanning, and local Docker Compose orchestration while preserving independent service deployment.
- **Consequences:** Requires strict governance prohibiting domain entities or repositories in `libs/` so the monorepo never degrades into a distributed monolith.

---

### <a id="adr-004"></a>ADR-004: Synchronous REST and Justified Asynchronous RabbitMQ Communication
- **Decision ID:** `ADR-004`
- **Status:** **Approved**
- **Context:** Microservices need both low-latency user reads/AI tool calls and durable decoupled propagation for audit logs, consent revocation, dashboard projection refreshes, background syncs, and multi-service account deletion/export (`IAM-06`).
- **Considered Alternatives:**
  1. Synchronous REST only (forces blocking fan-out on `IAM-06`, audit writes, and disconnects).
  2. Event-driven messaging for everything (unnecessary complexity and latency for simple queries).
  3. Apache Kafka (heavy operational/cost footprint unwarranted for MVP personal-finance volume).
  4. Synchronous REST + RabbitMQ strictly for justified asynchronous workflows.
- **Chosen Approach:** Synchronous REST for reads, CRUD, and AI tool calls; RabbitMQ (`finmind.events` topic exchange + per-consumer queues + TTL retry + DLQ + transactional outbox) strictly for the 6 justified asynchronous workflows documented in [communication-architecture.md](communication-architecture.md) (`DEC-03`).
- **Rationale:** Matches approved direction, avoids over-engineering with Kafka, keeps request/response paths simple, and gives durable buffering with DLQ observability where async is genuinely needed.
- **Consequences:** Adds RabbitMQ broker operations (local Docker container; Amazon MQ in AWS) and requires consumer idempotency tables and outbox relays on critical producers.

---

### <a id="adr-005"></a>ADR-005: PostgreSQL Database-per-Service Ownership and Selective Redis Usage
- **Decision ID:** `ADR-005`
- **Status:** **Approved**
- **Context:** Enforcing microservice independence requires eliminating shared-database coupling while supporting fast cached reads (`A-NFR-01`), rate limiting, and stale fallbacks.
- **Considered Alternatives:**
  1. Shared single PostgreSQL schema across all services.
  2. PostgreSQL database-per-service + Redis mandatory for every service.
  3. PostgreSQL database-per-service + Redis strictly where justified (`DEC-05`, `DEC-06`).
- **Chosen Approach:** Each of the 7 stateful microservices owns an exclusive PostgreSQL database and Flyway migration history (`api-gateway` has no DB). Redis is used only by `api-gateway`, `identity-service`, `analytics-service`, `portfolio-service`, `news-service`, and `ai-cfo-service` for explicitly justified ephemeral/cache/rate-limit needs (excluded from `expense-service` and `consent-service`).
- **Rationale:** Guarantees clean schema evolution, least-privilege DB credentials, and zero risk of cross-service SQL coupling or cache-coherency bugs on ledger/consent writes.
- **Consequences:** Cross-domain queries (`DASH-*`, `AI-06`) must use REST APIs or event-driven read projections; `IAM-06` export/deletion requires an asynchronous multi-service saga.

---

### <a id="adr-006"></a>ADR-006: Backend Technology Baseline (Java 21, Spring Boot 4.2.0, Spring AI 2.1.0, Spring Cloud 2026.0.0)
- **Decision ID:** `ADR-006`
- **Status:** **Proposed** *(Maven Central POMs & 5 M0 spikes verified; runtime Gateway/AMQP/PostgreSQL/Resilience4j-Boot4 checks pending Docker startup in Phase 2/M1)*
- **Context:** Need a mutually compatible, GA-supported Java 21 Spring stack covering Spring AI Google GenAI, MCP Client, Spring Cloud Gateway, Spring AMQP, Flyway, Springdoc OpenAPI, and Resilience4j (`OQ-02`).
- **Considered Alternatives:**
  1. **Spring Boot `4.2.0` + Spring AI `2.1.0` + Spring Cloud `2026.0.0` + Springdoc `3.2.1`** (latest GA line; native MCP SDK `2.2.0` + OAuth2/Streamable HTTP; Jackson 3).
  2. **Spring Boot `3.5.16` + Spring AI `1.1.8`** (older Boot 3 LTS line; relies more on community MCP security extensions).
- **Chosen Approach:** Propose **Spring Boot `4.2.0` + Spring AI `2.1.0` + Spring Cloud `2026.0.0` + Springdoc `3.2.1`** on **OpenJDK 21 LTS**, using programmatic Resilience4j `2.4.0` core modules (or `spring-cloud-circuitbreaker:5.1.0`) until `resilience4j-spring-boot4:2.4.0` (compiled against Boot `4.0.0`) is runtime-verified on Boot `4.2.0`. Retain Boot `3.5.16` + Spring AI `1.1.8` as documented fallback only if a blocking Boot `4.2.0` incompatibility appears during M1 scaffolding.
- **Rationale:** Maven Central verification (10 Dec 2026) confirmed exact `4.2.0` alignment across Spring AI `2.1.0`, Spring Cloud `2026.0.0`, Springdoc `3.2.1`, AMQP, Redis, Flyway, OAuth2 Resource Server, and OpenTelemetry starters, and all 5 M0 spikes passed on Boot `4.2.0`.
- **Consequences:** Team must standardize on Jackson 3 (`tools.jackson.*`) despite transitive Jackson 2 inside `com.google.genai:1.73.0`, follow the Spike 4 Spring Security `7.2` error-dispatch pattern, and confirm WebFlux vs WebMVC Gateway flavor before M1 scaffolding.

---

### <a id="adr-007"></a>ADR-007: Centralized Identity with Asymmetric JWT/JWKS Propagation and Downstream Verification
- **Decision ID:** `ADR-007`
- **Status:** **Approved** *(Product Owner M2 Security Decision Gate Sign-Off — 10 December 2026; resolves `OQ-03`, `OQ-17`, `OQ-18`, `OQ-19`, `OQ-23`)*
- **Context:** Under physical microservices (`DEC-01`), every backend service and AI tool call must enforce strict per-user authorization (`BR-01`, `AC-02`) while supporting immediate session revocation (`IAM-03`) and a future mobile app (`A-TECH-09`).
- **Considered Alternatives:**
  1. Shared sticky server-side HTTP session in Redis read by every microservice (couples all services to Spring Session internals; harder for mobile clients).
  2. Gateway-only authentication forwarding unsigned `X-User-Id` headers (violates zero-trust; single misconfiguration enables full cross-user IDOR).
  3. Central `identity-service` issuing short-lived asymmetric JWTs (`RS256` RSA-2048 with `kid` key rotation, 15 min TTL, `iss=https://api.finmind.app`, `aud=finmind-api`) + public JWKS (`/.well-known/jwks.json`) + rotating opaque 256-bit refresh tokens (14-day TTL, SHA-256 hashed in `identity_db`, family-wide replay revocation, `HttpOnly; SameSite=Strict; Path=/api/v1/auth` cookie with `Secure=true` in prod and Origin/Referer + `X-Requested-With` CSRF verification) + Redis `id:rev:<jti>` revocation denylist, with **independent JWT validation in `api-gateway` AND every downstream service**.
- **Chosen Approach:** Alternative 3 — approved 10 December 2026 with Argon2id (`19 MiB`, `2` iterations, `p=1`), 12–128 char password complexity, 5-failure/15-min lockout, 24h email verification / 1h password-reset tokens, verified-email requirement before login (`403 EMAIL_NOT_VERIFIED`), Google OIDC disabled by default in M2 (explicit linking only when enabled), and required `tosVersion` (`v1.0` default).
- **Rationale:** Decouples services from `identity_db`, prevents forged-header IDOR (proven in Spike 4), supports stateless horizontal scaling and future mobile clients, keeps access tokens strictly in React memory, and honors immediate revocation via short TTL + Redis `jti` check.
- **Consequences:** Requires key-rotation runbook for JWKS, Redis availability for immediate revocation checks and auth rate limiting (`10 req/min`), and production KMS/Secrets Manager key custody outside source control.

---

### <a id="adr-008"></a>ADR-008: Isolated Consent Service, KMS Envelope Encryption for Provider Tokens and Async Audit Trail
- **Decision ID:** `ADR-008`
- **Status:** **Approved** *(Product Owner M3 Security Decision Gate 1 Sign-Off — 11 December 2026; paired with `PF-04`/`DMD-016` Gate 2, `DMD-006`/`OQ-54` Gate 3, and gated `OQ-20`–`22`/`OQ-38` Gate 4)*
- **Context:** External financial provider OAuth tokens (`A-SEC-09`) and compliance audit logs (`A-MCS-07`) have stricter blast-radius and governance requirements than ordinary domain records.
- **Considered Alternatives:**
  1. Store provider OAuth tokens inside `portfolio-service` database alongside holdings.
  2. Isolate consent records, KMS envelope-encrypted OAuth tokens, and append-only redacted audit logs inside a dedicated `consent-service`.
- **Chosen Approach:** Alternative 2 — `consent-service` exclusively holds KMS IAM access for envelope encryption (AES-256-GCM DEK wrapped by KMS CMK), issues short-lived scoped access tokens on demand to `portfolio-service` only when active consent exists, performs RFC 7009 `/revoke`, and ingests `audit.event.v1` durably via RabbitMQ.
- **Rationale:** Minimizes blast radius if a portfolio/news/AI container is compromised, guarantees immediate enforcement of consent revocation (`BR-03`, `AC-07`), and centralizes tamper-evident redacted audit logs.
- **Consequences:** Adds one authenticated internal REST hop from `portfolio-service` to `consent-service` during provider refreshes (mitigated by short-lived token lifetime and circuit breakers).

---

### <a id="adr-009"></a>ADR-009: AI CFO Orchestration via Spring AI and Platform-Managed Gemini Developer API (Paid Tier)
- **Decision ID:** `ADR-009`
- **Status:** **Approved** *(Exact Gemini model ID & cost budgets Proposed pending live `GEMINI_API_KEY` test — `OQ-13`, `OQ-45`)*
- **Context:** FinMind requires Google Gemini through Spring AI (`DEC-09`) with a platform-managed server-side API key (`DEC-11`) while protecting sensitive user financial prompts (`R-16`).
- **Considered Alternatives:**
  1. Vertex AI starter (requires full GCP project/IAM/service-account stack not mandated by BRD).
  2. End-user bring-your-own Gemini key (poor UX, complex per-user secret custody; rejected by `DEC-11`).
  3. Spring AI `spring-ai-starter-model-google-genai` with platform-managed Gemini Developer API key on **Paid Tier** in production.
- **Chosen Approach:** Alternative 3, with configurable model ID (`A-ORC-04`), versioned prompts (`A-ORC-05`), and Redis-backed per-user daily message/token quotas (`OQ-45`).
- **Rationale:** Verified cleanly offline in Spike 1 without Vertex GCP overhead; Paid Tier contractually prevents Google from training models on user financial prompts; platform key simplifies user onboarding.
- **Consequences:** Platform bears Gemini API cost, making per-user rate limits, token telemetry (`A-OBS-03`), and cost alerts (`OQ-45`) mandatory before launch. Live model quality/latency remains blocked until `GEMINI_API_KEY` is provided.

---

### <a id="adr-010"></a>ADR-010: Deterministic Calculation Ownership and Zero-`userId` Read-Only AI Tool Guardrails
- **Decision ID:** `ADR-010`
- **Status:** **Approved**
- **Context:** Financial hallucinations, arithmetic errors (`R-04`), cross-user AI prompt spoofing (`R-05`), indirect prompt injection (`R-06`), and unauthorized trade execution/advice (`BR-02`, `BR-13`) are critical product risks.
- **Considered Alternatives:**
  1. Allow Gemini to compute financial ratios from raw transaction lists and pass `userId` as a tool parameter.
  2. Enforce deterministic backend calculations (`analytics-service`/`expense-service`), zero-`userId` read-only tool allowlists, turn caps, `<untrusted_data>` wrapping, and post-generation output policy validation.
- **Chosen Approach:** Alternative 2 (patterns validated in Spikes 4, 5, and 6).
- **Rationale:** Structurally eliminates cross-user spoofing via LLM parameters, guarantees exact `BigDecimal` math (`BR-09`, `AC-17`), prevents write/trade/consent actions (`AC-08`, `A-SEC-23`), and provides defense-in-depth against indirect prompt injection.
- **Consequences:** Requires maintaining explicit tool schemas and automated AI evaluation suites (`OQ-44`) plus legal sign-off on the non-advice boundary (`OQ-46`).

---

### <a id="adr-011"></a>ADR-011: Anti-Corruption Adapter Boundaries and Release Gates for INDmoney MCP and Financial News
- **Decision ID:** `ADR-011`
- **Status:** **Approved**
- **Context:** Neither INDmoney MCP (`DEC-14`, `OQ-06` commercial ToS & `/register` policy) nor a Financial News provider (`DEC-15`, `OQ-08` live India recall & commercial display licensing) has passed full production validation.
- **Considered Alternatives:**
  1. Hard-code INDmoney MCP and Marketaux payloads across services and UI now.
  2. Isolate both behind strict `PortfolioProviderAdapter` (`portfolio-service`) and `NewsProviderAdapter` (`news-service`) boundaries with canonical domain models and explicit release gates.
- **Chosen Approach:** Alternative 2 — canonical internal models, explicit `insights:write` scope stripping, permanent rejection of unofficial Playwright scrapers, metadata-only news storage (`A-NMC-02`), and graceful disconnected/unavailable states (`AC-13`).
- **Rationale:** Allows Phase 1–2 design and core expense/platform build (`M1`–`M5`) to proceed cleanly without vendor lock-in or unverified legal exposure.
- **Consequences:** `M6` (Portfolio) and `M8` (News) remain gated on `DEC-14` and `DEC-15` live evidence; fallback provider adapters can be substituted without impacting downstream services.

---

### <a id="adr-012"></a>ADR-012: Financial Precision, INR Default Currency, Sourced FX and Five Transaction Types
- **Decision ID:** `ADR-012`
- **Status:** **Approved** *(FX provider selection & exact savings inclusion math Proposed — `OQ-12`, `OQ-26`, `OQ-34`)*
- **Context:** Mixed India (`INR`) and US (`USD`) holdings/transactions and ambiguous transfer/SIP categorization risk distorting cash flow, savings, and net worth (`BR-15`, `R-13`, `R-21`).
- **Considered Alternatives:**
  1. Binary `double` amounts with implicit currency and only `income`/`expense` types.
  2. Fixed-precision `BigDecimal` + explicit ISO-4217 currency (`INR` default) + sourced FX metadata (`FxRateSnapshot`) + five separate transaction types (`income`, `expense`, `transfer`, `refund`, `investment_contribution`).
- **Chosen Approach:** Alternative 2 (`DEC-12`, `DEC-13`), proposing ISO `LocalDate` for transaction calendar dates and UTC `Instant` for system/provider timestamps (`OQ-34`).
- **Rationale:** Prevents floating-point rounding drift (`A-DQ-02`), satisfies `BR-15` provenance, and prevents self-transfers/SIPs from inflating spending.
- **Consequences:** Until an FX provider is chosen (`OQ-12`), mixed-currency views must render separate per-currency totals without fabricated conversion. Exact `DASH-04` savings formula requires PO confirmation (`OQ-26`).

---

### <a id="adr-013"></a>ADR-013: Resilience, Fault Isolation and Graceful Degradation Standard
- **Decision ID:** `ADR-013`
- **Status:** **Proposed**
- **Context:** External providers (INDmoney, News, Gemini, FX) will experience latency spikes, `429` throttling, malformed responses, and outages; manual expense functionality must remain unaffected (`BR-16`, `AC-16`).
- **Considered Alternatives:**
  1. Rely on default HTTP client timeouts without circuit breakers or stale caching.
  2. Mandate per-call timeouts, bounded idempotent retries, Resilience4j circuit breakers, payload size/schema caps, explicit stale/partial envelopes, and zero external dependencies in `expense-service`.
- **Chosen Approach:** Alternative 2 (validated live against WireMock in Spike 6).
- **Rationale:** Prevents thread-pool exhaustion and cascading outages across microservices while keeping every degraded state transparent to users and the AI CFO (`A-ERR-01`–`11`).
- **Consequences:** Requires consistent partial/stale UI states (`A-UX-02`) and tuning exact production timeout/SLO numbers prior to `M10` (`OQ-05`, `OQ-35`).

---

### <a id="adr-014"></a>ADR-014: Local Docker-First Development and Future AWS ECS Fargate Deployment Topology
- **Decision ID:** `ADR-014`
- **Status:** **Approved** *(AWS region, sizing & budget Proposed — `OQ-04`, `OQ-05`)*
- **Context:** Need a reproducible zero-cost local development environment for 8 microservices plus a clean, secure, cost-aware AWS production target (`DEC-04`, BRD Appendix A).
- **Considered Alternatives:**
  1. Self-managed Kubernetes (EKS) from day one (excessive control-plane ops complexity and cost for initial launch).
  2. EC2 manually managed VMs (high patching and scaling overhead).
  3. Local Docker Compose (with selective service profiles) + AWS ECS Fargate, ALB, RDS PostgreSQL, ElastiCache Redis, Amazon MQ (RabbitMQ), Secrets Manager, KMS, CloudWatch, ECR, and GitHub Actions CI/CD.
- **Chosen Approach:** Alternative 3 (`DEC-04`, detailed in [deployment-architecture.md](deployment-architecture.md)).
- **Rationale:** Minimizes infrastructure operations while delivering container-level network/IAM/secret isolation per microservice and cost-aware RDS logical-database tiering that can split physically later without code changes.
- **Consequences:** Local developers require Docker Desktop running; AWS region/Indian data residency (`OQ-04`) and monthly cloud budget must be approved before staging/prod provisioning.

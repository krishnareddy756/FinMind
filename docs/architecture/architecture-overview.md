# FinMind — Architecture Overview and Technical Compatibility

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Status | **Proposed — Pending Product-Owner Architecture Review** |
| Date | 10 December 2026 |
| Architectural Style | **Physical Microservices from Day One** (`DEC-01` — explicitly supersedes BRD Appendix A.1 modular monolith) |

---

## 1. Architectural Vision and Key Principles

FinMind is architected as a **single Git monorepo** (`DEC-02`) containing a responsive React/TypeScript web frontend and **eight independently buildable and deployable Spring Boot microservices** (`DEC-01`), each owning its own PostgreSQL database (`DEC-05`), communicating synchronously via **REST** and asynchronously via **RabbitMQ** strictly where justified (`DEC-03`).

### Architectural Deviation Notice (BRD Governance)
- **Superseded BRD Recommendation:** BRD Appendix A.1 recommended starting with a modular monolith, and BRD §7.1 placed AI orchestration inside one Spring Boot application.
- **Approved Product-Owner Direction (`DEC-01` / `ADR-001`):** Physical microservices from day one is an **approved mandatory decision**. All M0 spike evidence, service boundaries, data ownership rules, security controls, and deployment plans are engineered natively for distributed microservices.

---

## 2. Container-Level Architecture Diagram

```mermaid
flowchart TB
    subgraph Browser["Client Tier"]
        SPA["FinMind Web App<br/>React + Vite + TypeScript<br/>(Served via CDN/Nginx)"]
    end

    subgraph Edge["Edge & Gateway Tier"]
        GW["api-gateway<br/>Spring Cloud Gateway<br/>(Routing · CORS · Redis Rate Limit<br/>JWT Edge Check · Header Stripping)"]
    end

    subgraph Services["Backend Microservices Tier (Java 21 · Spring Boot 4.2 · Independently Deployable)"]
        ID["identity-service<br/>(Auth · Google OIDC · JWT/JWKS<br/>Profile · Data Rights Orch.)"]
        CON["consent-service<br/>(Consents · External Connections<br/>KMS Token Vault · Immutable Audit)"]
        EXP["expense-service<br/>(Transactions 5-type · Categories<br/>Budgets · CSV/Excel Import)"]
        ANA["analytics-service<br/>(Overview Dashboard Projections<br/>Deterministic Calcs · FX Boundary)"]
        PORT["portfolio-service<br/>(Read-Only PortfolioProviderAdapter<br/>INDmoney MCP [Gated] · Snapshots)"]
        NEWS["news-service<br/>(NewsProviderAdapter [Gated]<br/>Watchlist · Bookmarks · Matching)"]
        AI["ai-cfo-service<br/>(Spring AI · Gemini · Read-Only Tools<br/>Conversations · Approved Memory)"]
    end

    subgraph Data["Data, Messaging & Cache Tier (Strict DB-per-Service — DEC-05)"]
        PG_ID[("PostgreSQL<br/>identity_db")]
        PG_CON[("PostgreSQL<br/>consent_audit_db")]
        PG_EXP[("PostgreSQL<br/>expense_db")]
        PG_ANA[("PostgreSQL<br/>analytics_db")]
        PG_PORT[("PostgreSQL<br/>portfolio_db")]
        PG_NEWS[("PostgreSQL<br/>news_db")]
        PG_AI[("PostgreSQL<br/>ai_cfo_db")]
        REDIS[("Redis (Selective — DEC-06)<br/>Rate Limits · Revocation · Stale Caches")]
        RMQ[["RabbitMQ<br/>Topic Exchange + Per-Service Queues + DLQ<br/>(Justified Async Flows Only)"]]
    end

    subgraph PlatformOps["Cross-Cutting Security & Observability"]
        KMS["KMS & Secrets Manager<br/>(OAuth Token Envelope Key · GEMINI_API_KEY)"]
        OBS["Observability Stack<br/>(Micrometer + OpenTelemetry<br/>Structured Redacted Logs · Traces · Metrics)"]
    end

    subgraph External["External Providers"]
        EXT_G["Google OIDC"]
        EXT_GEM["Google Gemini API<br/>(Server Key · Paid Tier)"]
        EXT_IND["INDmoney MCP<br/>[GATED — DEC-14]"]
        EXT_NEWS["News Provider<br/>[GATED — DEC-15]"]
        EXT_FX["FX Provider<br/>[PENDING — OQ-12]"]
    end

    SPA ==>|"HTTPS REST (JSON + JWT)"| GW

    GW -->|"REST"| ID
    GW -->|"REST"| CON
    GW -->|"REST"| EXP
    GW -->|"REST"| ANA
    GW -->|"REST"| PORT
    GW -->|"REST"| NEWS
    GW -->|"REST"| AI

    GW --- REDIS
    ID --- PG_ID
    ID --- REDIS
    CON --- PG_CON
    CON --- KMS
    EXP --- PG_EXP
    ANA --- PG_ANA
    ANA --- REDIS
    PORT --- PG_PORT
    PORT --- REDIS
    NEWS --- PG_NEWS
    NEWS --- REDIS
    AI --- PG_AI
    AI --- REDIS
    AI --- KMS

    ID -.->|"AMQP Events"| RMQ
    CON -.->|"AMQP Events / Audit Consumer"| RMQ
    EXP -.->|"AMQP Events"| RMQ
    PORT -.->|"AMQP Events"| RMQ
    ANA -.->|"AMQP Consumers"| RMQ
    NEWS -.->|"AMQP Audit / Deletion"| RMQ
    AI -.->|"AMQP Audit / Deletion"| RMQ

    ID ==>|"OIDC"| EXT_G
    AI ==>|"Spring AI HTTPS"| EXT_GEM
    PORT -.->|"MCP Streamable HTTP"| EXT_IND
    NEWS -.->|"REST/MCP Adapter"| EXT_NEWS
    ANA -.->|"REST FX"| EXT_FX

    Services -.->|"OTLP / Redacted Logs"| OBS
    Edge -.->|"OTLP / Redacted Logs"| OBS
```

**Legend:** `==>` Browser-facing or external provider HTTPS · `-->` Synchronous internal REST · `-.->` Asynchronous RabbitMQ AMQP, telemetry, or gated external boundary · `---` Service-owned data/cache/secret binding.

---

## 3. Technical Stack and Verified Dependency Compatibility (§6)

Compatibility was verified directly against **Maven Central (`repo1.maven.org`) POMs** on **10 December 2026** and cross-checked with M0 spike builds — not assumed from Spike 1 alone.

### 3.1 Proposed Technology Baseline (Spring Boot `4.2.0` Track)

| Layer / Component | Proposed Artifact / Technology | Verified GA Version (10 Dec 2026) | Target Boot Version in Upstream POM | Verification Status |
|---|---|---|---|---|
| **JDK Runtime** | Eclipse Adoptium OpenJDK | `21.0.12 LTS` | Java `21+` | **Verified locally** (all 5 M0 spikes) |
| **Core Backend Framework** | `spring-boot-starter-parent` (Spring Framework `7.1.0`, Spring Security `7.2.0`, Hibernate `7.4.15.Final`, Jackson 3 `3.1.8`) | **`4.2.0`** | `4.2.0` | **Verified in M0** (Spikes 1, 2, 4, 5, 6) |
| **AI & LLM Framework** | `spring-ai-bom` (`spring-ai-starter-model-google-genai`, `com.google.genai:1.73.0`) | **`2.1.0`** | **`4.2.0`** *(exact match)* | **Verified offline in M0**; live Gemini call blocked on `GEMINI_API_KEY` |
| **MCP Client SDK** | `spring-ai-starter-mcp-client` (`io.modelcontextprotocol.sdk:mcp-core:2.2.0`) | **`2.1.0`** | **`4.2.0`** *(exact match)* | **Verified offline in M0**; live INDmoney OAuth gated (`DEC-14`) |
| **API Gateway** | `spring-cloud-dependencies` (`spring-cloud-gateway:5.1.0`, `spring-cloud-circuitbreaker:5.1.0`) | **`2026.0.0`** | **`4.2.0`** *(exact match)* | **POM verified on Maven Central**; runtime gateway routing/Redis rate-limiter test **not yet executed** |
| **Messaging (RabbitMQ)** | `spring-boot-starter-amqp` | **`4.2.0`** | `4.2.0` | **Published GA verified**; live RabbitMQ container test **not yet executed** (Docker stopped) |
| **Persistence & Migrations** | `spring-boot-starter-data-jpa`, `spring-boot-starter-flyway`, `postgresql`, `spring-boot-testcontainers` | **`4.2.0`** | `4.2.0` | **JPA verified on H2-PostgreSQL**; live PostgreSQL + Flyway + Testcontainers **not yet executed** (Docker stopped) |
| **Cache / Rate Limit** | `spring-boot-starter-data-redis` | **`4.2.0`** | `4.2.0` | **Published GA verified**; live Redis test **not yet executed** |
| **OAuth2 / JWT Security** | `spring-boot-starter-oauth2-resource-server`, `spring-boot-starter-oauth2-client` (`spring-security:7.2.0`) | **`4.2.0`** | `4.2.0` | **OAuth2 client & Security 7.2 verified in M0**; JWKS Resource Server runtime test scheduled for Phase 2/M1 |
| **OpenAPI Docs** | `org.springdoc:springdoc-openapi-starter-webmvc-ui` | **`3.2.1`** | **`4.2.0`** *(exact match)* | **POM verified on Maven Central**; runtime UI generation **not yet executed** |
| **Resilience** | `io.github.resilience4j` (`resilience4j-circuitbreaker`, `retry`, `timelimiter`) OR `resilience4j-spring-boot4` | **`2.4.0`** *(core `2.3.0` tested in Spike 6)* | `resilience4j-spring-boot4:2.4.0` targets Boot **`4.0.0`** | **Core Java Resilience4j verified on Boot `4.2.0`**; Boot `4.2.0` auto-config compatibility of `resilience4j-spring-boot4:2.4.0` is **UNVERIFIED** (see §3.2) |
| **Observability** | `spring-boot-starter-opentelemetry` + Micrometer `1.18.0` | **`4.2.0`** | `4.2.0` | **Published GA verified**; OTLP exporter trace test **not yet executed** |
| **Frontend** | React + Vite + TypeScript + Tailwind CSS + shadcn/ui + TanStack Query + Recharts | Node `v22.11.0` verified locally; exact npm versions pinned in Phase 2/M1 | N/A | Proposed baseline (`DEC-08`) |

### 3.2 Explicitly Recorded Unresolved Dependency Choices and Risks (No Guessing)

1. **`resilience4j-spring-boot4:2.4.0` vs Boot `4.2.0` auto-config:** Its POM compiles against `spring-boot-autoconfigure:4.0.0`. Before adopting annotations (`@CircuitBreaker`), Phase 2/M1 must verify auto-config compatibility on Boot `4.2.0` — OR use programmatic Resilience4j core `2.4.0` beans (already proven on Boot `4.2.0` in Spike 6) or `spring-cloud-circuitbreaker:5.1.0` (built directly for Boot `4.2.0`).
2. **Spring Cloud Gateway flavor (WebMVC vs Reactive WebFlux):** `spring-cloud-gateway:5.1.0` offers both Servlet (`spring-cloud-starter-gateway-server-webmvc`) and Reactive (`spring-cloud-starter-gateway-server-webflux`). Reactive WebFlux provides built-in `RequestRateLimiter` with Redis out of the box, whereas WebMVC aligns with Java 21 virtual threads. Final choice is recorded as **Proposed (`ADR-006`)** to confirm before gateway implementation.
3. **Dual Jackson major versions (`tools.jackson` v3 vs `com.fasterxml.jackson` v2):** Spring Boot `4.2.0` uses Jackson 3 (`tools.jackson.core:3.1.8`), while `com.google.genai:1.73.0` transitively brings Jackson 2 (`2.21.8`). All FinMind DTOs and RabbitMQ serializers must standardize strictly on **Jackson 3** annotations (`tools.jackson.*`) to prevent silent annotation mismatches.
4. **Spring Boot `3.5.16` + Spring AI `1.1.8` fallback track:** Retained as a documented fallback (`ADR-006`) only if a blocking Boot `4.2.0` incompatibility surfaces during M1 scaffolding (e.g., Spring Cloud Gateway or Testcontainers).
5. **Unverified container runtimes:** PostgreSQL, Flyway, Redis, and RabbitMQ runtime integration requires starting local Docker Desktop in M1 before finalizing POM dependency lockfiles.

---

## 4. Monorepo Conceptual Organization (`DEC-02`)

*(Conceptual structure only — no scaffolding, POMs, or Dockerfiles created in Phase 1.)*

```text
FinMind/
├── docs/                  # BRD, requirements, decisions, M0 validation, architecture & future Phase 2 specs
├── frontend/              # React + Vite + TypeScript SPA (independent npm build & Dockerfile)
├── services/              # Independently buildable/deployable Spring Boot microservices
│   ├── api-gateway/
│   ├── identity-service/
│   ├── consent-service/
│   ├── expense-service/
│   ├── analytics-service/
│   ├── portfolio-service/
│   ├── news-service/
│   └── ai-cfo-service/
├── libs/                  # Minimal non-domain shared modules (ONLY error envelopes, correlation/JWT helpers, money/time types — ZERO domain entities or shared DB repositories)
├── infra/                 # Local Docker Compose definitions & future AWS IaC (ECS/RDS/MQ/KMS)
└── spikes/                # Archived M0 validation spikes (isolated from production build)
```

> [!IMPORTANT]
> **`libs/` strict anti-monolith rule:** Shared libraries must NEVER contain JPA entities, repositories, domain business rules, or cross-service service clients that couple deployment lifecycles. Only wire-format primitives (error envelope, correlation-ID filter, money/ISO-currency value object, redacted logging converter) belong in `libs/`.

---

## 5. Architecture Quality Attributes and Trade-Offs

| Quality Attribute | Architectural Approach | Explicit Trade-Off / Risk |
|---|---|---|
| **Scalability** | Stateless REST API tiers (`A-NFR-03`), independent horizontal scaling per microservice (e.g., scale `ai-cfo-service` or `expense-service` independently), pagination & bounded queries, Redis rate limiting. | Higher baseline memory/CPU overhead running 8 JVMs compared to a modular monolith (`R-12`). |
| **Availability & Fault Isolation** | Zero runtime dependency of `expense-service` on `portfolio-service`, `news-service`, or `ai-cfo-service` (`BR-16`, `AC-16`). Circuit breakers, bounded timeouts, stale cache fallbacks (`Spike 6`), and async RabbitMQ buffering. | Distributed failure modes (network hops, partial responses) require explicit `partial=true` UI states (`A-UX-02`). |
| **Data Consistency** | Strong ACID consistency inside each service's own PostgreSQL DB (`DEC-05`); bounded eventual consistency across services via RabbitMQ (`analytics-service` projections, audit trail, `IAM-06` deletion/export). | No distributed 2PC transactions across services; cross-service workflows rely on idempotent sagas/outbox patterns. |
| **Security & Isolation** | Zero-trust downstream JWT/JWKS validation, repository-level `userId` scoping (`BR-01`), isolated KMS OAuth token vault in `consent-service`, server-side `GEMINI_API_KEY`, zero-`userId` AI tools, `<untrusted_data>` wrapping, output policy guard. | Every service must maintain synchronized security filter configs & JWKS caching; Spring Security `7.2` error-dispatch pitfall (Spike 4) must be standardized. |
| **Maintainability & Independent Deployment** | Strict DB-per-service ownership, acyclic DAG dependencies, versioned REST/event contracts, path-filtered CI builds per service. | Contract changes between services require backward-compatible versioning and contract tests. |
| **Observability** | W3C Trace Context (`traceparent`) + `X-Correlation-Id` propagated across Gateway, REST, and RabbitMQ; OpenTelemetry + Micrometer metrics (including Gemini token/cost & MCP health metrics `A-OBS-03/04`); strict log/trace PII & secret redaction (`A-OBS-06`). | Distributed tracing infrastructure is mandatory from M1 (not optional) to debug cross-service requests. |
| **Cost Awareness** | Local Docker-first development (`DEC-04`); selective Redis only where justified (`DEC-06`); consolidated logical DBs on shared RDS instance in dev/early MVP (`deployment-architecture.md`); platform Gemini token budgets & per-user caps (`DEC-11`, `OQ-45`). | Running 8 ECS Fargate tasks + RDS + MQ + ElastiCache incurs higher cloud baseline cost than a single container; right-sizing & right-tiered AWS topology documented in [deployment-architecture.md](deployment-architecture.md). |

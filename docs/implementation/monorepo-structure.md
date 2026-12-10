# FinMind — Monorepo Structure & Build Governance Specification

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(Blueprint only — zero directories/POMs scaffolded yet)* |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [DEC-02](../decisions/decision-register.md#dec-02), [ADR-002](../architecture/architecture-decisions.md#adr-002), [ADR-003](../architecture/architecture-decisions.md#adr-003) |

---

## 1. Target Monorepo Directory Structure

```text
FinMind/
├── .github/
│   └── workflows/                      # Path-filtered CI/CD pipelines (per-service + frontend + contracts + security)
├── contracts/                          # AUTHORITATIVE machine-readable contracts (Created in Phase 3)
│   ├── openapi/                        # 9 OpenAPI 3.1.0 YAML specs (common + 7 public + 1 internal)
│   └── events/                         # 12 JSON Schema Draft 2020-12 event schemas
├── docs/                               # Authoritative SDD specifications (Phases 0–4)
│   ├── requirements/                   # Phase 0 BRD analysis, RTM, open questions
│   ├── decisions/                      # Project decision register (DEC-01..15)
│   ├── validation/                     # M0 spike reports & final report
│   ├── architecture/                   # Phase 1 system architecture & ADRs (ADR-001..014)
│   ├── data-models/                    # Phase 2 DB data models & DMDs (DMD-001..016)
│   ├── api-contracts/                  # Phase 3 API, AI tool & RabbitMQ contract specs
│   └── implementation/                 # Phase 4 engineering blueprint (this folder)
├── libs/                               # Strictly non-domain shared Java modules (4 narrow modules ONLY)
│   ├── finmind-common-finance/         # Money, CurrencyCode, LocalDate/UTC helpers, BigDecimal rounding
│   ├── finmind-common-web/             # RFC 9457 ProblemDetail, GlobalExceptionHandler base, X-Correlation-Id filter, CursorPage
│   ├── finmind-common-security/        # JWT/JWKS claim extractor, CurrentUserContext, secret-redacting Logback converter
│   └── finmind-common-messaging/       # EventEnvelope v1 record, OutboxEvent base contract, JSON Schema validator helper
├── services/                           # 8 independently buildable & deployable Spring Boot microservices
│   ├── api-gateway/                    # Port 8080 · Spring Cloud Gateway + Redis rate-limit + JWKS edge check
│   ├── identity-service/               # Port 8081 · identity_db + Flyway + Redis
│   ├── consent-service/                # Port 8082 · consent_audit_db + Flyway + KMS (NO Redis)
│   ├── expense-service/                # Port 8083 · expense_db + Flyway (NO Redis, ZERO external egress)
│   ├── analytics-service/              # Port 8084 · analytics_db + Flyway + Redis
│   ├── portfolio-service/              # Port 8085 · portfolio_db + Flyway + Redis + Gated INDmoney MCP Adapter
│   ├── news-service/                   # Port 8086 · news_db + Flyway + Redis + Gated News Adapter
│   └── ai-cfo-service/                 # Port 8087 · ai_cfo_db + Flyway + Redis + Spring AI Gemini
├── frontend/                           # React 19 + Vite 8 + TypeScript responsive web SPA (Port 5173 dev)
│   ├── src/
│   ├── e2e/                            # Playwright end-to-end & accessibility test suites
│   └── package.json
├── infra/                              # Local Docker & future AWS IaC
│   ├── docker/
│   │   ├── docker-compose.yml          # Full & profiled local stack (infra, core, full, observability)
│   │   ├── postgres/init/              # 01-init-databases-and-roles.sql (7 isolated DBs + 7 least-privilege roles)
│   │   ├── rabbitmq/                   # definitions.json / rabbitmq.conf for local broker bootstrapping
│   │   └── .env.example                # Template ONLY (zero real secrets; .env.local is git-ignored)
│   └── aws/                            # Future Terraform / CDK modules (ECS Fargate, ALB, RDS, MQ, KMS, ECR) — M10
├── scripts/                            # Developer productivity & contract validation scripts
│   ├── validate-contracts.py           # Runs OpenAPI 3.1 + JSON Schema Draft 2020-12 checks in CI & locally
│   └── dev-up.ps1 / dev-up.sh          # Convenience wrapper for Docker Compose profiles
├── spikes/                             # Archived M0 validation spikes (EXCLUDED from root Maven reactor!)
├── pom.xml                             # Root Maven Parent & BOM aggregator (libs/* + services/* ONLY)
└── .gitignore                          # Blocks .env*, secrets, keys, target/, node_modules/
```

---

## 2. Maven Parent, Module Strategy & Independent Service Builds

1. **Root Aggregator & BOM (`pom.xml`):**
   - Inherits `org.springframework.boot:spring-boot-starter-parent:4.2.0` and imports `spring-ai-bom:2.1.0`, `spring-cloud-dependencies:2026.0.0`, and pinned plugin/library versions in `<dependencyManagement>`.
   - Declares `<modules>` for `libs/*` (4) and `services/*` (8). **`spikes/` is permanently excluded from the production reactor.**
2. **Independent Service Builds & Deployability (`DEC-01`, `DEC-02`):**
   - Every service under `services/<svc>/` owns its own `pom.xml`, `Dockerfile` (multi-stage Eclipse Temurin 21 JRE Alpine/Distroless runtime), `src/main/resources/db/migration/` (Flyway), and `application*.yml`.
   - Any single service can be built and tested in isolation without compiling sibling services:
     - `mvn -pl services/expense-service -am test` (builds only `expense-service` + the specific `libs/*` it declares).
   - **Prohibited Dependency Rule (Enforced by Maven Enforcer + ArchUnit):** **NO service under `services/` may ever declare a Maven dependency on another service under `services/`.** Inter-service communication is strictly runtime REST (`/internal/v1/`) or RabbitMQ (`finmind.events`).

---

## 3. Shared Library Governance (`libs/` Strict Anti-Monolith Rules)

To prevent the monorepo from degrading into a distributed monolith (`ADR-003`), shared libraries obey four strict rules:

| Module | Allowed Contents | Strictly Prohibited Contents |
|---|---|---|
| `finmind-common-finance` | `Money` value record (`BigDecimal` + ISO `Currency`), decimal string validator annotations, `PeriodYm`, `DataAvailabilityStatus`, `FreshnessMetadata`, `FxConversionMetadata`, `CalculationDisclosure` wire DTOs. | Domain business rules (`OQ-26` savings formulas), JPA `@Entity`, SQL, or service-specific models. |
| `finmind-common-web` | RFC 9457 `ProblemDetail` builder, base `@RestControllerAdvice` (Spring Security 7 `DispatcherType.ERROR`-safe), `X-Correlation-Id` servlet filter, `CursorPage<T>` / `OffsetPage<T>`, `Idempotency-Key` header utilities. | Domain controllers, business exceptions tied to one service, or HTTP clients calling sibling services. |
| `finmind-common-security` | `JwtUserContext` extracting `sub` (`UUID`) & `email_verified` from verified Spring Security `Jwt`, anti-spoofing assertion utilities, Logback `SecretRedactingConverter` (`AC-15`, `A-OBS-06`). | Password hashing (`identity-service` only), KMS encryption (`consent-service` only), or Spring Security `SecurityFilterChain` beans that hide per-service authorization rules. |
| `finmind-common-messaging` | `EventEnvelope<T>` record, `OutboxEventEntity` abstract `@MappedSuperclass` (optional) or JDBC helper, JSON Schema Draft 2020-12 payload validator, AMQP correlation/causation header interceptor. | Domain event payload DTOs owned by other services (consumers deserialize strictly what they consume against `contracts/events/*.schema.json`). |

---

## 4. Standard Package Structure Within Each Spring Boot Microservice

Every domain service uses clean, predictable, shallow layered packages under `com.finmind.<service>`:

```text
services/<service-name>/
├── Dockerfile
├── pom.xml
└── src/
    ├── main/
    │   ├── java/com/finmind/<service>/
    │   │   ├── <Service>Application.java
    │   │   ├── api/                        # REST controllers (/api/v1 & /internal/v1), request/response records, mappers
    │   │   ├── application/                # @Service transactional use-case orchestrators & domain event handlers
    │   │   ├── domain/                     # Entities, aggregates, value objects, domain invariants, repository interfaces
    │   │   ├── infrastructure/
    │   │   │   ├── persistence/            # Spring Data JPA repositories, outbox/processed_events repositories
    │   │   │   ├── client/                 # Typed RestClient adapters to downstream services / external providers
    │   │   │   ├── messaging/              # RabbitMQ config, outbox relay scheduler, @RabbitListener consumers
    │   │   │   ├── cache/                  # Redis cache/lock/quota adapters (ONLY on the 6 Redis-enabled services)
    │   │   │   └── security/               # Service-specific SecurityFilterChain, JWKS config, internal auth checks
    │   │   └── config/                     # Resilience4j, Jackson 3, OpenAPI, OpenTelemetry beans
    │   └── resources/
    │       ├── application.yml             # Safe non-secret defaults & Spring profiles
    │       ├── application-local.yml       # Local Docker Compose hostnames (postgres, redis, rabbitmq, mailpit)
    │       ├── application-test.yml        # Testcontainers overrides
    │       └── db/migration/               # Service-exclusive Flyway SQL migrations (V1__, V2__, ...)
    └── test/
        └── java/com/finmind/<service>/
            ├── unit/                       # Pure domain & calculation unit tests
            ├── repository/                 # @DataJpaTest + Testcontainers PostgreSQL
            ├── api/                        # @WebMvcTest / MockMvc + Spring Security 7 IDOR & error-dispatch tests
            ├── integration/                # Full @SpringBootTest + Testcontainers (PostgreSQL + RabbitMQ + WireMock)
            └── architecture/               # ArchUnit layer, read-only tool & zero-cross-service boundary tests (T-ARCH)
```

---

## 5. Configuration, Environment & Secret Management Conventions

1. **Spring Profiles:** `local` (Docker Compose), `test` (Testcontainers), `staging` (AWS ECS), `prod` (AWS ECS). Zero credentials in `application*.yml` — every secret uses `${ENV_VAR}` placeholders with fail-fast startup validation (`@ConfigurationProperties` + `@Validated`).
2. **Per-Service Secret Isolation (`A-SEC-06`, `A-SEC-08`, `AC-15`):**
   - Local dev: `.env.local` (git-ignored) supplies per-service env vars; Docker Compose passes ONLY each service's own variables into its container (e.g., `expense-service` container never receives `GEMINI_API_KEY` or `IDENTITY_DB_PASSWORD`).
   - AWS Staging/Prod: AWS Secrets Manager secrets injected into each ECS Task Definition via per-service least-privilege IAM Task Execution Roles.
3. **Naming Conventions:**
   - Maven artifact IDs & service directories: `kebab-case` (`expense-service`, `ai-cfo-service`).
   - Java packages: lowercase (`com.finmind.expense`, `com.finmind.aicfo`).
   - Environment variables: `UPPER_SNAKE_CASE` prefixed by domain (`EXPENSE_DB_URL`, `CONSENT_KMS_KEY_ID`, `AI_GEMINI_API_KEY`).
   - Docker Compose service DNS names = microservice names (`http://expense-service:8083`).

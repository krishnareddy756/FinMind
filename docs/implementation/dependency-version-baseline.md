# FinMind — Verified Dependency and Version Baseline

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint |
| Verification Date | 10 December 2026 |
| Evidence Sources | Local Maven `.m2` `spring-boot-dependencies:4.2.0` POM · M0 Spike builds (`spikes/spike-01..06`) · Maven Central release train metadata (`Spring Cloud 2026.0.0`, `Spring AI 2.1.0`, `Springdoc 3.2.1`) · npm Registry metadata (Dec 2026) |
| Governing Decisions | [DEC-07](../decisions/decision-register.md#dec-07), [DEC-08](../decisions/decision-register.md#dec-08), [ADR-006](../architecture/architecture-decisions.md#adr-006), `OQ-02` |

> [!IMPORTANT]
> **No Blind Assumption Rule:** Artifact existence in Maven Central or npm does **not** prove full runtime compatibility. Every item below explicitly distinguishes **M0/POM-verified evidence** from **M1 runtime container verification still required** (especially PostgreSQL, RabbitMQ, Redis, Flyway 12, Testcontainers 2.x, Spring Cloud Gateway 5.1, and Resilience4j on Spring Boot 4.2.0).

---

## 1. Backend Dependency Baseline (Single Consistent BOM Across All 8 Services)

All 8 backend microservices inherit from a single root Maven parent (`pom.xml`) importing **three synchronized BOMs**:
1. `org.springframework.boot:spring-boot-starter-parent:4.2.0` (manages Spring Framework, Security, Data, AMQP, Redis, Flyway, PostgreSQL, Jackson 3, JUnit, Mockito, Testcontainers, OpenTelemetry)
2. `org.springframework.cloud:spring-cloud-dependencies:2026.0.0` (Paddington train — built directly on Spring Boot `4.2.0`)
3. `org.springframework.ai:spring-ai-bom:2.1.0` (built directly on Spring Boot `4.2.0`)

| Component | Artifact / Coordinate | Selected Version | Evidence & Verification Status | Known Incompatibilities / Caveats | M1 Runtime Validation Required |
|---|---|---:|---|---|---|
| **Java Runtime** | Eclipse Adoptium OpenJDK LTS | **`21.0.12 LTS`** (`java.version=21`) | **Verified locally** (`java -version`) & built all 5 M0 spikes cleanly. | None. | Virtual threads + HikariCP load verification under Docker. |
| **Build Tool** | Apache Maven | **`3.9.11`** (via Maven Wrapper `mvnw`) | **Verified locally** (`mvn -v`). | Pin via `./mvnw` so CI & laptops match identically. | Multi-module `-pl ... -am` reactor build in M1. |
| **Spring Boot** | `spring-boot-starter-parent` | **`4.2.0`** (Spring Framework `7.1.0`, Tomcat `11.0.27`, HikariCP `7.1.0`) | **Verified in M0** (Spikes 1, 2, 4, 5, 6) + local `.m2` POM inspected. | Uses **Jackson 3 (`tools.jackson.*` `3.1.8`)** by default; legacy `com.fasterxml.jackson` annotations are ignored on Boot 4 DTOs! Fallback track (`Boot 3.5.16` + `Spring AI 1.1.8`) retained per `ADR-006` only if M1 hits a blocker. | Full 8-service Docker runtime startup & Actuator health probes. |
| **Spring AI** | `spring-ai-bom` (`spring-ai-starter-model-google-genai`, `spring-ai-starter-mcp-client`) | **`2.1.0`** (`com.google.genai:1.73.0`, `mcp-core:2.2.0`) | **Verified offline in M0** (Spikes 1 & 2); exact Boot `4.2.0` target in POM. | `com.google.genai:1.73.0` transitively brings Jackson 2 (`2.21.8`); never mix Jackson 2 annotations into FinMind code. | **Live Gemini inference** (`OQ-13`, blocked on `GEMINI_API_KEY`); live INDmoney MCP (`DEC-14` gated). |
| **Spring Cloud Gateway** | `spring-cloud-dependencies:2026.0.0` → `spring-cloud-starter-gateway-server-webflux` *(recommended)* | **`5.1.0`** (`2026.0.0` Paddington) | **BOM verified** (`2026.0.0` targets Boot `4.2.0`, Netty `4.2.20.Final`, Reactor `2026.0.0`). | **Gateway flavor choice (`ADR-006`):** Reactive WebFlux selected for `api-gateway` ONLY because built-in Redis `RequestRateLimiter` works out of the box; all 7 domain services use Spring MVC (Servlet + Java 21 virtual threads). Do NOT mix WebMVC & WebFlux starters in `api-gateway`. | Live routing, Redis rate limiting, JWKS edge validation, and forged-header stripping test in M1/M2. |
| **Spring Security** | `spring-boot-starter-oauth2-resource-server`, `spring-boot-starter-oauth2-client` | **`7.2.0`** *(Boot-managed)* | **Verified in M0 Spike 4** (`spring-boot-dependencies:4.2.0` POM). | **Spike 4 Pitfall:** Unhandled `ResponseStatusException` on `/error` dispatch gets masked as `401` under stateless security unless `@RestControllerAdvice` + `DispatcherType.ERROR` permit is configured! | Live JWKS key rotation + Redis `id:rev:<jti>` revocation check in M2. |
| **Spring Data JPA** | `spring-boot-starter-data-jpa` | **`2026.1.0`** (Hibernate `7.4.15.Final`, Jakarta Persistence `3.2.0`) | **Verified in M0 Spike 4** (H2-PostgreSQL mode) + Boot `4.2.0` POM. | Hibernate 7 enforces stricter JPQL & Jakarta Persistence 3.2 semantics; always validate against real PostgreSQL (never H2 alone). | Live PostgreSQL 16 + `ddl-auto=validate` against Flyway migrations in M1/M2. |
| **PostgreSQL JDBC Driver** | `org.postgresql:postgresql` | **`42.7.14`** *(Boot-managed)* | Verified in local `spring-boot-dependencies:4.2.0` POM. | Match Docker PostgreSQL **`16-alpine`** (aligned with AWS RDS PostgreSQL 16). | Live JDBC + TLS + `NUMERIC(19,4)` / `JSONB` / `BYTEA` tests in M1. |
| **Flyway** | `spring-boot-starter-flyway` + `org.flywaydb:flyway-database-postgresql` | **`12.11.0`** *(Boot-managed)* | Verified in local `spring-boot-dependencies:4.2.0` POM. | **Known Gotcha:** Flyway 10–12 split PostgreSQL support into separate `flyway-database-postgresql` module — omitting it causes startup failure! | Execute real `V1__` migrations on Testcontainers PostgreSQL 16 in M1/M2. |
| **RabbitMQ / Spring AMQP** | `spring-boot-starter-amqp` | **`4.2.0`** (`amqp-client:5.37.1`) | Verified in local `spring-boot-dependencies:4.2.0` POM. | Standardize on Jackson 3 `JacksonJsonMessageConverter` for AMQP payload serialization. | Live Testcontainers RabbitMQ `4.0-management-alpine` outbox, retry TTL & DLQ routing test in M1. |
| **Redis** | `spring-boot-starter-data-redis` *(reactive on gateway)* | **`2026.1.0`** (`lettuce-core:7.8.0.RELEASE`) | Verified in local `spring-boot-dependencies:4.2.0` POM. | Explicitly excluded from `consent-service` and `expense-service` (`ADR-005`). | Live Testcontainers Redis `7-alpine` rate-limit, revocation & lock test in M1. |
| **Resilience4j** | `spring-cloud-starter-circuitbreaker-resilience4j` (`5.1.0`) + programmatic `resilience4j-{circuitbreaker,retry,timelimiter}` | **`2.4.0`** *(core `2.3.0` proven in M0 Spike 6)* | Spring Cloud `2026.0.0` natively integrates Resilience4j `2.4.0`; core proven on Boot `4.2.0` in Spike 6. | **Known Risk:** Standalone `resilience4j-spring-boot4:2.4.0` compiles against Boot `4.0.0`. **Standard:** Use Spring Cloud CircuitBreaker `5.1.0` + programmatic Resilience4j `2.4.0` beans (zero AOP auto-config breakage risk!). | WireMock fault-injection tests (timeouts, retries, open circuit, stale fallback) in M1/M4/M6. |
| **Springdoc OpenAPI** | `org.springdoc:springdoc-openapi-starter-webmvc-ui` | **`3.2.1`** | POM targets Boot `4.2.0` (verified in Phase 1). | Disable Swagger UI in `prod` profile (`springdoc.swagger-ui.enabled=false`); serve OpenAPI strictly internally / dev. | Runtime `/v3/api-docs` generation + diff check against `contracts/openapi/*.yaml` in M1. |
| **Testcontainers** | `spring-boot-testcontainers` (`4.2.0`) + `org.testcontainers:testcontainers-bom` + `com.redis:testcontainers-redis` | **`2.0.5`** (`redis:2.2.4`) *(Boot-managed)* | Verified in local `spring-boot-dependencies:4.2.0` POM. | **Major Version Note:** Testcontainers **`2.0.5`** (v2 major line) updated container artifact/package conventions compared to 1.x; use Spring Boot `@ServiceConnection` with Boot 4.2's BOM coordinates. | Verify PostgreSQL 16, RabbitMQ 4, and Redis 7 containers start cleanly on Docker Desktop + GitHub Actions in M1! |
| **JUnit (Jupiter)** | `org.junit.jupiter:junit-jupiter` *(via `spring-boot-starter-test`)* | **`6.1.3`** *(Boot-managed)* | Verified in local `spring-boot-dependencies:4.2.0` POM & ran 26 M0 tests cleanly. | **Important Note:** Spring Boot `4.2.0` manages **JUnit Jupiter `6.1.3`** (direct successor to JUnit 5 with compatible `@Test`/`@ExtendWith` Jupiter API). Never pin an older JUnit 5 version manually. | Already proven in M0 Spikes 1–6; verify Testcontainers 2.0.5 `@Testcontainers` extension in M1. |
| **Mockito & AssertJ** | `mockito-core` / `mockito-junit-jupiter`, `assertj-core`, `awaitility` | **`5.24.0` / `3.27.7` / `4.3.0`** *(Boot-managed)* | Verified in local `spring-boot-dependencies:4.2.0` POM & M0 spikes. | Java 21 requires `-XX:+EnableDynamicAgentLoading` or Mockito ByteBuddy agent arg in Maven Surefire to avoid JVM warnings. | Configure `maven-surefire-plugin` argLine in root POM in M1. |
| **Auxiliary Backend** | `com.github.f4b6a3:uuid-creator` (`UUIDv7`), `com.tngtech.archunit:archunit-junit5` (`T-ARCH`), `com.networknt:json-schema-validator` (Draft 2020-12), `org.apache.commons:commons-csv` (CSV), `org.apache.poi:poi-ooxml` (progressive `EXP-05` XLSX), `software.amazon.awssdk:kms` (`consent-service` only) | Pin latest Java-21 compatible GA in root BOM during M1 | Standard production libraries. | Keep `poi-ooxml` strictly scoped to `expense-service`; keep AWS KMS SDK strictly scoped to `consent-service`. | M1 POM resolution & unit tests. |

---

## 2. Frontend Dependency Baseline (`frontend/package.json`)

| Package | Target Baseline (npm Dec 2026) | Evidence & Compatibility Notes | Known Risks & M1 Runtime Validation Required |
|---|---:|---|---|
| **Node.js / npm** | **`v22.11.0 LTS`** / **`10.9.0`** | **Verified locally** (`node -v`, `npm -v`). Pin via `.nvmrc` (`22`) & `engines` in `package.json`. | Lockfile (`package-lock.json`) committed for reproducible CI builds. |
| **React & React DOM** | **`19.3.1`** (`^19.3.0`) | Verified npm stable release (Dec 2026). | Ensure all UI/chart libraries (`recharts`, `@radix-ui/*`) support React 19 peer dependencies cleanly in M1. |
| **Vite** | **`8.4.2`** (`^8.4.0`) | Verified npm stable release (Rolldown bundler). | **Known Risk:** If any Vite plugin (e.g., Tailwind/SVG/Vitest plugin) shows a Rolldown edge-case incompatibility during M1 setup, fall back cleanly to Vite `7.x` LTS. |
| **TypeScript** | **`~5.9.x`** *(recommended conservative pin)* OR **`7.0.2`** *(evaluate in M1)* | Verified npm Dec 2026 (`7.0.2` native Go compiler released). | **Known Risk:** `typescript-eslint` and IDE language servers must be verified against TypeScript `7.0.2` in M1; default to stable `5.9.x` if any lint/plugin ecosystem lags, and upgrade once fully green. |
| **TanStack Query** | **`5.108.7`** (`^5.108.0`) | Verified npm stable release (Dec 2026). | Verify React 19 compatibility & devtools setup in M1. |
| **Vitest** | **`5.1.2`** (`^5.1.0`) | Verified npm stable release aligned with Vite 8. | Pair with `@testing-library/react`, `jsdom`, and `msw` in M1. |
| **Routing, Forms, Styling, Charts, E2E** | `react-router` (`7.x`), `react-hook-form` (`7.x`), `zod` (`3.x`/`4.x`), `tailwindcss` (`4.x`), `recharts`, `openapi-typescript`, `@playwright/test`, `@axe-core/playwright` | Pinned via `package-lock.json` at M1 scaffold time. | Run `npm audit` + full `vite build` + `vitest` + `playwright` smoke test in M1 exit gate. |

---

## 3. Version Management & Upgrade Governance Strategy

1. **Single Source of Truth:** Zero hardcoded versions in child `services/*/pom.xml` files — every version is inherited from root `pom.xml` `<dependencyManagement>` (enforced by `maven-enforcer-plugin` `requireUpperBoundDeps` and `banDuplicatePomDependencyVersions`).
2. **Automated Security Updates:** Weekly Dependabot/Renovate PRs grouped by minor/patch (Spring Boot patch, AWS SDK, frontend deps), gated by full CI unit + Testcontainers + contract + SCA suites.
3. **Major Upgrade Gate:** Any Boot/Spring AI/React major bump requires an isolated spike branch and re-execution of `T-SEC-ISO`, `T-ARCH`, and `T-RES` before merge.

# FinMind — Backend Engineering Standards (Java 21 & Spring Boot 4.2)

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint |
| Runtime Baseline | Java `21.0.12 LTS` · Spring Boot `4.2.0` · Spring Framework `7.1.0` · Spring Security `7.2.0` · Jackson 3 (`3.1.8`) |
| Governing Decisions | `DEC-05`, `DEC-07`, `ADR-006`, `ADR-007`, `ADR-010`, `ADR-012`, `ADR-013`, `DMD-001`–`016` |

---

## 1. Layered Design & Clean Spring Boot Conventions

1. **Strict Dependency Direction Inside Each Service:**
   - `api` (controllers, DTO records, request validators) → `application` (transactional use cases) → `domain` (aggregates, invariants, domain services) ← `infrastructure` (JPA, `RestClient`, RabbitMQ, Redis).
   - **Never expose JPA `@Entity` classes directly from REST controllers.** Use Java 21 `record` DTOs in `api/` mapped explicitly via lightweight manual mappers (avoid heavy reflection/code-gen magic unless justified).
   - Keep abstractions pragmatic: only introduce Java interfaces where multiple implementations or clean test boundaries genuinely exist (e.g., `PortfolioProviderAdapter`, `NewsProviderAdapter`, `FxRateProviderAdapter`, `EmailSender`, `KmsCryptoClient`). Do not create 1:1 `FooService` / `FooServiceImpl` boilerplate unnecessarily.
2. **Java 21 Features Standard:**
   - Use `record` for immutable DTOs, value objects, and command/event payloads.
   - Use `sealed interface` + pattern matching `switch` for finite domain outcomes (e.g., `ToolExecutionResult`, `ImportRowOutcome`, `ProviderFetchResult`).
   - Enable Java 21 **Virtual Threads** (`spring.threads.virtual.enabled=true`) on Servlet MVC services (`identity`, `consent`, `expense`, `analytics`, `portfolio`, `news`, `ai-cfo`) while keeping HikariCP pool sizes strictly bounded (e.g., `10–20` connections per service) and avoiding `synchronized` blocks around blocking I/O (use `ReentrantLock` if needed).

---

## 2. Serialization, Financial Precision & Temporal Rules (`DMD-002`, `DMD-003`)

1. **Jackson 3 Standardization (`tools.jackson.*`):**
   - Spring Boot `4.2.0` uses Jackson 3 (`tools.jackson.databind.*`). Because `com.google.genai:1.73.0` transitively brings Jackson 2 (`com.fasterxml.jackson.*`), **all FinMind DTOs and RabbitMQ serializers MUST import `tools.jackson.*` annotations exclusively** (enforced by ArchUnit).
   - Reject unknown JSON properties on all incoming request DTOs (`DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES = true`), matching `additionalProperties: false` in OpenAPI 3.1.
2. **Exact Decimal & Money Rules (`A-DQ-02`, `BR-15`):**
   - All monetary amounts, quantities, FX rates, and percentages use `java.math.BigDecimal` serialized as **exact JSON strings** (`@JsonFormat(shape = JsonFormat.Shape.STRING)`) — **never `double` or `float`** (ArchUnit rule forbids `double`/`float` fields in `domain` and `api` financial classes).
   - Display/derived rounding uses explicit `RoundingMode.HALF_UP` at defined scale (`4` money/pct, `8` quantities/FX).
3. **Time & Identifiers (`DMD-001`, `DMD-003`):**
   - Generate `UUIDv7` primary keys in application code (`UuidCreator.getTimeOrderedEpoch()` via `uuid-creator`) so IDs are non-enumerable and B-tree friendly.
   - Use `java.time.LocalDate` for transaction calendar dates & reporting bounds; `java.time.Instant` (UTC) for all audit, valuation, sync, and event timestamps; inject `java.time.Clock` into services for deterministic unit tests.

---

## 3. Security, Tenant Isolation & Error Handling (`ADR-007`, Spike 4)

1. **Independent JWT/JWKS Verification:** Every backend service configures `spring-boot-starter-oauth2-resource-server` pointing to `identity-service`'s `/.well-known/jwks.json`, validating `iss`, `aud = "finmind-api"`, signature (`RS256`/`ES256`), and `exp`.
2. **Zero Trust in Unsigned Headers (`BR-01`, `AC-02`):** Controllers never read `X-User-Id` or accept `userId` in request bodies/query params. Every authenticated controller injects `CurrentUserContext` resolved strictly from `JwtAuthenticationToken.getSubject()`.
3. **Repository Tenant Guard (`A-SEC-03`):** Every user-owned repository query takes `UUID userId` explicitly (e.g., `findByIdAndUserIdAndDeletedAtIsNull(UUID id, UUID userId)`). Missing OR foreign-owned records throw `ResourceNotFoundException` → **`404 RESOURCE_NOT_FOUND`** (anti-IDOR masking).
4. **Spring Security `7.2` Error-Dispatch Standard (Spike 4 Verified Fix):**
   - Every service inherits `BaseProblemDetailExceptionHandler` (`@RestControllerAdvice`) from `finmind-common-web`, returning explicit `ResponseEntity<ProblemDetail>` (`application/problem+json`) with `X-Correlation-Id`, `errorCode`, `timestamp`, `retryable`, and `fieldErrors[]`.
   - Security filter chains explicitly configure `.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()` AND custom `AuthenticationEntryPoint` / `AccessDeniedHandler` returning RFC 9457 JSON — ensuring `400`, `404`, `409`, and `422` are **never** masked as `401 Unauthorized`.
5. **Optimistic Locking & Idempotency (`DMD-005`, `A-NFR-04`):**
   - Mutable aggregate roots annotate `@Version private Long version;` and return `ETag: W/"<version>"`. `OptimisticLockingFailureException` maps cleanly to **`409 OPTIMISTIC_LOCK_CONFLICT`**.
   - Endpoints requiring `Idempotency-Key` persist key + SHA-256 request payload hash in PostgreSQL unique index (or bounded Redis lock + DB record) before committing.

---

## 4. Synchronous REST Client & Resilience Standards (`ADR-013`, Spike 6)

1. **Typed Spring `RestClient`:** All internal HTTP calls use Spring Framework 7's `RestClient` backed by Apache HttpClient 5 (`httpclient5:5.6.5`) with explicit connect/read timeouts per Phase 1 [communication-architecture.md §6](../architecture/communication-architecture.md#6-timeout-retry-circuit-breaker-and-fallback-policy-matrix).
2. **Mandatory Interceptors:** Every internal `RestClient` automatically attaches:
   - `Authorization: Bearer <propagated_user_jwt>` from current `SecurityContextHolder`
   - `X-Correlation-Id` and W3C `traceparent`
   - Maximum response-body size guard (`512 KB` internal; configurable `64 KB`–`1 MB` external MCP/News) preventing OOM attacks (`A-MCS-05`, Spike 6).
3. **Resilience4j Wiring:** Wrap external and internal calls using **`spring-cloud-starter-circuitbreaker-resilience4j` (`2026.0.0`)** or programmatic **Resilience4j `2.4.0` core** (`CircuitBreaker`, `Retry`, `TimeLimiter`) — avoiding unverified `resilience4j-spring-boot4:2.4.0` auto-configuration unless verified on Boot `4.2.0` in M1! Never retry non-idempotent writes or `4xx` errors.

---

## 5. Logging, Observability & Secret Redaction (`A-OBS-01`–`06`, `AC-15`)

1. **Structured JSON Logs:** Logback JSON encoder outputting `timestamp`, `level`, `service`, `traceId`, `spanId`, `correlationId`, `logger`, `message` (never raw stack traces in HTTP responses).
2. **Mandatory Redaction Converter (`finmind-common-security`):** Scrubs regex patterns for `Bearer [A-Za-z0-9._-]+`, `AIza[0-9A-Za-z_-]{35}`, `refresh_token`, `access_token`, `password`, and `GEMINI_API_KEY` before writing stdout/CloudWatch (`AC-15`).
3. **Metrics & Tracing:** `spring-boot-starter-opentelemetry` + Micrometer exports HTTP latency histograms, DB pool saturation, RabbitMQ consumer lag/DLQ counters, external MCP freshness/errors (`A-OBS-04`), and Gemini token/cost counters (`A-OBS-03`).
4. **Actuator Security:** `/actuator/health/liveness`, `/actuator/health/readiness`, and `/actuator/prometheus` bound strictly to internal network (blocked by `api-gateway` with `403`).

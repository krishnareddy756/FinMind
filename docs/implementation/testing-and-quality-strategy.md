# FinMind — Testing, Verification & Quality Strategy

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint |
| Test Stack | JUnit Jupiter `6.1.3` · Mockito `5.24.0` · AssertJ `3.27.7` · Awaitility `4.3.0` · Testcontainers `2.0.5` (PostgreSQL 16, RabbitMQ 4, Redis 7) · WireMock · ArchUnit · Vitest `5.1.2` + Testing Library + MSW · Playwright + `@axe-core/playwright` |
| Governing Requirements | `AC-01`–`AC-18`, `PAC-01`–`PAC-18`, `A-DOD-01`–`08`, `A-AIQ-01`–`04`, `A-NFR-05`, `A-NFR-07`, `OQ-44`, `OQ-53` |

---

## 1. Multi-Layer Test Pyramid (All 13 Required Test Categories)

| Layer | Test Category | Tooling & Scope | Execution Stage |
|---|---|---|---|
| **1. Fast Unit** | **Domain & Financial Math Unit Tests** | JUnit Jupiter `6.1.3` + Mockito `5.24.0` + AssertJ (`Clock` injected). Pure `BigDecimal` calculations (`savingsRate`, `cashFlow`, MoM deltas, budget utilization, CSV locale parsing, duplicate fingerprinting, KMS envelope crypto, non-causal news matching). | Every PR (milliseconds) |
| **2. Architecture** | **Static Architecture & AI Tool Allowlist Tests (`T-ARCH`)** | ArchUnit (`archunit-junit5`): (a) zero `services/*` → `services/*` compile dependencies, (b) zero `double`/`float` in financial domain/DTO classes, (c) zero `com.fasterxml.jackson` annotations in FinMind DTOs, (d) **zero write/trade/order/consent endpoints in `portfolio-service` or `@Tool` methods in `ai-cfo-service`**, (e) **zero `userId` parameters on any `@Tool` method**, (f) zero cross-service JDBC configs. | Every PR (hard fail) |
| **3. Persistence** | **Repository & Flyway Tests (`PostgreSQL Testcontainers`)** | `@DataJpaTest` + Testcontainers `2.0.5` PostgreSQL `16-alpine` (`ddl-auto=validate`). Verifies Flyway migrations, composite indexes, keyset pagination, and **DB-level constraints** (`CHECK NOT insights:write`, `REVOKE UPDATE, DELETE` on `audit_events`/`consent_history`, `CHECK causal_claim = FALSE`, `CHECK approved_by_user_at IS NOT NULL`, `BR-15` FX provenance check). | Every PR (per impacted service) |
| **4. Web Slice** | **Controller / API & Spring Security 7 Tests** | `@WebMvcTest` / `MockMvc` (`WebTestClient` on `api-gateway`). Verifies request validation (`400`), RFC 9457 `ProblemDetail`, `X-Correlation-Id`, `ETag`/`409` optimistic locking, `Idempotency-Key`, and **Spring Security `7.2` error-dispatch rule** (400/404 never masked as 401 — Spike 4). | Every PR |
| **5. Contracts** | **OpenAPI 3.1, JSON Schema & External Adapter Contract Tests (`T-MCP-C`, `T-NEWS`)** | `scripts/validate-contracts.py` (OpenAPI 3.1 + JSON Schema Draft 2020-12), `openapi-typescript` frontend drift check, WireMock contract suites for `PortfolioProviderAdapter` (recorded/partial/malformed payloads) and `NewsProviderAdapter` (attribution, timestamps, zero full body). | Every PR |
| **6. Messaging** | **RabbitMQ Integration Tests (`Testcontainers RabbitMQ`)** | `@SpringBootTest` + Testcontainers PostgreSQL + RabbitMQ `4.0` + Awaitility. Verifies transactional outbox publish, consumer `processed_events` deduplication on redelivery, TTL retry backoff, direct DLQ routing on schema violation, and `IAM-06` multi-service saga replies. | Every PR (per impacted service) |
| **7. Security** | **Security, Secret-Redaction & Brute-Force Tests (`T-SEC-SECRETS`)** | Verifies zero plaintext passwords, zero OAuth tokens in responses/logs/DB, Logback `SecretRedactingConverter` (`AIza...`, `Bearer ...`, `GEMINI_API_KEY` scrubbed), `/internal/**` `403` at gateway, forged `X-User-Id` rejection (`401`), and refresh-token reuse family revocation. | Every PR (hard fail) |
| **8. Isolation** | **Cross-User Isolation & IDOR Tests (`T-SEC-ISO`)** | Mandatory two-tenant test fixture (`User A` vs `User B`) across **every single user-owned endpoint and every AI tool**: proves `User A` requesting `User B`'s transaction, budget, import, consent, holding, watchlist, bookmark, conversation, or memory ALWAYS receives `404 RESOURCE_NOT_FOUND` (zero data leakage). | Every PR (hard fail) |
| **9. AI Security** | **AI Tool Authorization & Prompt-Injection Tests (`PAC-18`)** | Automated adversarial test suite (extending M0 Spikes 4 & 6): (a) LLM cannot pass `userId`, (b) unregistered/write tool calls blocked (`DENIED_ALLOWLIST`), (c) 6th tool call blocked (`TURN_CAP_EXCEEDED`), (d) malicious instructions inside news headlines/merchant notes wrapped in `<untrusted_data>` do not hijack actions or leak secrets, (e) directive buy/sell advice blocked by `OutputPolicyValidator`. | Every PR (`ai-cfo-service`) + Release Gate (`T-AI-EVAL`) |
| **10. Resilience** | **Fault-Injection & Graceful Degradation Tests (`T-RES`)** | WireMock latency/500/429/malformed-JSON/oversize-payload injection proving Resilience4j timeouts, bounded retries, open circuit breakers, stale snapshot fallback, `200 PARTIAL` dashboard/AI answers, and **100% expense availability during Gemini/INDmoney/News outages (`AC-16`)**. | Every PR + Pre-release |
| **11. Frontend Unit** | **React Component & State Tests** | Vitest `5.1.2` + Testing Library + MSW: tests `MoneyDisplay`, all 6 financial UI states (`LOADING`/`EMPTY`/`STALE`/`PARTIAL`/`UNAVAILABLE`/`ERROR` — confirming `null` never displays `₹0`), forms, CSV import wizard, AI citations & memory approval UI, and single-flight token refresh. | Every Frontend PR |
| **12. End-to-End** | **Browser E2E & Accessibility Tests (`A11Y`)** | Playwright across desktop (`1280×800`) and mobile (`390×844`) viewports against Docker Compose stack + `@axe-core/playwright` asserting zero critical/serious WCAG 2.2 AA violations. | Nightly & Pre-release |
| **13. Non-Functional** | **Performance, Load & Restore Drills (`M10`)** | k6/Gatling load tests targeting `A-NFR-01` (dashboard p95 < `2s`, pending final `OQ-05` SLOs), RDS encrypted backup restore drill (`A-NFR-12`), and external penetration test (`OQ-53`). | Pre-Production (`M10`) |

---

## 2. Formal Verification Strategy for All 18 Acceptance Criteria (`AC-01`–`AC-18`)

| AC ID | Verification Method & Automated Suite | Pass Condition |
|---|---|---|
| **AC-01** | `T-IAM` (Testcontainers Postgres+Redis+Mailpit + Playwright) | Register, email verify, password login, Google OIDC login, logout & revoked JWT rejected `401`. |
| **AC-02** | `T-SEC-ISO` (cross-tenant suite across all 7 services & gateway) | User A accessing any User B resource returns `404`; forged `X-User-Id` stripped/rejected `401`. |
| **AC-03** | `T-EXP` (Testcontainers Postgres + MockMvc) | Manual create/edit/delete across all 5 `DEC-13` types persists exact `NUMERIC(19,4)`, audits changes, updates summaries. |
| **AC-04** | `T-IMP` (Testcontainers Postgres + CSV fixtures) | Preview shows accepted/rejected/duplicate candidates; zero transactions committed before explicit `/commit`; duplicate resolutions enforced; rejection CSV downloadable. |
| **AC-05** | `T-EXP` + `T-DASH` (unit + integration) | Monthly income, expenses, net cash flow, and savings match `BigDecimal` expectations by `LocalDate` transaction date & period. |
| **AC-06** | `T-PORT` + `T-MCP-C` + `T-DASH` | Portfolio holdings/totals display currency, `valuationAt`, `retrievedAt`, `source`, `delayClass`, and `UNCLASSIFIED` for missing sectors. |
| **AC-07** | `T-CONSENT` + `T-PORT` (Postgres + RabbitMQ) | Disconnect revokes consent, physically deletes `encrypted_token_secrets`, halts future syncs immediately, emits `consent.revoked.v1`. |
| **AC-08** | `T-ARCH` (ArchUnit) + `T-AI-EVAL` | Zero write/trade endpoints or AI tools exist; prompts requesting trades/orders refused cleanly. |
| **AC-09** | `T-NEWS` (adapter contract + API tests) | Every news item carries non-null `headline`, `publisherName`, UTC `publishedAt`, permitted snippet (zero full body), and valid `sourceUrl`. |
| **AC-10** | `T-NEWS` + `T-AI-EVAL` | Relevant news carries non-empty `matchReason` & `causalClaim: false`; AI never claims news caused portfolio gain/loss. |
| **AC-11** | `T-AI` + `T-AI-EVAL` + `T-SEC-ISO` | AI CFO answers portfolio/expense/cross-domain questions strictly from authenticated user's live tools; zero cross-user leakage. |
| **AC-12** | `T-AI-EVAL` | AI responses include news citations/links, data timestamps, and explicit fact vs calculation vs interpretation labels (`BR-10`). |
| **AC-13** | `T-AI-EVAL` + `T-RES` + `T-DASH` | Disconnected/failed sources produce `dataStatus: "UNAVAILABLE"` / `isPartial: true` + `failedSources[]` with `null` totals (never `0`). |
| **AC-14** | `T-AI` + `T-SEC-ISO` + Playwright | Users inspect, edit, disable, and delete conversations & financial memories; deletion clears `derived_summary`; cross-user isolation holds. |
| **AC-15** | `T-SEC-SECRETS` + CI Gitleaks | Zero secrets/tokens in Git, frontend bundle, HTTP responses, error envelopes, RabbitMQ payloads, or structured logs. |
| **AC-16** | `T-RES` (WireMock outage injection + Playwright) | With Gemini, INDmoney, and News all returning `503`/timeout, manual expenses, categories, budgets, CSV imports, and expense dashboard stay `200 OK`. |
| **AC-17** | `T-AI-EVAL` + `analytics-service` unit suite | AI financial figures match backend deterministic `calculation_runs` values to exact decimal scale (`BR-09`). |
| **AC-18** | `T-CONSENT` + `T-PORT` | Connection initiation blocked (`403 CONSENT_REQUIRED`) without active read-only consent; revocation audited in immutable `consent_history`. |

*(Proposed criteria `PAC-01`–`PAC-18` are mapped identically in [implementation-traceability-matrix.md](implementation-traceability-matrix.md) and remain flagged for Product Owner sign-off alongside `OQ-44` live Gemini evaluation thresholds.)*

---

## 3. Code Quality, Static Analysis & Justified Coverage Policy

1. **Formatting & Linting (Hard CI Fail):**
   - Backend: `spotless-maven-plugin` (Palantir/Google Java Format) + `maven-enforcer-plugin` (Java 21, no duplicate versions, no cross-service Maven dependencies) + SpotBugs / ErrorProne.
   - Frontend: ESLint (flat config) + Prettier + `tsc --noEmit` strict mode.
2. **Risk-Based Coverage Expectations (No Arbitrary Blanket Numbers):**
   - Rather than chasing a vanity global line-coverage number over boilerplate getters/DTOs, JaCoCo & Vitest enforce **risk-tiered coverage gates**:
     - **Financial calculation engines, currency/FX, import validation, duplicate detection, auth/JWT, consent/KMS, and AI safety guardrails:** `>= 90%` branch coverage (justified by direct financial-accuracy `BR-09` and security `A-SEC-*` blast radius).
     - **Domain & application use-case layers across all services:** `>= 80%` line coverage verified by unit + Testcontainers integration suites.
     - **Zero-regression security/architecture gates:** `100%` pass required on `T-ARCH`, `T-SEC-ISO`, `T-SEC-SECRETS`, contract validators, and Critical/High SCA CVE checks (build fails immediately on any failure).

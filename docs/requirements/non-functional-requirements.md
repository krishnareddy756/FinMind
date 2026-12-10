# FinMind — Non-Functional Requirements

| Field | Value |
|---|---|
| Source | BRD v1.0: §2.2, §11.1, §12, §13, §14.2, §15, §16, §17, §20.1, Appendix A, Appendix B |
| Status | Draft for product-owner review |

## 1. Conventions

- BRD §13 lists NFRs as **category rows with no IDs**. To make them traceable, we assign **analyst reference keys** (`A-NFR-nn`, `A-SEC-nn`, and so on). The keys reference BRD text only and **add no new requirements**.
- **Target** shows the measurable value the BRD gives. Where the BRD gives none, the cell reads **TBD** and links to an open question. We do **not** invent numbers.
- BRD §13 itself says the performance values are *"proposed engineering targets"* that must be validated. They are not guarantees.

### 1.1 Quantification status at a glance

| Status | Count | Keys |
|---|---:|---|
| Quantified in BRD | 2 | A-NFR-01 (p95 < 2 s, non-AI cached reads, *proposed*), A-NFR-07 (WCAG 2.2 AA, *"where feasible"*) |
| Qualitative only. Number needed before Phase 5 | 11 | All other §13 rows |

> [!IMPORTANT]
> Appendix B ("Non-functional targets") lists these values as open decisions: expected concurrent users, availability SLO, p95 API latency, RPO/RTO and model response budget. They must be agreed before load testing and launch hardening ([OQ-05](open-questions.md#oq-05)).

---

## 2. Core NFRs (BRD §13)

| Key | Category | Requirement (BRD §13, verbatim) | Target | Verification approach (proposed) | Open item |
|---|---|---|---|---|---|
| A-NFR-01 | Performance | Target p95 response under 2 seconds for common cached/non-AI app API reads under agreed test load; AI and external-provider calls have separate latency targets. | p95 < 2 s for **cached, non-AI reads** (proposed). AI latency: **TBD**. Provider latency: **TBD**. "Agreed test load": **TBD**. | Load test (e.g. Gatling/k6) against an agreed profile; latency metrics per endpoint class. | [OQ-05](open-questions.md#oq-05) |
| A-NFR-02 | Availability | Define production SLO before launch; core app should remain available during optional provider/LLM outages where possible. | SLO **TBD** | Chaos/fault-injection tests that disable INDmoney, News and Gemini; SLO dashboards. | [OQ-05](open-questions.md#oq-05) |
| A-NFR-03 | Scalability | Stateless web/API tiers where practical; pagination, bounded queries and controlled concurrency. | Concurrent users **TBD** | Code review checklist; API contract tests for pagination; load test. | [OQ-05](open-questions.md#oq-05) |
| A-NFR-04 | Reliability | Timeouts, bounded retries, circuit breakers and idempotency for imports and background jobs. | Per-integration timeout and retry values **TBD** | Resilience tests with WireMock/Toxiproxy; import idempotency tests. | [OQ-06](open-questions.md#oq-06) |
| A-NFR-05 | Security | OWASP-aligned secure development, dependency scanning, secret management and regular security testing. | OWASP ASVS level **TBD** | SAST, SCA and secret scanning in CI; DAST and penetration test before launch. | [OQ-53](open-questions.md#oq-53) |
| A-NFR-06 | Privacy | User isolation, consent tracking, retention controls, deletion and export workflows. | Retention periods **TBD** | Tenant-isolation test suite; deletion and export E2E tests. | [OQ-21](open-questions.md#oq-21), [OQ-22](open-questions.md#oq-22) |
| A-NFR-07 | Accessibility | Target WCAG 2.2 AA for core web journeys where feasible. | WCAG 2.2 AA (core journeys) | Automated axe checks plus manual keyboard and screen-reader audit. | Meaning of "where feasible": [OQ-55](open-questions.md#oq-55) |
| A-NFR-08 | Compatibility | Current major desktop browsers; responsive layouts for mobile browsers. | Browser and version matrix **TBD** | Cross-browser E2E (Playwright: Chromium, Firefox, WebKit) at mobile and desktop viewports. | [OQ-55](open-questions.md#oq-55) |
| A-NFR-09 | Maintainability | Modular package boundaries, documented APIs, automated tests and code review. | Coverage threshold **TBD** | Architecture tests (e.g. ArchUnit/Spring Modulith); OpenAPI published; PR review gate. | [OQ-01](open-questions.md#oq-01) |
| A-NFR-10 | Observability | Structured logs, metrics, distributed tracing and correlation IDs; redact sensitive data. | — | Log-redaction tests; trace propagation tests. | — |
| A-NFR-11 | Data integrity | Decimal monetary values, explicit currencies, timestamps, provenance and validated imports. | — | Unit and property tests on money and time types; schema constraints. | [OQ-12](open-questions.md#oq-12) |
| A-NFR-12 | Recoverability | Document RPO/RTO targets; encrypted backups and restore testing. | RPO/RTO **TBD** | Scheduled restore drill. | [OQ-05](open-questions.md#oq-05) |
| A-NFR-13 | Internationalisation | Initial India-focused UX; locale-aware dates, numbers and currency display. | Supported locales **TBD** | Formatting unit tests (e.g. INR lakh/crore grouping vs USD). | [OQ-47](open-questions.md#oq-47) |

---

## 3. Security and data protection (BRD §12)

Security and privacy are **release requirements, not optional enhancements** (BRD §12).

### 3.1 Authentication and authorisation (§12.1)

`A-SEC-01`–`A-SEC-06` are listed in [functional-requirements.md §2](functional-requirements.md#2-identity-authentication-and-user-profile-brd-61). In short: Spring Security, OAuth/OIDC, **object-level ownership checks on every service and repository path**, secure password hashing, CSRF/CORS/secure cookies/rate limits/brute-force protection, and least-privilege identities.

### 3.2 Data protection (§12.2)

| Key | Requirement (BRD) | Verification (proposed) |
|---|---|---|
| A-SEC-07 | Encrypt traffic in transit using TLS and encrypt sensitive data at rest. | Infrastructure config review; TLS scan. |
| A-SEC-08 | Store Gemini and MCP credentials only in server-side secret storage; never commit secrets to source control. | Secret scanning in CI; inspect the client bundle ([AC-15](acceptance-criteria.md#ac-15)). |
| A-SEC-09 | Encrypt provider refresh/access tokens using managed key services or an equivalent key-management approach. | Integration test showing tokens are stored encrypted; KMS configuration review. |
| A-SEC-10 | Redact tokens, passwords, account identifiers and sensitive financial payloads from logs. | Automated log-redaction tests ([AC-15](acceptance-criteria.md#ac-15)). |
| A-SEC-11 | Use environment-specific secrets and rotate credentials. | Ops runbook; rotation drill. |
| A-SEC-12 | Back up production data securely and test restore procedures. | Restore drill (see A-NFR-12). |

### 3.3 Consent and user controls (§12.3)

| Key | Requirement (BRD) | Related |
|---|---|---|
| A-SEC-13 | Before authorisation, show provider name, data categories, purpose and permission scope. | IAM-07, BR-03 |
| A-SEC-14 | Record consent version, timestamp, provider and granted scopes. | IAM-07, ConsentRecord |
| A-SEC-15 | Allow users to disconnect providers and revoke access. | PORT-08, MCP-07 |
| A-SEC-16 | Explain which stored information remains after disconnection and how to delete it. | [OQ-38](open-questions.md#oq-38) |
| A-SEC-17 | Provide account data export and deletion workflows subject to legal retention requirements. | IAM-06 |
| A-SEC-18 | Keep optional AI memory and conversation retention transparent and controllable. | AI-07 |

### 3.4 AI-specific safeguards (§12.4)

| Key | Requirement (BRD) | Verification (proposed) |
|---|---|---|
| A-SEC-19 | Use only approved tools and narrowly scoped parameters. | Tool registry tests; schema validation tests. |
| A-SEC-20 | Never expose raw credentials, unrestricted database access or arbitrary code execution to the model. | Security review of the tool catalogue. |
| A-SEC-21 | Treat external news, files and MCP tool responses as untrusted data; defend against prompt injection. | Prompt-injection evaluation cases (§16.3). |
| A-SEC-22 | Validate model output before rendering or acting on it. | Output sanitisation tests (XSS); structured-output validation. |
| A-SEC-23 | Model-generated instructions cannot change permissions or consent. | Negative tests: no tool can modify consent or permissions. |
| A-SEC-24 | Require explicit user confirmation for sensitive non-financial actions if introduced later. | N/A for MVP (conditional). |
| A-SEC-25 | Keep a clear separation between information/education and regulated personalised investment advice. | Legal review ([OQ-46](open-questions.md#oq-46)); refusal evaluation set. |

### 3.5 Compliance validation (§12.5)

| Key | Requirement (BRD) |
|---|---|
| A-SEC-26 | Before launch, obtain qualified review of: Indian privacy and data-protection requirements, security obligations, financial-data aggregation rules, provider contracts, data residency/transfer terms, news licensing, and any regulatory implications of personalised financial guidance. The BRD does **not** say whether a specific regulatory approval is required. |

> [!WARNING]
> A-SEC-26 is a **launch gate**, but the BRD assigns no owner and no date ([OQ-53](open-questions.md#oq-53)). Data residency matters here: Gemini inference may be processed outside India, and the AWS region is undecided ([OQ-04](open-questions.md#oq-04)).

---

## 4. Data quality and provenance (BRD §11.1)

| Key | Requirement (BRD) |
|---|---|
| A-DQ-01 | Store original provider identifiers alongside canonical internal identifiers. |
| A-DQ-02 | Store monetary amounts as fixed-precision decimals, never binary floating-point. |
| A-DQ-03 | Store currency codes explicitly using ISO currency codes. |
| A-DQ-04 | Store timestamps with time-zone awareness; retain provider timestamps where available. |
| A-DQ-05 | Retain data source, fetch time, valuation time and freshness classification. |
| A-DQ-06 | Mark imported records with import batch and source metadata. |
| A-DQ-07 | Define data retention and deletion for provider payloads, normalised data, chat history and memory. **(Undefined: [OQ-22](open-questions.md#oq-22))** |

---

## 5. Error handling and resilience (BRD §15)

| Key | Scenario | Expected behaviour (BRD, verbatim) | Related |
|---|---|---|---|
| A-ERR-01 | INDmoney MCP unavailable | Show connection status and last successful refresh; preserve cached data with stale label; do not imply current values. | MCP-06, DASH-08 |
| A-ERR-02 | News MCP unavailable | Show feed error/last update; allow retry; AI must disclose missing news context. | NEWS-01, AI-15 |
| A-ERR-03 | Gemini API unavailable | Show graceful AI service error and allow retry; non-AI app features remain available. | BR-16, AC-16 |
| A-ERR-04 | Partial provider response | Display available fields and clearly label missing sections. | PORT-02, AC-06 |
| A-ERR-05 | Expired/revoked consent | Prompt user to reconnect; stop protected data calls. | BR-03, MCP-07 |
| A-ERR-06 | Invalid import file | Reject or quarantine invalid rows with downloadable error report; do not partially commit silently. | EXP-04, [OQ-30](open-questions.md#oq-30) |
| A-ERR-07 | Duplicate transaction candidates | Show duplicate candidates and require documented handling. | EXP-06, BR-08 |
| A-ERR-08 | Database unavailable | Return safe error, avoid leaking internals and preserve retry/idempotency behaviour. | A-NFR-04 |
| A-ERR-09 | AI tool timeout | Stop or retry within limits; disclose incomplete answer and failed source. | AI-15, AI-16 |
| A-ERR-10 | Malformed model output | Validate and safely fall back to a controlled response. | A-SEC-22 |
| A-ERR-11 | All errors | Every error carries a correlation ID. User-facing messages are understandable and never expose stack traces, tokens, provider secrets or internal infrastructure details. | A-NFR-10 |

---

## 6. Observability, analytics and AI quality (BRD §16)

### 6.1 Product analytics (§16.1)

| Key | Requirement (BRD) |
|---|---|
| A-PA-01 | Onboarding completion and provider-connection success rate. |
| A-PA-02 | Active users and repeat usage of overview, portfolio, expenses, news and AI CFO. |
| A-PA-03 | Expense import success, row rejection and duplicate rates. |
| A-PA-04 | AI question categories, tool success/failure and **user feedback**. ⚠ No FR defines a feedback UI ([OQ-48](open-questions.md#oq-48)). |
| A-PA-05 | News relevance interactions and saved items. |
| A-PA-06 | Privacy-conscious, minimised analytics; never send raw financial values to general analytics platforms. Tooling is not chosen ([OQ-52](open-questions.md#oq-52)). |

### 6.2 Technical observability (§16.2)

| Key | Requirement (BRD) |
|---|---|
| A-OBS-01 | Structured application logs with correlation IDs. |
| A-OBS-02 | Metrics for API latency, errors, database performance, cache hit rate and job outcomes. |
| A-OBS-03 | Metrics for Gemini latency, token usage/cost, model errors and tool-call outcomes. |
| A-OBS-04 | MCP connection health, latency, rate-limit responses and provider freshness. |
| A-OBS-05 | Distributed tracing across frontend/API/provider calls where feasible. |
| A-OBS-06 | Redact secrets and sensitive financial data from telemetry. |

### 6.3 AI quality evaluation (§16.3)

| Key | Requirement (BRD) |
|---|---|
| A-AIQ-01 | Build a representative evaluation set covering portfolio, expense, news and cross-domain questions. |
| A-AIQ-02 | Measure factual grounding, calculation correctness, source attribution, tool selection and refusal/safety behaviour. |
| A-AIQ-03 | Test ambiguous questions, missing data, stale data, provider outages and prompt-injection content. |
| A-AIQ-04 | Review sampled outputs before changing prompts, tools or model versions in production. |

> [!IMPORTANT]
> The Phase 4 exit criterion is *"Evaluation set meets agreed quality thresholds"* (BRD §19). **No thresholds are defined yet** ([OQ-44](open-questions.md#oq-44)).

---

## 7. Technology and platform constraints (BRD §17, Appendix A)

| Key | Constraint / direction | BRD status | Open item |
|---|---|---|---|
| A-TECH-01 | Backend: Java 21 + Spring Boot; Spring AI; Spring Security; Spring Data JPA/Hibernate; Flyway; Maven; OpenAPI. | Doc control: "Primary backend". Appendix A: "Proposed". | Version pinning: [OQ-02](open-questions.md#oq-02) |
| A-TECH-02 | LLM: Google Gemini Developer API via Spring AI. **No OpenAI key is assumed or required.** | Constraint (§17) | Model choice: [OQ-13](open-questions.md#oq-13) |
| A-TECH-03 | The AI is never the source of truth for financial calculations or raw financial records. | Constraint (§17) | — |
| A-TECH-04 | Database: PostgreSQL is primary. Redis is used for cache, session or rate limits where justified. | Assumption (§17) | — |
| A-TECH-05 | Frontend: React + Vite + TypeScript, Tailwind + shadcn/ui, TanStack Query, Recharts. | Proposed (Appendix A) | — |
| A-TECH-06 | Delivery: Docker/Compose, GitHub Actions, AWS ECS Fargate + RDS + CloudWatch, Micrometer + OpenTelemetry. | Proposed (Appendix A) | Region and environments: [OQ-04](open-questions.md#oq-04) |
| A-TECH-07 | Testing: JUnit 5, Mockito, Spring Boot Test, Testcontainers. | Proposed (Appendix A) | Frontend and E2E test tooling not specified. *[Assumption]* Vitest + Playwright. |
| A-TECH-08 | **Architecture: start with a modular monolith; do not introduce microservices until scale, team ownership or independent deployment needs justify them.** | Recommendation (Appendix A.1) | ⚠ Conflicts with the "Proposed Microservice" framing in the Phase 0 brief ([OQ-01](open-questions.md#oq-01)) |
| A-TECH-09 | The architecture must let a mobile app be added later without redesigning core domain services. | §1, §17 | Affects auth token choice ([OQ-03](open-questions.md#oq-03)) |
| A-TECH-10 | Do not hard-code currency or market assumptions that would prevent later expansion. | §4 | — |

---

## 8. Definition of Done (BRD §20.1). Applies to every module

| Key | DoD item (BRD) |
|---|---|
| A-DOD-01 | Requirements and acceptance criteria are implemented and reviewed. |
| A-DOD-02 | Unit, integration and relevant end-to-end tests pass. |
| A-DOD-03 | Authentication, authorisation and tenant-isolation tests pass. |
| A-DOD-04 | Sensitive data and secrets are absent from logs and client bundles. |
| A-DOD-05 | Failure states, retries, timeouts and stale-data behaviour are tested. |
| A-DOD-06 | API documentation and operational runbooks are updated. |
| A-DOD-07 | Monitoring, alerting, backup and recovery expectations are configured. |
| A-DOD-08 | Product owner accepts the user journey and known limitations are documented. |

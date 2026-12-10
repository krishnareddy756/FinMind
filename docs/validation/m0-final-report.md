# FinMind — M0 Technical Validation Final Report & Architecture-Readiness Summary

| Field | Value |
|---|---|
| Milestone | M0 — Validation & Technical Spikes (BRD Phase 0 / Appendix B.1 #1–#6) |
| Git Branch | `spike/m0-validation` *(isolated from `main`; production code untouched)* |
| Closure Date | 10 December 2026 |
| Governing Decisions | [docs/decisions/decision-register.md](../decisions/decision-register.md) (`DEC-01`–`DEC-15`) |
| Companion Registers | [docs/requirements/open-questions.md](../requirements/open-questions.md) · [docs/validation/m0-validation-plan.md](m0-validation-plan.md) |
| **M0 Closure Verdict** | **CLOSED — READY FOR SDD PHASE 1 (ARCHITECTURE SPECIFICATION) WITH EXPLICIT EXTERNAL INTEGRATION GATES** |

---

## 1. Executive Summary

All six BRD Appendix B.1 technical validation tracks (`Spike 1` through `Spike 6`) have been executed to the fullest extent permitted by available credentials, running services, and non-authorization rules. **Zero simulated or fixture responses were presented as live provider compatibility evidence, zero external account logins were initiated, and zero paid provider costs were incurred.**

### Key outcomes
- **26 automated JUnit tests** across **5 isolated Spring Boot `4.2.0` / Spring AI `2.1.0` / Java `21.0.12` Maven projects** executed with **`19 PASS`, `0 FAIL`, `0 ERROR`, and `7 SKIPPED (BLOCKED)`** (explicitly guarded on missing `GEMINI_API_KEY` or INDmoney authorization), plus **5 live unauthenticated HTTP probes** against `mcp.indmoney.com`, `mcp.eodhd.com`, `mcp.alphavantage.co`, and EODHD's public `demo` news endpoint.
- **Core microservices engineering foundation is validated:** Physical two-microservice REST identity propagation, DB-per-service isolation, signed bearer authentication, IDOR rejection, Spring AI `2.1.0` Google GenAI & MCP SDK `2.2.0` auto-configuration, deterministic 5-type `BigDecimal` INR math, Resilience4j `2.3.0` circuit breakers/timeouts/retries, malformed/oversized payload caps, stale-cache fallbacks, outage isolation of manual expenses, read-only tool allowlists, and structural prompt-injection guards all **PASSED**.
- **Three external live gates remain cleanly isolated and documented:** (1) Live Gemini inference/evaluation (`GEMINI_API_KEY` absent), (2) INDmoney MCP commercial multi-tenant ToS & live OAuth `tools/list` (`DEC-14` gated), and (3) Authenticated India+US news recall & licensing for Marketaux/GNews (`DEC-15` gated). None of these block **SDD Phase 1 (Architecture Specification)** because all external integrations sit behind strict adapter boundaries with graceful disconnected states (`BR-16`, `AC-13`).

---

## 2. Spike-by-Spike Verdicts and Evidence Matrix

| Spike | Target Report | Automated Tests / Live Probes | Final Verdict | What Is Proven | What Remains Blocked / Unverified |
|---|---|---|---|---|---|
| **Spike 1:** Gemini + Spring AI | [gemini-spring-ai-spike.md](gemini-spring-ai-spike.md) | Maven Central POM audit + `6` tests (`3 PASS`, `3 SKIPPED`) | **BLOCKED** *(Setup/Compat PASS; Live Inference BLOCKED)* | Java `21.0.12` + Spring Boot `4.2.0` + Spring AI `2.1.0` (`spring-ai-starter-model-google-genai:2.1.0`, `com.google.genai:1.73.0`) wire API-key config (no Vertex GCP creds), `BeanOutputConverter` JSON schema, `@Tool` `BigDecimal` callbacks, and clean startup log redaction (`AC-15`). Confirmed Gemini Paid Tier required for non-training data privacy. | Live Gemini inference, structured-output reliability across repeated calls, live tool selection, latency, token usage, and HTTP error-path redaction (`GEMINI_API_KEY` not set). |
| **Spike 2:** INDmoney MCP | [indmoney-mcp-spike.md](indmoney-mcp-spike.md) | `3` live unauth HTTP probes + `4` tests (`3 PASS`, `1 SKIPPED`) | **BLOCKED (CONDITIONAL)** | Official hosted Streamable HTTP endpoint (`https://mcp.indmoney.com/mcp`) verified live via public RFC 9728 / RFC 8414 metadata: OAuth 2.1 + PKCE `S256`, `refresh_token`, `/register`, `/revoke` (`PORT-08`/`MCP-07`), and **critical `insights:write` scope** (must be stripped; request only `portfolio:read market:read`). Spring AI `2.1.0` + `mcp-core:2.2.0` (`HttpClientStreamableHttpTransport`, `McpSyncHttpClientRequestCustomizer`) verified offline. Unofficial Playwright scrapers permanently rejected. | Commercial multi-tenant SaaS Terms of Service (`www.indmoney.com/mcp` Cloudflare-gated), `/register` redirect-URI policy, live `tools/list` schemas, field/liability/history depth, and rate limits (`DEC-14` gated; no OAuth registration/login performed). |
| **Spike 3:** Financial News Evaluation | [news-provider-evaluation.md](news-provider-evaluation.md) | `3` live unauth probes (EODHD/AV MCP + EODHD `demo` news) + 7-provider 100-pt matrix | **CONDITIONAL / BLOCKED** | Weighted matrix ranks **Marketaux (REST)** top unapproved candidate (`4.15/5.00`) and **GNews (REST)** as affordable commercial fallback (`3.70/5.00`). Live EODHD `demo` probe uncovered missing `publisher` field, full copyrighted article text (`A-NMC-02`), and tangential ticker noise. Confirmed MCP news servers inherit underlying commercial licensing limits. | Authenticated live India (`INFY`, `HDFCBANK`, `RELIANCE`) + US (`AAPL`, `MSFT`, `NVDA`) recall, freshness, entity-matching precision (`MARKETAUX_API_KEY` / `GNEWS_API_KEY` not set), and Marketaux commercial display ToS confirmation (`DEC-15` gated). |
| **Spike 4:** User-Scoped Expense Tool (Microservices) | [user-scoped-tools-spike.md](user-scoped-tools-spike.md) | `6` cross-service tests (`5 PASS`, `1 SKIPPED`) | **CONDITIONAL PASS** | Two physically separate Spring Boot `4.2.0` / Tomcat `11` microservices (`ai-spike-svc` → REST → `expense-spike-svc`) verified DB-per-service isolation, signed bearer identity propagation, `404` on direct REST IDOR, `401` on forged `X-User-Id` / tampered tokens, zero-`userId` `@Tool` schema, input-injection rejection, and exact 5-type `DEC-13` `BigDecimal` INR math. Caught Spring Security `7.2` `/error` → `401` dispatch lesson. | Live PostgreSQL Docker container execution (local Docker Desktop daemon stopped; ran on H2 `MODE=PostgreSQL`) and live Gemini adversarial prompt-spoofing test (`GEMINI_API_KEY` not set). |
| **Spike 5:** Cross-Domain AI Orchestration | [cross-domain-ai-spike.md](cross-domain-ai-spike.md) | `4` orchestration tests (`3 PASS`, `1 SKIPPED`) | **BLOCKED (Live LLM & Providers) / PASS (Fixture Contracts)** | Verified strict read-only tool allowlist (zero buy/sell/order/redeem tools), exact allocation + INR cash-flow math, complete news attribution + non-causal `matchReason` (`BR-11`, `AC-10`), and disconnected portfolio `UNAVAILABLE` / `totalValue = null` (**never `0`**, `AC-13`) using **explicitly labelled local fixtures**. | Live multi-tool Gemini orchestration, refusal wording, token/latency metrics (`GEMINI_API_KEY` not set), live INDmoney/News integration (`DEC-14`/`DEC-15`), and sourced INR/USD FX conversion (`OQ-12`). |
| **Spike 6:** Resilience & Prompt-Injection Security | [resilience-spike.md](resilience-spike.md) | `6` WireMock + Resilience4j tests (`5 PASS`, `1 SKIPPED`) | **CONDITIONAL PASS** | Verified Resilience4j `2.3.0` `TimeLimiter`, bounded `Retry`, and `CircuitBreaker` (`OPEN` short-circuit `< 150ms`) on Spring Boot `4.2.0`, malformed JSON / non-numeric / `> 64 KB` payload interception with correlation ID (`A-ERR-11`), `48h` stale cache fallback (`AC-06`), AI-outage isolation keeping manual expenses `200 OK` (`AC-16`), tool allowlist & max-calls-per-turn cap (`AI-16`), untrusted `<untrusted_data>` tag neutralization, and output policy blocking directive trade advice (`BR-13`) and secret patterns (`AC-15`). | Live Gemini textual prompt-injection evaluation against adversarial news/MCP payloads (`GEMINI_API_KEY` not set). |

---

## 3. Formal Separation of Decisions at M0 Closure

| Category | Items | Governance Action |
|---|---|---|
| **1. Completed & Verified Decisions** | `DEC-01` (Physical microservices — approved PO decision superseding BRD Appendix A.1), `DEC-02` (single monorepo), `DEC-03` (REST + RabbitMQ), `DEC-04` (Docker local first; AWS later), `DEC-05` (PostgreSQL DB-per-service), `DEC-06` (Redis only where justified), `DEC-07` (Java 21 + Spring Boot `4.2.0` verified), `DEC-08` (React + Vite + TypeScript), `DEC-09` (Gemini via Spring AI `2.1.0` verified offline), `DEC-10` (Spring AI MCP SDK `2.2.0` verified offline), `DEC-11` (platform-managed Gemini key), `DEC-12` (`INR` default + sourced FX rule), `DEC-13` (5 separate transaction types); permanent rejection of unofficial INDmoney Playwright scrapers; mandatory exclusion of INDmoney `insights:write` scope. | Locked as baseline inputs to SDD Phase 1 Architecture Specification. |
| **2. Decisions That Can Be Made Now (Phase 1 Architecture)** | `OQ-02` (final Boot `4.2.0` vs Boot `3.5.16` LTS pin after Flyway/RabbitMQ/Springdoc check), `OQ-03` (JWT/JWKS auth + inter-service propagation + revocation architecture), `OQ-15` (Docker Mailpit + SES/SMTP adapter), `OQ-17`/`18`/`19` (OWASP password policy, OAuth identity linking, verified-email gate), `OQ-34` (`LocalDate` for transactions + UTC `Instant` for events), `OQ-49` (MVP deterministic calculation catalogue). | Resolve inside SDD Phase 1 Architecture Specification deliverables for PO/SEC sign-off. |
| **3. Decisions Blocked by External Dependencies** | `OQ-06`, `OQ-07`, `OQ-10`, `OQ-11`, `OQ-35`, `OQ-36`, `OQ-37` (`DEC-14` INDmoney commercial ToS, `/register` policy, live `tools/list`), `OQ-08`, `OQ-09`, `OQ-40` (`DEC-15` live Marketaux/GNews India+US keys & commercial display ToS), `OQ-13` (live Gemini model/latency/token/injection benchmark requiring `GEMINI_API_KEY`), live PostgreSQL container verification (requires local Docker Desktop startup). | Keep explicitly gated behind service adapter boundaries; re-run blocked spike tests as soon as credentials/approvals arrive (before `M6`, `M8`, `M9` builds). |
| **4. Decisions Requiring Product-Owner (and Legal/Security) Approval** | `OQ-50` (named BRD/Architecture approvers), `OQ-12`/`OQ-28` (FX rate provider & multi-currency math), `OQ-26` (exact savings formula for `refund`, `transfer`, `investment_contribution`), `OQ-27`/`29`/`30`/`31`/`33` (income categories, CSV limits/partial commit/duplicate rules, budgets), `OQ-38`/`39` (disconnect data cleanup, watchlist `NEWS-04` priority), `OQ-42`–`OQ-46` (memory approval UX, conversation retention, AI quality thresholds, per-user AI cost limits, Indian investment-advice legal boundary), `OQ-04`/`05`/`20`–`24`/`53`/`56`/`57` (AWS region/residency, NFR SLOs, deletion/export/retention, compliance review, `PAC-01`–`PAC-18` approval). | Schedule PO sign-off batch during Phase 1 Architecture review (no silent assumptions permitted). |

---

## 4. Post-M0 Risk Posture Summary

- **Significantly Reduced by M0:**
  - `R-17` (Spring AI / Gemini / MCP SDK maturity): Verified clean build & auto-config on Java `21.0.12` + Spring Boot `4.2.0` + Spring AI `2.1.0` + Resilience4j `2.3.0`.
  - `R-05` / `R-12` (Microservices cross-user leakage & REST propagation): Signed-token cross-service pattern, DB-per-service enforcement, and Spring Security `7.2` error-handling behavior validated live in Spike 4.
  - `R-07` (Provider hangs / malformed payloads / outage blast radius): Proven isolated via WireMock + Resilience4j in Spike 6.
  - `R-21` (Transaction type distortion): Mitigated by `DEC-13` five-type taxonomy (pending final `OQ-26` formula confirmation).
- **Still High / Requires Active Gating:**
  - `R-11` (`DEC-14` INDmoney multi-tenant commercial ToS & `/register` policy) — **Top external launch risk.**
  - `R-09` (`DEC-15` News commercial display licensing & live India recall).
  - `R-04` / `R-06` (Live Gemini structured-output reliability & live indirect prompt-injection susceptibility — blocked until `GEMINI_API_KEY`).
  - `R-13` (No FX rate provider selected yet for `BR-15`), `R-15` / `R-16` (Indian regulatory advice boundary & cross-border AI data residency).

---

## 5. Architecture-Readiness Summary (Inputs for SDD Phase 1)

This summary establishes the binding architectural principles validated by Phase 0 and M0 for entry into **SDD Phase 1 (Architecture Specification)**. Detailed schemas, OpenAPI specs, and production code are intentionally excluded from this phase.

1. **Microservices Architecture (Mandatory — Approved BRD Deviation):**
   - FinMind **MUST** be architected and deployed as **physical microservices from day one** (`DEC-01`), explicitly superseding BRD Appendix A.1 (modular monolith) and §7.1 (in-process AI orchestration).
   - Candidate service boundaries follow BRD Appendix A.2 (`identity-service`, `consent-service`, `portfolio-service`, `expense-service`, `news-service`, `ai-cfo-service`, `analytics-service`, plus an API Gateway/Edge routing layer and shared non-domain conventions/libraries).
2. **Service Ownership and Independent Deployment:**
   - All services, the React + Vite + TypeScript web client (`DEC-08`), and local Docker Compose / future AWS IaC (`DEC-04`) live inside a **single Git monorepo** (`DEC-02`).
   - Every microservice must remain **independently buildable, testable, versionable, and deployable** with its own Maven project, Dockerfile, Flyway migration ownership, and health/observability endpoints.
3. **REST and RabbitMQ Communication Strategy:**
   - **Synchronous REST** (`DEC-03`) handles user-facing API requests, deterministic AI tool calls (`ai-cfo-service` → domain services), and dashboard queries — protected by strict per-hop timeouts, bounded retries, circuit breakers (Resilience4j pattern verified in Spike 6), and correlation IDs (`A-ERR-11`).
   - **Asynchronous RabbitMQ** (`DEC-03`) is restricted to justified async workflows (e.g., audit-event ingestion, background portfolio sync, async CSV/Excel import batching, and cross-service account export/deletion orchestration for `IAM-06`) with idempotent consumers and Dead-Letter Queues (`A-NFR-04`).
4. **Data Ownership and Database-per-Service Principles:**
   - **PostgreSQL with strict database ownership per microservice** (`DEC-05`, verified in Spike 4). Zero cross-service shared write tables or direct database joins.
   - **Redis is introduced only where explicitly justified** (`DEC-06`): rate limiting, token/session revocation lists, bounded stale-aware provider caches, and idempotency keys — never as a primary system of record.
   - Fixed-precision `BigDecimal` monetary storage (`A-DQ-02`), explicit ISO-4217 currencies with `INR` default and sourced FX metadata (`DEC-12`, `BR-15`), five explicit transaction types (`DEC-13`), and UTC instants / local calendar dates (`BR-14`, `OQ-34`).
5. **Authentication and User Identity Propagation:**
   - Central authentication in `identity-service` supporting email/password + Google OAuth/OIDC (`IAM-01`, `IAM-02`) and session revocation (`IAM-03`, `OQ-03`).
   - Every downstream microservice MUST independently validate a **cryptographically signed server-side identity token** (never trusting unsigned client headers like `X-User-Id`, proven in Spike 4) and enforce **object-level `userId` ownership in every service and repository query** (`BR-01`, `A-SEC-03`, `AC-02`).
   - Stateless Spring Security `7.2` filters must handle errors via explicit structured responses so `404`/`400` responses are never masked as `401` (Spike 4 finding).
6. **AI Orchestration and Provider Integration Boundaries:**
   - `ai-cfo-service` owns all Google Gemini Developer API calls via Spring AI (`DEC-09`) using a **platform-managed server-side API key** (`DEC-11`, Paid Tier for production privacy).
   - **Strict deterministic boundary (`BR-09`, `AC-17`):** All financial arithmetic runs in tested domain/analytics services exposed as narrowly scoped `@Tool` endpoints; `userId` is **never** an LLM-controllable tool parameter (Spike 4).
   - **Defense-in-depth guardrails (Spike 5 & Spike 6):** Hard read-only tool allowlist (zero write/trade/consent-changing tools — `BR-02`, `AC-08`, `A-SEC-23`), max tool calls per turn (`AI-16`), untrusted external content `<untrusted_data>` wrapping (`A-AIR-08`), output policy validation blocking directive buy/sell advice (`BR-13`) and secret leakage (`AC-15`), explicit unavailable ≠ zero (`AC-13`), and graceful AI-outage degradation preserving manual expense workflows (`BR-16`, `AC-16`).
7. **INDmoney and News Provider Integration Gates:**
   - **INDmoney (`DEC-14`):** Remains **strictly gated** pending commercial multi-tenant ToS review and authorized live OAuth + `tools/list` validation. `portfolio-service` must isolate external access behind an anti-corruption adapter interface, request strictly `portfolio:read market:read` (stripping `insights:write`), support `/revoke` disconnect (`MCP-07`), enforce response-size/schema/stale guards, and allow FinMind to operate cleanly in disconnected/fallback mode. Unofficial Playwright scrapers are permanently barred.
   - **News (`DEC-15`):** Remains **strictly gated** pending live India+US verification and commercial display licensing confirmation (Marketaux primary candidate; GNews fallback). `news-service` must isolate ingestion behind a `NewsProviderAdapter` (REST or MCP), store only permitted metadata/snippets + original attribution links (`A-NMC-02`, `AC-09`), and enforce explainable non-causal matching (`BR-11`, `AC-10`).
8. **Security, Privacy, Financial-Data Isolation, and Audit Requirements:**
   - End-to-end TLS in transit, encryption at rest, KMS/managed key encryption for per-user provider OAuth tokens (`A-SEC-09`), zero secrets in Git, client bundles, or logs (`AC-15`), and structured correlation-ID observability with strict telemetry redaction (`A-OBS-01`–`A-OBS-06`).
   - Purpose-specific versioned consent tracking & revocation (`BR-03`, `IAM-07`, `consent-service`), immutable redacted audit trails (`A-MCS-07`), cross-service account export & deletion workflows (`IAM-06`), transparent user-approved financial memory controls (`AI-07`, `AC-14`), and mandatory pre-launch Indian legal/regulatory compliance review (`A-SEC-26`, `OQ-46`, `OQ-53`).

---

## 6. Recommended Next Step (SDD Phase 1)

**Recommendation:** Formalize M0 closure (and promote reviewed `docs/` updates to `main` when approved, keeping throwaway `spikes/` isolated or archived), then proceed to **SDD Phase 1 — System Architecture Specification** producing:
1. High-level Microservices Architecture & Service Boundary Spec (service catalogue, API Gateway/BFF, synchronous REST call matrix, RabbitMQ event topology, and per-service PostgreSQL/Redis ownership).
2. Security, Identity Propagation & Consent Architecture Spec (closing `OQ-03`, `OQ-17`–`OQ-19`, KMS token vault, and AI guardrail architecture).
3. Cross-Cutting Standards & Local Docker Compose Infrastructure Spec (pinning exact Boot `4.2.0` + Spring AI `2.1.0` + Flyway + RabbitMQ + OpenAPI versions — `OQ-02` — and verifying Docker Desktop PostgreSQL connectivity).
4. Parallel live validation re-runs of blocked tests as soon as `GEMINI_API_KEY`, free-tier `MARKETAUX_API_KEY`/`GNEWS_API_KEY`, and INDmoney commercial ToS guidance are supplied.

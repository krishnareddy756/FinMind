# FinMind — Project Decision Register

| Field | Value |
|---|---|
| Source | Phase 0 BRD baseline (`FinMind_Business_Requirements_Document_v1.0.docx`), Phase 0 Sign-off & M0 Preparation directives (10 Dec 2026) |
| Status | **Active M0 Baseline — Final Architecture Approval Pending M0 Validation Results** |
| Last Updated | 10 Dec 2026 |

---

## 1. Status Legend and Governance Rules

| Status | Meaning |
|---|---|
| **Proposed (M0 Baseline)** | Directed as the working project baseline for M0 validation and preliminary design. Final architecture sign-off is explicitly held until M0 technical validation results are reviewed. |
| **Gated by M0** | Explicitly deferred; no provider or vendor selection is permitted until live M0 technical validation completes. |
| **BRD Deviation** | Explicitly departs from a recommendation in BRD v1.0. The BRD itself is **not** silently edited; the deviation, rationale, and downstream consequences are recorded here. |

---

## 2. Architecture and Project Decisions

| ID | Area | Decision | Status | BRD Alignment / Deviation | Related OQs & BRD Refs | Key Architectural Implications |
|---|---|---|---|---|---|---|
| <a id="dec-01"></a>DEC-01 | Deployment Architecture | **Adopt physical microservices from day one.** Do not use a modular monolith as the deployment architecture. | Proposed (M0 Baseline) · **BRD Deviation** | **Deviates from BRD Appendix A.1** (*"Start with a modular monolith"*) and **§7.1** (*"AI orchestration and business calculations run inside the Spring Boot application"*). Candidate boundaries remain aligned with BRD Appendix A.2 (`identity`, `consent`, `portfolio`, `expense`, `news`, `ai-cfo`, `analytics`). | Resolves [OQ-01](../requirements/open-questions.md#oq-01); impacts `A-TECH-08`, `A-ORC-03`, `R-12`, `I-10` | Requires API gateway/routing, inter-service authentication & server-side user identity propagation (`BR-01`, `AI-01`), distributed tracing (`A-OBS-05`), per-service CI/Docker configs, and cross-service orchestration for `IAM-06` export/deletion and `AI-06` multi-domain tool calls. |
| <a id="dec-02"></a>DEC-02 | Repository Layout | **Fresh monorepo** containing frontend, backend microservices, and infrastructure definitions. | Proposed (M0 Baseline) | Compatible with BRD (BRD did not mandate mono vs polyrepo). | Supports `A-NFR-09`, `A-TECH-06` | Enables atomic cross-service contract updates, shared OpenAPI/schema governance, unified CI pipelines, and a single local Docker Compose entrypoint. Isolated M0 spikes must stay segregated from production directories. |
| <a id="dec-03"></a>DEC-03 | Inter-Service Communication | **REST for synchronous communication** and **RabbitMQ for justified asynchronous communication**. | Proposed (M0 Baseline) · **Platform Addition** | REST matches BRD Appendix A; **RabbitMQ is an addition** not listed in BRD Appendix A. | Supports `A-NFR-04`, `BR-16`, `A-OBS-05` | Synchronous REST covers query/tool calls and user-facing reads with explicit timeouts/circuit breakers. RabbitMQ covers justified async flows only (e.g., audit events, async import processing, background portfolio sync, cross-service export/deletion). Requires idempotent consumers, DLQs, and correlation-ID propagation (`A-ERR-11`). |
| <a id="dec-04"></a>DEC-04 | Development & Hosting Strategy | **Local Docker-based development first; AWS deployment later.** | Proposed (M0 Baseline) | Aligned with BRD Appendix A (Docker + Docker Compose locally; AWS ECS Fargate + RDS + CloudWatch for cloud). | Partially resolves [OQ-04](../requirements/open-questions.md#oq-04); supports `A-TECH-06` | Local stack runs PostgreSQL, Redis, RabbitMQ, and microservices via Docker Compose. AWS region, staging/prod environments, KMS/Secrets Manager, budget, and Indian data residency remain open for `M10` (`OQ-04`). |
| <a id="dec-05"></a>DEC-05 | Primary Database & Data Ownership | **PostgreSQL with database ownership per service.** | Proposed (M0 Baseline) | Aligned with BRD §17 `BA-04` (PostgreSQL) and Appendix A (Flyway); applies DB-per-service ownership to support `DEC-01`. | Supports `BA-04`, `BR-01`, `A-DQ-01`–`A-DQ-07` | No cross-service direct table joins or shared write tables. Each microservice owns its schema and Flyway migrations. Cross-domain analytics (`DASH-*`, `AI-06`) must aggregate via service APIs or read projections, not shared DB queries. |
| <a id="dec-06"></a>DEC-06 | Caching & Ephemeral State | **Redis where justified.** | Proposed (M0 Baseline) | Aligned with BRD §17 `BA-04` and Appendix A. | Supports `A-NFR-01`, `A-SEC-05`, `MCP-05` | Use Redis selectively for rate limiting, session/revocation state (pending `OQ-03`), news/portfolio response caching (with explicit TTLs and stale labels), and idempotency keys — never as a system of record. |
| <a id="dec-07"></a>DEC-07 | Backend Runtime & Framework | **Java 21 and Spring Boot.** | Proposed (M0 Baseline) | Aligned with BRD Document Control and Appendix A. | Partially informs [OQ-02](../requirements/open-questions.md#oq-02); supports `A-TECH-01` | Exact Spring Boot, Spring Cloud (if any), and Spring AI compatible versions are **pinned after M0 Spike 1 & 2** (`OQ-02`). Local JDK verified as OpenJDK 21.0.12 LTS. |
| <a id="dec-08"></a>DEC-08 | Frontend Stack | **React, Vite, and TypeScript.** | Proposed (M0 Baseline) | Aligned with BRD Appendix A (also proposing Tailwind CSS + shadcn/ui, TanStack Query, Recharts). | Supports `A-TECH-05`, `A-UX-07` | Responsive web application first; backend APIs remain client-agnostic to support a future mobile app (`BA-02`, `A-TECH-09`). |
| <a id="dec-09"></a>DEC-09 | AI / LLM Platform | **Google Gemini through Spring AI.** | Proposed (M0 Baseline) | Aligned with BRD Document Control, §7.1, §17 constraint (`A-TECH-02`). No OpenAI key assumed. | Tested in M0 Spike 1; informs [OQ-02](../requirements/open-questions.md#oq-02), [OQ-13](../requirements/open-questions.md#oq-13) | Exact Gemini model, API endpoint path (Gemini Developer API via API key vs Vertex AI), structured-output reliability, tool-calling behaviour, latency, and token cost must be proven in **M0 Spike 1**. |
| <a id="dec-10"></a>DEC-10 | MCP Connectivity | **Spring AI MCP Client, subject to provider compatibility.** | Proposed (M0 Baseline) · **Conditional** | Aligned with BRD §1.1, §7.1, §8.1, Appendix A. | Tested in M0 Spike 2; informs [OQ-02](../requirements/open-questions.md#oq-02), [OQ-06](../requirements/open-questions.md#oq-06) | Compatibility with INDmoney MCP transport, authentication, and multi-tenant user scoping is **unverified**. Must not be treated as confirmed until M0 Spike 2 passes. |
| <a id="dec-11"></a>DEC-11 | Gemini Credential Ownership | **Platform-managed server-side API key.** | Proposed (M0 Baseline) | Resolves ambiguity in BRD §7.1 / §17 (*"The user's Gemini API key"*). | Resolves [OQ-14](../requirements/open-questions.md#oq-14), `I-08`; enforces `AC-15`, `A-SEC-08` | End users do not supply Gemini keys. Key lives strictly in server-side secret storage / env vars, never in source control, client bundles, or logs. Makes per-user rate limits and cost budgets (`OQ-45`) essential before launch. |
| <a id="dec-12"></a>DEC-12 | Reporting Currency & FX | **INR as default reporting currency, with explicit and sourced FX conversions.** | Proposed (M0 Baseline) | Aligned with BRD §4 (India focus), `IAM-04`, and `BR-15` (explicit currency + sourced FX rate & timestamp). | Partially resolves [OQ-12](../requirements/open-questions.md#oq-12); supports `BR-15`, `A-DQ-03` | Every monetary figure carries an explicit ISO 4217 currency code and fixed-precision `BigDecimal` representation (`A-DQ-02`). Default profile currency is `INR` (editable per `IAM-04`). **Still open:** selecting the sourced FX rate provider, refresh policy, and supported currencies list (`OQ-12`, `OQ-28`). |
| <a id="dec-13"></a>DEC-13 | Transaction Type Taxonomy | **Define five distinct transaction types:** `income`, `expense`, `transfer`, `refund`, and `investment_contribution`. | Proposed (M0 Baseline) | Extends and clarifies `EXP-01` (which left non-income/expense flows unspecified). | Resolves [OQ-25](../requirements/open-questions.md#oq-25), `R-21`; informs `OQ-26`, `DASH-03`, `DASH-04`, `EXP-08` | Prevents transfers between own accounts and SIP/investment contributions from distorting expense or savings calculations. **Still open (`OQ-26`):** exact formula treatment of `refund` (e.g., nets against expense vs income) and confirmation that `transfer` and `investment_contribution` are excluded from `savings = income - expenses` (`DASH-04`). |

---

## 3. External Integration Decisions (Gated by M0 Validation)

| ID | Area | Decision | Status | Related OQs & BRD Refs | Exit Condition to Decide |
|---|---|---|---|---|---|
| <a id="dec-14"></a>DEC-14 | Portfolio Provider (INDmoney MCP) | **Do not select or commit to INDmoney MCP** prior to live technical validation. | **Gated by M0 Spike 2** | [OQ-06](../requirements/open-questions.md#oq-06), [OQ-07](../requirements/open-questions.md#oq-07), `PORT-01`–`PORT-09`, `MCP-01`–`MCP-07`, `R-11` | Completion of `docs/validation/indmoney-mcp-spike.md` (planned in [m0-validation-plan.md](../validation/m0-validation-plan.md)) confirming live protocol compatibility, multi-tenant auth/consent viability, read-only tool schemas, rate limits, and commercial/ToS permissibility. |
| <a id="dec-15"></a>DEC-15 | Financial News Provider | **Do not select or commit to a financial news provider** (MCP or REST) prior to technical and licensing evaluation. | **Gated by M0 Spike 3** | [OQ-08](../requirements/open-questions.md#oq-08), [OQ-09](../requirements/open-questions.md#oq-09), `NEWS-01`–`NEWS-09`, `A-NMC-01`–`A-NMC-05`, `R-09` | Completion of `docs/validation/news-provider-evaluation.md` (planned in [m0-validation-plan.md](../validation/m0-validation-plan.md)) confirming India & US coverage, company/ticker search, publication timestamps, original source links, rate limits, and permissible metadata/summary storage licensing. |

---

## 4. Major Decisions Deferred Until After M0 Review

These decisions remain open and will be finalized during Architecture Design (post-M0) or prior to the roadmap module they block:

- **Pinned Spring Boot / Spring AI versions & Gemini model selection:** `OQ-02`, `OQ-13` (output of M0 Spike 1 & 2).
- **Authentication & inter-service identity propagation strategy:** `OQ-03` (elevated in priority by `DEC-01` physical microservices).
- **FX rate source & multi-currency aggregation policy:** remainder of `OQ-12`, `OQ-28`.
- **Exact savings/cash-flow rules for `refund`, `transfer`, `investment_contribution`:** `OQ-26`, `OQ-34`.
- **AI memory approval UX, evaluation quality thresholds, usage limits & legal advice boundary:** `OQ-42`, `OQ-44`, `OQ-45`, `OQ-46`.
- **Data retention, deletion, AWS residency, NFR SLOs & named approvers:** `OQ-04`, `OQ-05`, `OQ-21`, `OQ-22`, `OQ-50`, `OQ-53`.

# FinMind — System Context Architecture

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Status | **Proposed — Pending Product-Owner Architecture Review** |
| Date | 10 December 2026 |
| Governing Inputs | BRD v1.0, [Decision Register](../decisions/decision-register.md) (`DEC-01`–`DEC-15`), [M0 Final Report](../validation/m0-final-report.md) |

---

## 1. Purpose and System Scope

**FinMind** is a personal finance intelligence platform for working professionals (initially focused on India, supporting India and US market context). It consolidates read-only investment portfolio visibility, user-managed income/expense/budget tracking, attributed India and US financial news, and a conversational **AI CFO** powered by Google Gemini through Spring AI.

### Hard Product and Architectural Boundaries

| Boundary | Architectural Enforcement | Source |
|---|---|---|
| **Strictly read-only investing** | Zero trade, redemption, order placement, transfer, or account-mutation endpoints or AI tools anywhere in the platform. | BRD §1, `PORT-09`, `BR-02`, `AC-08` |
| **No automated buy/sell advice** | Educational explanations and grounded personal observations only; output policy guard blocks directive trade instructions; legal advice boundary reviewed before launch (`OQ-46`). | `AI-10`, `AI-12`, `BR-13`, `A-SEC-25` |
| **Deterministic financial calculations** | All monetary totals, cash flow, savings, allocations, and returns are computed in tested backend Java services (`BigDecimal`), never via LLM arithmetic. | `BR-09`, `AI-11`, `AC-17`, `A-TECH-03` |
| **Strict user financial isolation** | Every user accesses only their own data; downstream microservices independently validate signed identity tokens and scope every repository query by `userId`. | `BR-01`, `A-SEC-03`, `AC-02` |
| **No unrestricted AI database access** | `ai-cfo-service` never connects to other services' databases and exposes no SQL or arbitrary code-execution tools to Gemini. | `AI-16`, `A-TOOL-02`, `DEC-05` |
| **Graceful degradation (`BR-16`)** | Manual expenses, categories, budgets, CSV imports, and user profile remain fully operational when INDmoney, News, or Gemini are unavailable. | `BR-16`, `AC-16`, `A-ERR-01`–`03` |
| **Web first, mobile-ready APIs** | Responsive web SPA (`React + Vite + TypeScript`) is the initial client; versioned stateless REST APIs allow a future mobile client without backend redesign. | BRD §1, `BA-02`, `A-TECH-09` |

---

## 2. Actors and External Systems

### 2.1 Primary Users (BRD §4)
- **Working Professional:** Tracks income, expenses, transfers, refunds, investment contributions, budgets, and cash flow; imports CSV statements; asks the AI CFO spending and overview questions.
- **Long-Term Investor:** Authorizes read-only portfolio access (subject to provider gate `DEC-14`), inspects holdings/allocation/provenance, maintains a watchlist, and reads attributed India/US news.
- **Financially Curious User:** Asks the AI CFO plain-language educational explanations and cross-domain financial questions.

*(Note: No admin, advisor, or back-office operator persona is defined in BRD v1.0; administrative/support access posture remains tracked in [OQ-24](../requirements/open-questions.md#oq-24).)*

### 2.2 External Systems and Integration Status

| External System | Role | Protocol / Direction | Approval / Gate Status |
|---|---|---|---|
| **Google Identity (OAuth 2.0 / OIDC)** | Federated user sign-in (`IAM-02`) | HTTPS OAuth 2.0 / OIDC (`identity-service` ↔ Google) | Standard MVP integration |
| **Google Gemini Developer API** | LLM inference for AI CFO (`DEC-09`) using platform-managed server-side API key (`DEC-11`, Paid Tier for prod privacy) | HTTPS REST/gRPC via Spring AI (`ai-cfo-service` → Google) | **Approved direction; live model benchmark gated on `GEMINI_API_KEY` (`OQ-13`)** |
| **INDmoney MCP (`mcp.indmoney.com`)** | Read-only portfolio & market data (`PORT-*`, `MCP-*`) | HTTPS Streamable HTTP MCP + OAuth 2.1 PKCE (`portfolio-service` / `consent-service` ↔ INDmoney) | **GATED (`DEC-14`) — Unapproved pending commercial multi-tenant ToS & live `tools/list` (`OQ-06`, `OQ-07`)** |
| **Financial News Provider** *(Marketaux unapproved candidate; GNews fallback)* | India (NSE/BSE) & US (NYSE/NASDAQ) attributed news metadata/snippets (`NEWS-*`) | HTTPS REST or MCP behind `NewsProviderAdapter` (`news-service` → Provider) | **GATED (`DEC-15`) — Unapproved pending live India+US tests & commercial display ToS (`OQ-08`, `OQ-09`)** |
| **Sourced FX Rate Provider** *(Unselected)* | Explicit sourced INR/USD exchange rates & timestamps (`BR-15`, `DEC-12`) | HTTPS REST (`analytics-service` → FX Provider) | **PENDING (`OQ-12`) — Provider not yet selected** |
| **Transactional Email Provider** *(Local Mailpit; AWS SES/SMTP later)* | Email verification & single-use password-recovery links (`IAM-01`, `IAM-05`) | SMTP / HTTPS API (`identity-service` → Email Provider) | **PENDING prod vendor (`OQ-15`)** |
| **Future Account Aggregator / Bank Feed** *(Post-MVP `M11`)* | Consent-based automatic transaction retrieval (`EXP-11`) | TBD (`expense-service` extension point only) | **OUT OF MVP SCOPE (`OQ-16`)** |

---

## 3. System Context Diagram

```mermaid
flowchart TB
    subgraph Users["End Users (Browser / Future Mobile)"]
        WP["Working Professional / Investor<br/>(India-focused, India + US context)"]
    end

    subgraph Clients["Client Layer"]
        WEB["FinMind Responsive Web App<br/>(React + Vite + TypeScript)"]
        MOB["Future Mobile App<br/>(Post-MVP M11 — Same REST APIs)"]
    end

    subgraph Platform["FinMind Platform Boundary (Physical Microservices — DEC-01)"]
        FM["FinMind Microservices Platform<br/>(API Gateway + 7 Spring Boot 4.2 / Java 21 Services<br/>PostgreSQL per Service · Selective Redis · RabbitMQ)"]
    end

    subgraph ExternalApproved["External Identity, AI & Utility Services"]
        GOAUTH["Google OAuth 2.0 / OIDC<br/>(User Sign-In)"]
        GEMINI["Google Gemini Developer API<br/>(Platform Server Key · Paid Tier Prod)<br/>[Live Benchmark Pending GEMINI_API_KEY]"]
        EMAIL["Transactional Email Service<br/>(Dev: Mailpit · Prod: SES/SMTP — OQ-15)"]
    end

    subgraph ExternalGated["Gated / Pending External Financial Providers"]
        IND["INDmoney MCP Server<br/>(Read-Only: portfolio:read, market:read)<br/>[GATED — DEC-14 / OQ-06]"]
        NEWS["Financial News Provider<br/>(Candidate: Marketaux REST / GNews)<br/>[GATED — DEC-15 / OQ-08]"]
        FX["Sourced FX Rate Provider<br/>(INR/USD Rates + Timestamps)<br/>[PENDING — OQ-12 / BR-15]"]
    end

    WP ==>|"HTTPS (Browser)"| WEB
    WP -.->|"Future HTTPS"| MOB
    WEB ==>|"HTTPS REST (JSON + JWT)"| FM
    MOB -.->|"Future HTTPS REST"| FM

    FM ==>|"HTTPS OIDC"| GOAUTH
    FM ==>|"HTTPS (Spring AI · Server Key)"| GEMINI
    FM ==>|"SMTP / HTTPS (Verify & Reset)"| EMAIL

    FM -.->|"HTTPS Streamable HTTP MCP + OAuth 2.1<br/>(Strictly Read-Only · Gated)"| IND
    FM -.->|"HTTPS REST/MCP Adapter<br/>(Metadata + Attribution · Gated)"| NEWS
    FM -.->|"HTTPS REST<br/>(Sourced FX Rates · Pending)"| FX
```

**Legend:** `==>` Active browser-facing or standard external HTTPS boundary · `-.->` Gated, pending, or post-MVP external/client boundary.

---

## 4. Trust Boundaries

1. **Public Internet → Edge (`api-gateway`):** Untrusted browser traffic. Terminates TLS, enforces CORS and rate limits, mints `X-Correlation-Id`, validates JWT at the edge, and strips any forged client identity headers (`X-User-Id`, internal scopes).
2. **Internal Service Mesh / VPC (`api-gateway` ↔ Microservices):** Zero-trust verification — downstream services **never** trust raw network proximity or unsigned headers; every service independently verifies signed JWTs against `identity-service` JWKS (`ADR-007`).
3. **Platform → External Providers:** All external provider responses (INDmoney MCP payloads, News articles/snippets, Gemini model outputs) are treated as **untrusted external data** (`A-AIR-08`, `A-NMC-05`, `A-MCS-04`) subject to timeouts, response-size caps, schema validation, `<untrusted_data>` wrapping, and output policy checks.
4. **Secret Isolation Boundary:** `GEMINI_API_KEY`, JWT signing private keys, KMS keys, database credentials, and per-user provider OAuth tokens remain strictly server-side (`AC-15`), segregated by service ownership.

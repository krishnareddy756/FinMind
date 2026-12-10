# FinMind — External Integrations Architecture

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Status | **Proposed — External Providers Strictly Gated (`DEC-14`, `DEC-15`)** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-10](../decisions/decision-register.md#dec-10), [DEC-14](../decisions/decision-register.md#dec-14), [DEC-15](../decisions/decision-register.md#dec-15), [ADR-011](architecture-decisions.md#adr-011) |
| BRD References | §6.3, §6.5, §8 (`PORT-*`, `MCP-*`, `NEWS-*`, `A-MCS-*`, `A-NMC-*`, `A-AGG-*`, `BR-02`–`04`, `BR-11`, `BR-15`, `BR-16`) |

> [!WARNING]
> **Production Approval Gate:** Neither **INDmoney MCP** (`DEC-14`) nor **Marketaux / GNews** (`DEC-15`) is approved for production use. All external providers sit behind strict anti-corruption adapter boundaries so FinMind's core microservices remain decoupled from vendor selection, licensing outcomes, or protocol changes.

---

## 1. INDmoney MCP Integration Architecture (`PortfolioProviderAdapter` — GATED)

### 1.1 Anti-Corruption Adapter Boundary (`portfolio-service`)
- `portfolio-service` defines an internal **`PortfolioProviderAdapter`** port exposing strictly read-only operations:
  - `discoverCapabilities()` (`MCP-01` — returns versioned tool/field support matrix)
  - `fetchPortfolioSnapshot(userAccessToken)` (`PORT-02`–`PORT-05`, `MCP-04`)
  - `fetchHoldingDetails(userAccessToken, providerHoldingId)` (`PORT-06`)
  - `fetchMarketData(userAccessToken, instrumentIds)` (`PORT-07`)
- The concrete **INDmoney MCP Adapter** implements this port using Spring AI MCP Client (`spring-ai-starter-mcp-client:2.1.0` / `io.modelcontextprotocol.sdk:mcp-core:2.2.0`) over **Streamable HTTP** (`HttpClientStreamableHttpTransport`) pinned exclusively to the TLS-validated official endpoint `https://mcp.indmoney.com/mcp` (`A-MCS-03`).
- **Canonical Mapping (`MCP-04`, `BR-04`):** Maps provider payloads into canonical `PortfolioSnapshot`, `Holding`, `Instrument`, and `MarketDataPoint` records preserving original provider IDs, ISO-4217 currency, `valuationTime`, `retrievedAt`, `source`, and `delayClass` (`REAL_TIME`, `DELAYED`, `END_OF_DAY`, `UNKNOWN`). Missing fields (e.g., sector) remain explicitly `UNCLASSIFIED` / `null` — never fabricated (`PORT-02`, `PORT-05`, `BR-12`).

### 1.2 OAuth 2.1 Authorization, Read-Only Scopes and Token Boundary
Based on live public RFC 9728 / RFC 8414 metadata observed on `https://mcp.indmoney.com/` in [M0 Spike 2](../validation/indmoney-mcp-spike.md):
- **Authorization Flow Boundary (`consent-service`):** `consent-service` owns the OAuth 2.1 Authorization Code + PKCE (`S256`) handshake (`https://mcp.indmoney.com/authorize`, `/token`), user consent disclosure screen (`A-SEC-13`), versioned `ConsentRecord` persistence (`BR-03`), KMS envelope-encrypted token storage (`A-SEC-09`), and RFC 7009 token revocation (`https://mcp.indmoney.com/revoke`, `MCP-07`, `PORT-08`).
- **Mandatory Read-Only Scope Restriction (`MCP-03`, `BR-02`, `PORT-09`):**
  - Live metadata revealed INDmoney advertises `["portfolio:read", "market:read", "insights:write"]`.
  - `consent-service` and `portfolio-service` **MUST strip `insights:write`** and request strictly `portfolio:read market:read`.
  - `portfolio-service` applies an explicit startup **read-only MCP tool allowlist** blocking any write, trade, order, redemption, transfer, or unlisted tool (`AC-08`, Spike 2 `ReadOnlyMcpPolicy`).
- **Per-User Multi-Tenant Session Isolation (`A-MCS-01`):**
  - Never share one MCP transport session or token across users.
  - `portfolio-service` fetches a user's short-lived scoped access token on demand from `consent-service` (audited, active-consent verified) and injects it per outbound HTTP request via `McpSyncHttpClientRequestCustomizer` (`Authorization: Bearer <user_token>`).
  - `McpHttpClientAuthorizationErrorHandler` intercepts `401 Unauthorized` / expired consent, marks the connection `EXPIRED`, stops retries, and prompts the user to reconnect (`A-ERR-05`).

### 1.3 Unresolved Multi-Tenant & Commercial Risks (Gate `DEC-14`)
- **Unverified Commercial Multi-Tenant Terms (`OQ-06`, `R-11`):** `https://www.indmoney.com/mcp` returned a Cloudflare bot challenge to automated fetches and markets the server to personal AI clients (Claude). Human legal/partner review with INDmoney is mandatory before production onboarding.
- **Unverified Dynamic Client Registration (`POST /register`) Redirect Policy (`OQ-06`):** Unknown whether INDmoney allows FinMind's web callback URL or restricts `redirect_uris` to allowlisted hosts (e.g., `claude.ai`).
- **Unverified Live `tools/list` Capability Matrix (`OQ-07`, `OQ-10`, `OQ-35`–`37`):** Exact asset-class coverage (Indian stocks, US stocks, MFs, SIPs, liabilities), return fields, historical depth, and quotas remain unverified until authorized live Spike 2 Phase B execution.
- **Permanent Ban on Unofficial Scrapers:** Community Playwright browser-automation wrappers that capture OTP/MPIN/cookies are permanently prohibited (`BRD §8.3`, `A-AGG-04`).
- **Architectural Fallback Hook:** Because `portfolio-service` depends solely on `PortfolioProviderAdapter`, if INDmoney fails `DEC-14` legal/technical review, an alternative read-only adapter (e.g., SEBI-regulated Account Aggregator FIU partner, MFCentral CAS statement import, or approved broker OAuth API) can be plugged in without modifying `analytics-service`, `news-service`, `ai-cfo-service`, or the web client.

### 1.4 Disconnected, Stale and Unavailable States
- **Disconnected (`AC-13`, `BR-05`):** Returns `{status: "UNAVAILABLE", totalValue: null, holdings: []}` — **never `0.00`**. Dashboard and AI CFO remain functional for expenses and watchlist news (`BR-16`).
- **Outage / Timeout / Malformed Payload (`A-ERR-01`, `A-ERR-04`, Spike 6):** Protected by Resilience4j `TimeLimiter` + bounded `Retry` + `CircuitBreaker` + payload size/schema caps (`MaxSizeExceededException`). Falls back to last cached snapshot explicitly labelled `stale=true` with `retrievedAt`; partial provider payloads label missing sections explicitly (`A-ERR-04`).

---

## 2. Financial News Integration Architecture (`NewsProviderAdapter` — GATED)

### 2.1 Provider-Agnostic Adapter Boundary (`news-service`)
- `news-service` defines **`NewsProviderAdapter`** abstracting both REST APIs and MCP servers (BRD §1.1 explicitly permits documented REST APIs; M0 Spike 3 confirmed official MCP news servers inherit underlying REST licensing restrictions):
  - `fetchMarketFeed(region, market, since, limit)` (`NEWS-01`, `NEWS-06`)
  - `searchArticles(query, symbols, sector, topic, from, to, page)` (`NEWS-03`, `NEWS-06`)
- **Current Candidate Posture (`DEC-15` — Unapproved):**
  - **Primary Evaluation Candidate:** **Marketaux (REST)** (`4.15/5.00` in [Spike 3](../validation/news-provider-evaluation.md)) — native India (`country=in`, exchanges `NS`/`BO`) and US (`NYSE`/`NASDAQ`) entity tags with `match_score`, `highlights`, explicit `source`, UTC `published_at`, short `snippet` (`A-NMC-02`), and `similar[]` clustering (`NEWS-08`).
  - **Commercial Fallback Candidate:** **GNews (REST)** (`3.70/5.00`) — explicit commercial display rights on affordable paid Essential tier (`~€49.99/mo`), paired with FinMind's canonical `EntityAliasMap` (`OQ-11`).
  - **Deprioritized (M0 Live Evidence):** EODHD live `demo` returned full scraped copyrighted article bodies (`A-NMC-02` risk), lacked an explicit `publisher` field (`AC-09`), showed tangential ticker noise, and carries steep external-display licensing (`~$2,499/mo`). Alpha Vantage and Finnhub/Massive have weak India NSE/BSE news depth or personal-use self-serve restrictions.

### 2.2 Attribution, Timestamp Normalization and India/US Coverage
- **Attribution & Source Links (`NEWS-02`, `AC-09`):** Every stored and rendered `NewsArticle` must preserve `headline`, original `publisher` name/domain, UTC `publishedAt`, optional `eventAt` (where supplied), permitted short summary/snippet, and canonical original `sourceUrl`.
- **Timestamp & Recency Rules (`NEWS-07`, `BR-14`):** All timestamps normalized to UTC `Instant` at ingest and rendered in the user's profile time zone. Stories exceeding the PO-approved recency threshold (`OQ-41`) are never labelled "breaking".
- **India & US Normalization (`OQ-11`, `A-NMC-04`):** `news-service` maintains `EntityAliasMap` mapping canonical company identities across NSE (`INFY.NS`), BSE (`500209`), US ADRs/equities (`INFY` NYSE, `AAPL` NASDAQ), and ISINs so portfolio holdings and watchlist items match reliably without cross-exchange confusion.
- **Explainable Non-Causal Matching (`NEWS-05`, `BR-11`, `AC-10`):** Every matched article returns a structured `matchReason` (e.g., `"Matched ticker INFY (NSE) in holdings"` or `"Matched AAPL in watchlist"`) and `causalClaim = false`. Neither UI nor AI may claim an article caused a portfolio gain or loss.

### 2.3 Licensing, Caching and Untrusted-Content Hygiene (`A-NMC-01`–`05`, `R-09`)
- **Copyright Minimization (`A-NMC-02`, `A-NMC-03`):** Store ONLY provider-permitted metadata, short snippets/descriptions, and original outbound URLs — **never scrape or persist full copyrighted article text**.
- **Commercial Display Gate (`DEC-15`, `OQ-08`, `OQ-09`):** Live free-tier India+US recall tests AND written commercial display redistribution confirmation are required before selecting Marketaux (or GNews) for `M8`.
- **Quota Shielding:** Shared Redis caching + scheduled feed refresh in `news-service` prevents per-user page loads from exhausting upstream rate limits (`429`).
- **Prompt-Injection Hygiene (`A-NMC-05`, `A-AIR-08`):** Every news headline/snippet passed to `ai-cfo-service` is treated as untrusted external data and wrapped inside `<untrusted_data>` delimiters.

---

## 3. Secondary External Integration Boundaries

| Boundary | Owning Service | Current Status | Architectural Isolation Rule |
|---|---|---|---|
| **Sourced FX Rate Provider** | `analytics-service` (`FxRateProviderAdapter`) | **PENDING (`OQ-12`)** | Every INR/USD conversion stores `rate` (`BigDecimal`), `source`, and `effectiveAt` (`BR-15`). Until selected, mixed-currency totals display per currency without conversion. |
| **Transactional Email Provider** | `identity-service` (`EmailSender`) | **PENDING prod vendor (`OQ-15`)** | Local Docker Mailpit for dev; AWS SES/SMTP adapter for staging/prod. Strictly auth verification and recovery emails (`IAM-01`, `IAM-05`). |
| **Google OAuth 2.0 / OIDC** | `identity-service` | **Standard MVP (`IAM-02`)** | Verified OIDC ID token validation; account linking gated on verified email ownership (`OQ-18`). |
| **Future Automatic Bank/Transaction Aggregator** | `expense-service` (`TransactionIngestionSource` extension point) | **DEFERRED (`M11`, `EXP-11`, `OQ-16`)** | Reserved interface boundary only; **not built in MVP**. Requires dedicated legal/security/consent review (`A-AGG-01`–`04`) and never collects bank passwords/OTPs outside an approved regulated flow. |

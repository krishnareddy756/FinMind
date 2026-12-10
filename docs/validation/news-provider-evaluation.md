# FinMind — M0 Spike 3: Financial News Provider Evaluation (India & US)

| Field | Value |
|---|---|
| Spike ID | M0 Spike 3 (BRD Appendix B.1 #3) |
| Branch / Artifacts | `spike/m0-validation` · `docs/validation/news-provider-evaluation.md` |
| Date Executed | 10 December 2026 |
| Governing Decisions | [DEC-15](../decisions/decision-register.md#dec-15) *(Do not select a news provider prior to evaluation)* |
| BRD Refs & OQs | `NEWS-01`–`NEWS-09`, `A-NMC-01`–`A-NMC-05`, `BR-11`, `AC-09`, `AC-10`, `R-09`, `R-22` · `OQ-08`, `OQ-09`, `OQ-11`, `OQ-40` |
| **Overall Verdict** | **CONDITIONAL (Phase A Research & Live Unauthenticated Probes PASS; Phase B Authenticated India+US Live Verification BLOCKED on Free-Tier API Keys)** *(Shortlist and weighted recommendation produced; **no provider committed** until live India+US query quality and commercial redistribution terms are verified.)* |

---

## 1. Objective

Evaluate financial news **MCP servers** and **documented REST APIs** (both permitted under BRD §1.1) for India (NSE/BSE) and US (NYSE/NASDAQ) coverage, attribution metadata (`NEWS-02`), UTC publication/event timestamps (`NEWS-07`), holding/watchlist entity matching (`NEWS-05`, `AC-10`), commercial redistribution licensing (`A-NMC-01`–`A-NMC-03`, `R-09`), rate limits, and pricing — producing a weighted comparison matrix and evidence-backed next steps without premature vendor lock-in (`DEC-15`).

---

## 2. Work Completed

1. **Candidate Landscape Survey (7 providers across MCP & REST):** Evaluated **Marketaux (REST)**, **EODHD (REST + Official MCP)**, **Alpha Vantage (REST + Official MCP)**, **Massive / Polygon.io (REST + Official MCP)**, **NewsAPI.ai / Event Registry (REST)**, **GNews (REST)**, **NewsData.io (REST)**, and **Finnhub (REST)**.
2. **Live Unauthenticated MCP Metadata Probes:** Verified live OAuth 2.1 authorization-server metadata on `https://mcp.eodhd.com/.well-known/oauth-authorization-server` and `https://mcp.alphavantage.co/.well-known/oauth-authorization-server` (zero account authorization, zero cost).
3. **Live Unauthenticated Schema Probe (EODHD Public `demo` Token):** Executed a live HTTP GET against `https://eodhd.com/api/news?s=AAPL.US&limit=2&api_token=demo&fmt=json` (EODHD's official registration-free sample endpoint) to inspect real wire payload fields, copyright/full-text exposure, publisher attribution, and ticker relevance noise.
4. **Weighted Scoring & Commercial Licensing Analysis:** Built a 100-point weighted evaluation matrix focused on FinMind's India + US + commercial SaaS display constraints.

---

## 3. Commands Executed and Live Evidence

### 3.1 Commands executed
1. Credential availability check: `NEWSAPI_KEY`, `MARKETAUX_API_KEY`, `FINNHUB_API_KEY`, `ALPHAVANTAGE_API_KEY`, `EODHD_API_KEY` → all **`NOT SET`**.
2. Public MCP discovery & EODHD `demo` probe:
   - `curl.exe -s -i --max-time 10 "https://mcp.eodhd.com/.well-known/oauth-authorization-server"`
   - `curl.exe -s -i --max-time 10 "https://mcp.alphavantage.co/.well-known/oauth-authorization-server"`
   - `curl.exe -s --max-time 10 "https://eodhd.com/api/news?s=AAPL.US&limit=2&api_token=demo&fmt=json"`

### 3.2 Live empirical findings (10 Dec 2026)

1. **EODHD MCP (`https://mcp.eodhd.com`):** Returned `HTTP 200 OK` OAuth 2.1 metadata (`PKCE S256`, `refresh_token`, `/register`, `resource_indicators_supported: true`, `scopes_supported` includes `read:news`). Confirms MCP transport exists, **but inherits EODHD's underlying subscription & commercial licensing restrictions**.
2. **Alpha Vantage MCP (`https://mcp.alphavantage.co`):** Returned `HTTP 200 OK` OAuth 2.1 metadata (`PKCE S256`, `/register`, `scopes_supported: ["alphavantage:read"]`). Same licensing rule applies: MCP does not bypass commercial display restrictions.
3. **Critical Empirical Findings from Live EODHD News Response (`s=AAPL.US&limit=2&api_token=demo`):**
   - **Observed JSON keys:** `date`, `title`, `content`, `link`, `symbols`, `tags`, `sentiment`.
   - **Finding 1 — Missing explicit `publisher` field (`NEWS-02`, `AC-09` gap):** No dedicated publisher attribute exists. Both returned items linked to `https://finance.yahoo.com/...` while the body footer read `"This article was originally published at Insider Monkey"`. Inferring publisher from URL domain misattributes syndicated articles.
   - **Finding 2 — Full copyrighted article body text returned (`A-NMC-02` / `R-09` risk):** `content` contained complete multi-paragraph scraped article bodies including `"Story Continues"` and `"View Comments"` boilerplate. Storing `content` directly would violate BRD `A-NMC-02` (*"Prefer source URLs and metadata over storing full copyrighted article text"*).
   - **Finding 3 — Tangential relevance noise (`NEWS-05`, `AC-10` risk):** Querying `s=AAPL.US` returned articles headlined about *Cintas (CTAS)* and *Mastercard (MA)* because Apple was mentioned briefly in a portfolio recap — with no per-entity relevance `match_score` to filter primary vs incidental mentions.
   - **Finding 4 — No event time separate from publication time (`NEWS-07`):** Only ISO-8601 UTC `date` (`2026-12-09T22:51:48+00:00`) is provided.

---

## 4. Candidate Feature, Licensing and Pricing Comparison

| Provider | Protocol | India (NSE/BSE) Coverage | US (NYSE/NASDAQ) Coverage | Attribution & Timestamps (`NEWS-02`/`07`) | Native Entity / Ticker Matching (`NEWS-05`) | Commercial Display / Redistribution Licensing (`R-09`) | Indicative Pricing & Quotas *(Verify live before contracting)* |
|---|---|---|---|---|---|---|---|
| **Marketaux** | REST (`/v1/news/all`) | Native `country=in` + `exchange` (`NS`, `BO`) & ticker symbols *(live recall unverified)* | Strong (`NYSE`, `NASDAQ`) | `title`, `source` (publisher domain), ISO-8601 UTC `published_at`, short `description`/`snippet`, `url` (no full copyrighted body text — fits `A-NMC-02`); `similar[]` clustering (`NEWS-08`) | **Strongest documented:** `entities[]` with `symbol`, `name`, `exchange`, `country`, `industry`, **`match_score`**, `highlights`, entity sentiment | Free tier eval only. Paid tiers self-serve, but **public commercial customer-facing redistribution / mass display must be explicitly verified with Marketaux** (Custom/Enterprise SLA may be required). | Free (`~100 req/day`), Basic `$29/mo` (`2.5K/day`), Standard `$49/mo` (`10K/day`), Pro `$99/mo` (`25K/day`), Pro 50K `$199/mo`, Custom |
| **EODHD** | REST + **Official MCP** (`mcp.eodhd.com`) | Explicit `IN.NSE` / `IN.BSE` exchange suffixes *(live India recall unverified)* | Strong (`*.US`; live demo tested) | UTC `date`, `title`, `link`, **NO `publisher` field** (live demo gap); returns full scraped `content` (`A-NMC-02` risk) | Ticker `symbols[]` & `tags[]`, **no per-entity `match_score`** (tangential noise observed live) | Personal plans bar external display. Internal-use commercial (`~$399/mo`) **bars external display**. External user display requires **Enterprise tier (reported starting `~$2,499/mo`)**. | Personal `$19.99+/mo`; Internal Commercial `~$399/mo`; External Display Enterprise `~$2,499+/mo`; 5 API calls per news request |
| **GNews** | REST | Strong India English/business press reach (`country=in`) | Strong (`country=us`) | `title`, `description`, `publishedAt` (UTC), `url`, explicit `source.name` & `source.url` | **None** (keyword search only; requires custom FinMind company/ticker alias mapper) | Free tier non-commercial + **12-hour delay**. **Commercial use explicitly unlocked on paid Essential tier** (real-time, no delay). | Free (non-commercial, delayed); Essential `~€49.99/mo` (`~€39.99/mo` annual) |
| **NewsAPI.ai (Event Registry)** | REST | Strong (indexes ET, Moneycontrol, LiveMint, Reuters India) | Strong | `title`, `body` (truncated/snippet), `dateTimePub` (UTC), `url`, explicit `source` + **event clustering** (`NEWS-08`) | Semantic concepts/entities, **no native NSE/BSE ticker codes** (custom mapping needed) | Dev tier non-commercial + 24h delay. **Explicit commercial Business plan** (`99.95%` SLA). | Dev `$0` (100 req/day); Business `$449/mo` (250K req/mo); Advanced `$1,749/mo` |
| **NewsData.io** | REST | Broad India coverage (`country=in`, business category) | Broad (`country=us`) | `title`, `description`, `pubDate`, `link`, `source_id` / `source_name` | Keyword + category only; **no native stock tickers** | Free tier has **12-hour delay**. Paid commercial plans start `~$199.99/mo` (requires `"Powered by NewsData.io"` attribution unless contracted). | Free (12h delayed); Basic commercial `~$199.99/mo` |
| **Alpha Vantage** | REST + **Official MCP** (`mcp.alphavantage.co`) | Weak/sparse local NSE/BSE corporate news depth (US-skewed) | Strong (`NEWS_SENTIMENT`) | `title`, `source`, `time_published`, `summary`, `url`, `ticker_sentiment` | Strong US ticker relevance scores; weak Indian exchange ticker precision | Free (`25 req/day`) & standard paid tiers (`$49.99–$249.99/mo`) are **personal / non-commercial**; commercial display requires enterprise agreement. | Free (`25 req/day`); Paid personal `$49.99–$249.99/mo`; Commercial = custom enterprise |
| **Finnhub / Massive (Polygon)** | Finnhub: REST · Massive: REST + **Official MCP** | **Weak/absent** for India NSE/BSE retail news (heavily US-centric) | Very strong US (incl. Benzinga on Massive) | Complete US attribution & timestamps | Strong US ticker tagging; insufficient for India | Finnhub self-serve (`$49.99–$199.99/mo`) explicitly **Personal Use only** (Enterprise required for commercial display). Massive commercial/Benzinga requires paid commercial license. | Finnhub Enterprise = custom; Massive = tiered commercial + Benzinga add-on |

---

## 5. Weighted Comparison Matrix

Scoring scale: **1** (Poor / Disqualifying) to **5** (Excellent). Weights reflect FinMind's MVP priorities (`NEWS-01`, `NEWS-02`, `NEWS-05`, `R-09`).

| Criterion | Weight | Marketaux (REST) | GNews (REST) | NewsAPI.ai (REST) | EODHD (REST+MCP) | NewsData.io (REST) | Alpha Vantage (REST+MCP) | Finnhub / Massive |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **India (NSE/BSE) Coverage & Ticker Precision** | 20% | 4.0 *(unverified live)* | 3.5 *(keywords only)* | 3.5 *(keywords/NLP)* | 3.5 *(unverified live)* | 3.0 *(keywords only)* | 2.0 | 1.5 |
| **US (NYSE/NASDAQ) Coverage & Ticker Precision** | 15% | 4.5 | 3.5 | 4.0 | 4.5 | 3.5 | 4.5 | 4.5 |
| **Commercial Display Licensing Clarity & MVP Cost** | 25% | 3.5 *(verify ToS)* | **4.5** | 3.5 *($449/mo)* | 1.5 *(~$2.5K/mo ext.)* | 3.5 *($199/mo + attr.)* | 2.0 *(enterprise req.)* | 2.0 *(enterprise req.)* |
| **Attribution, UTC Timestamps & Copyright Hygiene (`A-NMC-02`)** | 15% | **4.5** | 4.5 | 4.5 | 2.0 *(no publisher + full body)* | 4.0 | 4.5 | 4.5 |
| **Holding/Watchlist Match Explainability (`NEWS-05`, `AC-10`)** | 15% | **5.0** *(`match_score` + highlights)* | 2.0 | 3.5 | 3.0 *(noisy symbols)* | 2.0 | 3.5 *(US only)* | 3.5 *(US only)* |
| **Protocol Readiness, Rate Limits & Ergonomics** | 10% | 4.0 *(clean REST)* | 4.0 *(clean REST)* | 4.0 *(clean REST)* | 4.5 *(REST + MCP)* | 3.5 | 4.0 *(REST + MCP)* | 4.5 |
| **Weighted Total (out of 5.00)** | **100%** | **4.15** | **3.70** | **3.80** | **2.95** | **3.25** | **3.15** | **3.05** |

---

## 6. Key Findings and Architectural Insight (MCP vs. REST)

1. **MCP does NOT solve news licensing or India coverage (`OQ-08`, `I-07`):** Live metadata probes confirmed official MCP servers exist for EODHD and Alpha Vantage, but they strictly mirror underlying API entitlements. Choosing a news provider solely because it exposes MCP would either fail India coverage (Alpha Vantage / Massive) or trigger prohibitive commercial external-display licensing + publisher/copyright flaws (EODHD).
2. **Adapter boundary is essential (`news-service`):** Under `DEC-01` and `DEC-03`, `news-service` should abstract ingestion behind a `NewsProviderAdapter` interface (supporting REST or MCP) and expose canonical, attributed, user-scoped news search/matching tools to `ai-cfo-service`. This decouples FinMind from any single vendor and allows a **dual-provider strategy** if no single vendor meets both India depth and commercial pricing.
3. **Summary provenance (`OQ-09`):** Providers like Marketaux, GNews, and NewsData.io return short publisher-attributed descriptions/snippets (not full copyrighted articles), which aligns directly with `A-NMC-02` and avoids scraping full text. Any AI-synthesised summary must remain clearly labelled as AI-generated (`BR-10`) with original publisher link (`NEWS-02`).

---

## 7. Recommendation and Limitations (Not Committed)

- **Recommended Primary Candidate for Live Phase B Testing:** **Marketaux (REST)** — highest weighted score (**4.15 / 5.00**) due to native India (`NS`/`BO`) + US (`NYSE`/`NASDAQ`) ticker tagging, per-entity `match_score` and `highlights` (ideal for `AC-10` explainability), explicit `source` + UTC `published_at`, short snippet format (`A-NMC-02`), and low entry pricing.
- **Recommended Secondary / Fallback Candidate for Live Phase B Testing:** **GNews (REST)** (for affordable, explicitly licensed commercial India + US coverage if Marketaux's India recall is weak or commercial display ToS is restrictive — paired with a FinMind-owned canonical ticker/company-name dictionary for `OQ-11`).
- **Explicit Limitation — Live Authenticated Verification BLOCKED:** Because no `MARKETAUX_API_KEY` or `GNEWS_API_KEY` is currently configured (and external account registration is held pending owner approval), **live India (`INFY`, `HDFCBANK`, `RELIANCE`) and US (`AAPL`, `MSFT`, `NVDA`) recall, latency, and rate-limit tests have NOT yet executed**. In accordance with `DEC-15` and M0 rules, **neither provider is committed yet**.

---

## 8. Verdict and Outstanding Decisions

- **Verdict:** **CONDITIONAL / BLOCKED on Phase B Live Verification** — Keep [DEC-15](../decisions/decision-register.md#dec-15) **GATED**.
- **To unblock Phase B live validation:**
  1. Approve registering free-tier developer keys (zero cost) for **Marketaux** (`MARKETAUX_API_KEY`) and optionally **GNews** (`GNEWS_API_KEY`) via local env vars so we can run live India (`INFY`, `HDFCBANK`, `RELIANCE`) + US (`AAPL`, `MSFT`, `NVDA`) recall, attribution, and matching accuracy tests (`T3.1`–`T3.5`).
  2. Confirm whether `BR-03` per-user consent applies to platform-level news feeds (`AS-01` / `OQ-08`), and review Marketaux's commercial display Terms of Service with legal/vendor sales before production `M8`.

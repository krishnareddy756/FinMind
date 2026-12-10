# FinMind — M0 Spike 2: INDmoney MCP Connectivity, Authentication and Tool Audit

| Field | Value |
|---|---|
| Spike ID | M0 Spike 2 (BRD Appendix B.1 #2) |
| Branch / Project | `spike/m0-validation` · `spikes/spike-02-indmoney-mcp` |
| Date Executed | 10 December 2026 |
| Governing Decisions | [DEC-10](../decisions/decision-register.md#dec-10), [DEC-14](../decisions/decision-register.md#dec-14) |
| BRD Refs & OQs | `PORT-01`–`PORT-09`, `MCP-01`–`MCP-07`, `BR-02`, `BR-03`, `BR-04`, `A-MCS-01`–`A-MCS-07`, `AC-06`–`AC-08`, `AC-15`, `AC-18` · `OQ-02`, `OQ-06`, `OQ-07`, `OQ-10`, `OQ-11`, `OQ-35`–`OQ-37` |
| **Overall Verdict** | **BLOCKED (CONDITIONAL — Protocol Promising, Auth & ToS Unverified)** *(Official hosted Streamable HTTP MCP server & OAuth 2.1 PKCE metadata verified live without account login; Spring AI `2.1.0` MCP Client / SDK `2.2.0` compatibility **PASSES** offline; **Live OAuth client registration, live `tools/list` discovery, payload capability matrix, and commercial multi-tenant ToS permissibility remain BLOCKED** pending explicit owner authorization and legal/INDmoney confirmation.)* |

---

## 1. Objective

Investigate INDmoney MCP official documentation, endpoint transport, OAuth/authentication architecture, supported scopes, Spring AI MCP Client compatibility, multi-tenant server-side feasibility, and Terms of Service constraints — strictly avoiding unsupported authentication workarounds, credential scraping, or unauthorized external account logins.

---

## 2. Work Completed

1. **Official vs. Unofficial Ecosystem Audit:** Distinguished INDmoney's **official first-party hosted MCP server** (`https://mcp.indmoney.com/mcp`) from **unofficial community Playwright browser-automation scrapers** published on GitHub/dev.to/mcp.so.
   - **Hard Rejection of Unofficial Scrapers:** Community wrappers that automate INDmoney web login (mobile/OTP/MPIN) via headless Playwright and store local cookie files are **explicitly rejected** under BRD §8.3 (*"Do not collect bank passwords, OTPs or authentication secrets outside an approved provider flow"*), INDmoney ToS anti-scraping rules, and M0 execution rules.
2. **Unauthenticated Live Public OAuth & Transport Discovery:** Probed public, zero-credential RFC 9728 (`/.well-known/oauth-protected-resource`), RFC 8414 (`/.well-known/oauth-authorization-server`), and unauthenticated `POST /mcp` handshake on `https://mcp.indmoney.com/` (zero account auth, zero cost).
3. **Official Documentation URL Inspection:** Checked `https://www.indmoney.com/mcp` (advertised in `service_documentation`); recorded Cloudflare bot-challenge gate (`403 Cf-Mitigated: challenge`) without attempting bypass.
4. **Spring AI MCP Client Compatibility Verification (`spikes/spike-02-indmoney-mcp`):** Built and tested an isolated Java 21 + Spring Boot `4.2.0` + Spring AI `2.1.0` + `spring-ai-starter-mcp-client` + `spring-boot-starter-oauth2-client` project, verified MCP Java SDK `2.2.0` Streamable HTTP & per-request customizer classes, and verified strict read-only scope/tool filtering against the real advertised INDmoney scopes.

---

## 3. Actual Environment and Verified Dependency Versions

| Component | Verified Version |
|---|---|
| JDK / Maven | OpenJDK `21.0.12+8-LTS` · Apache Maven `3.9.11` |
| Spring Boot | `4.2.0` (`spring-boot-starter-oauth2-client:4.2.0`, `spring-security-oauth2-client:7.2.0`) |
| Spring AI | `2.1.0` (`spring-ai-starter-mcp-client:2.1.0`, `spring-ai-mcp-annotations:2.1.0`) |
| MCP Java SDK | `io.modelcontextprotocol.sdk:mcp-core:2.2.0` |
| OAuth2 / OIDC SDK | `com.nimbusds:oauth2-oidc-sdk:11.38.2` |

### Verified MCP Java SDK `2.2.0` transport & security primitives (`jar tf mcp-core-2.2.0.jar`)
- `io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport` (matches INDmoney's Streamable HTTP endpoint).
- `io.modelcontextprotocol.client.transport.customizer.McpSyncHttpClientRequestCustomizer` / `McpAsyncHttpClientRequestCustomizer` (enables per-request injection of user-scoped `Authorization: Bearer <token>` without sharing a single global user session — `A-MCS-01`).
- `io.modelcontextprotocol.client.transport.customizer.McpHttpClientAuthorizationErrorHandler` (handles `401 Unauthorized` + `WWW-Authenticate` refresh/re-auth — `A-ERR-05`).
- `io.modelcontextprotocol.client.transport.MaxSizeExceededException` (built-in response-size cap — `A-MCS-05`).

---

## 4. Commands Executed

1. Unauthenticated public metadata & MCP handshake probe:
   - `curl.exe -s -i --max-time 15 "https://mcp.indmoney.com/.well-known/oauth-protected-resource"`
   - `curl.exe -s -i --max-time 15 "https://mcp.indmoney.com/.well-known/oauth-authorization-server"`
   - `curl.exe -s -i --max-time 15 -X POST "https://mcp.indmoney.com/mcp" -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream" -d '{"jsonrpc":"2.0","id":1,"method":"initialize",...}'`
   - `curl.exe -s -L --max-time 15 "https://mcp.indmoney.com/.well-known/oauth-protected-resource/mcp"`
   - `curl.exe -s -I -L --max-time 15 "https://www.indmoney.com/mcp"`
2. Isolated Spring AI MCP Client build & test:
   - `mvn -f spikes/spike-02-indmoney-mcp/pom.xml test`
3. MCP Java SDK transport class verification:
   - `jar tf "...\io\modelcontextprotocol\sdk\mcp-core\2.2.0\mcp-core-2.2.0.jar"`

---

## 5. Test Results

| Test Case | Status | Summary |
|---|---|---|
| Live RFC 9728 Protected Resource Metadata (`/.well-known/oauth-protected-resource` & `/mcp`) | **PASS** | HTTP `200 OK` JSON returned cleanly over HTTPS + HSTS (Cloudflare edge, no challenge). |
| Live RFC 8414 Authorization Server Metadata (`/.well-known/oauth-authorization-server`) | **PASS** | HTTP `200 OK` JSON revealing exact endpoints, PKCE `S256`, `refresh_token`, `/register`, `/revoke`, and **3 scopes**. |
| Live unauthenticated `POST /mcp` (`initialize`) | **PASS (Expected `401`)** | HTTP `401 Unauthorized` with RFC 9728 `WWW-Authenticate: Bearer error="invalid_token", resource_metadata="..."`. Confirms strict auth enforcement. |
| `IndmoneyMcpCompatibilityTest#springAiMcpClientAutoConfigLoadsOnSpringBoot42` | **PASS** | Spring Boot `4.2.0` + Spring AI `2.1.0` MCP Client auto-config booted cleanly. |
| `IndmoneyMcpCompatibilityTest#readOnlyScopeFilterStripsInsightsWriteFromIndmoneyAdvertisedScopes` | **PASS** | Confirmed `insights:write` is stripped from INDmoney's advertised scopes, leaving strictly `portfolio:read` and `market:read`. |
| `IndmoneyMcpCompatibilityTest#readOnlyAllowlistBlocksWriteOrUnlistedTools` | **PASS** | Confirmed allowlist + forbidden-verb policy blocks write and unlisted tools (`BR-02`, `PORT-09`). |
| `IndmoneyMcpCompatibilityTest#liveIndmoneyMcpToolsDiscoveryAndPayloadMapping` | **SKIPPED (BLOCKED)** | Intentionally disabled pending explicit owner approval for live OAuth registration/login and commercial multi-tenant ToS confirmation. |

**Maven summary:** `Tests run: 4, Failures: 0, Errors: 0, Skipped: 1` · `BUILD SUCCESS` (`24.345 s`).

---

## 6. Evidence (Live Sanitized Metadata Observed 10 Dec 2026)

### 6.1 RFC 9728 Protected Resource Metadata (`HTTP 200 OK`)
```json
{
  "resource": "https://mcp.indmoney.com/mcp",
  "authorization_servers": ["https://mcp.indmoney.com/"],
  "scopes_supported": ["portfolio:read", "market:read", "insights:write"],
  "bearer_methods_supported": ["header"]
}
```

### 6.2 RFC 8414 Authorization Server Metadata (`HTTP 200 OK`)
```json
{
  "issuer": "https://mcp.indmoney.com/",
  "authorization_endpoint": "https://mcp.indmoney.com/authorize",
  "token_endpoint": "https://mcp.indmoney.com/token",
  "registration_endpoint": "https://mcp.indmoney.com/register",
  "scopes_supported": ["portfolio:read", "market:read", "insights:write"],
  "response_types_supported": ["code"],
  "grant_types_supported": ["authorization_code", "refresh_token"],
  "token_endpoint_auth_methods_supported": ["client_secret_post", "client_secret_basic"],
  "service_documentation": "https://www.indmoney.com/mcp",
  "revocation_endpoint": "https://mcp.indmoney.com/revoke",
  "revocation_endpoint_auth_methods_supported": ["client_secret_post", "client_secret_basic"],
  "code_challenge_methods_supported": ["S256"]
}
```

### 6.3 Unauthenticated `POST https://mcp.indmoney.com/mcp` (`HTTP 401 Unauthorized`)
```http
HTTP/1.1 401 Unauthorized
www-authenticate: Bearer error="invalid_token", error_description="Authentication required", resource_metadata="https://mcp.indmoney.com/.well-known/oauth-protected-resource/mcp"
{"error": "invalid_token", "error_description": "Authentication required"}
```

### 6.4 Key architectural findings from live evidence
1. **Standard-compliant OAuth 2.1 + PKCE server:** INDmoney implements RFC 9728, RFC 8414, RFC 7591 (`/register`), RFC 7009 (`/revoke`), `S256` PKCE, `authorization_code` + `refresh_token`, and confidential client authentication (`client_secret_post` / `client_secret_basic`). This is **much stronger** than earlier desk-research fears that only a local scraper existed.
2. **CRITICAL SCOPE FINDING (`insights:write`):** Despite marketing descriptions calling INDmoney MCP "read-only", the live authorization server advertises **`insights:write`** alongside `portfolio:read` and `market:read`. Under `BR-02`, `PORT-09`, and `MCP-03`, FinMind **must explicitly request only `portfolio:read market:read`** and enforce client-side tool allowlisting.
3. **Revocation endpoint confirmed:** `https://mcp.indmoney.com/revoke` directly supports `PORT-08` and `MCP-07` token revocation upon user disconnect.

---

## 7. Limitations, Risks and Unverified Gaps

1. **Multi-tenant commercial Terms of Service (`OQ-06`, `R-11` — UNVERIFIED):** INDmoney markets `mcp.indmoney.com` for personal AI clients (Claude Desktop/Web). Public programmatic fetch of `https://www.indmoney.com/mcp` returned Cloudflare challenge (`HTTP 403`, `Cf-Mitigated: challenge`), so legal terms could not be fetched programmatically. **Human/legal review of `https://www.indmoney.com/mcp` and written confirmation from INDmoney** are required before assuming FinMind (a third-party commercial multi-tenant SaaS) is permitted to integrate.
2. **Dynamic Client Registration (`POST /register`) redirect-URI policy (`OQ-06` — UNTESTED):** Unknown whether `https://mcp.indmoney.com/register` accepts custom web-app `redirect_uris` (e.g., `https://app.finmind.example/api/v1/connections/indmoney/callback` or `http://localhost:8080/...`) or enforces an allowlist limited to Claude/ChatGPT domains. Not invoked during Wave 1 because registering an OAuth client / authorizing an external account requires explicit owner approval.
3. **Live `tools/list` schema & capability map (`MCP-01`, `OQ-07`, `OQ-10`, `OQ-11`, `OQ-35`–`OQ-37` — BLOCKED):** Exact tool names, JSON schemas, asset-class coverage (Indian stocks, US stocks, MFs, SIPs, gold, EPF, liabilities), return metrics (XIRR/P&L), sector classifications, valuation timestamps, delay classification, historical depth, and rate limits are **not yet verified live**. Blog descriptions (~14 tools) must **not** be treated as verified capability evidence.
4. **Alternative INDstocks API note:** Research indicates INDmoney's group entity **INDstocks** offers developer APIs (bearer token + TOTP + static IP whitelisting for algorithmic trading/portfolio), which have a different onboarding/compliance model and are **not** read-only OAuth consumer MCP — noted only as context, not recommended as a workaround.

---

## 8. Verdict and Outstanding Decisions

- **Verdict:** **BLOCKED (CONDITIONAL)** — Keep [DEC-14](../decisions/decision-register.md#dec-14) **GATED** (do not commit to INDmoney MCP for production `M6` yet).
  - **Passed:** Official hosted Streamable HTTP endpoint confirmed live; OAuth 2.1 PKCE / refresh / revoke metadata confirmed live; Spring AI `2.1.0` + MCP Java SDK `2.2.0` compatibility verified.
  - **Blocked:** Commercial multi-tenant ToS permissibility, `/register` redirect URI policy, and live `tools/list` + payload capability map.
- **Owner decisions required to unblock Phase B of Spike 2:**
  1. Review `https://www.indmoney.com/mcp` and INDmoney's Terms of Use in your browser (and contact INDmoney if commercial multi-tenant usage is unclear).
  2. Explicitly authorize whether we should execute a live RFC 7591 client-registration probe (`POST /register`) and interactive read-only (`portfolio:read market:read`) OAuth test with a test INDmoney account to generate the versioned Capability Matrix (`MCP-01` / `PAC-15`).
  3. If INDmoney ToS or `/register` restricts third-party platforms, confirm fallback portfolio strategy for `M6` (e.g., SEBI-regulated Account Aggregator / MFCentral CAS PDF/JSON import / broker OAuth partner APIs).

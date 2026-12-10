# FinMind — Public API Overview & Gateway Routing Specification

| Field | Value |
|---|---|
| SDD Phase | Phase 3 — API and Event Contract Specifications |
| Status | **Proposed — Pending Product-Owner & Security Review** |
| Date | 10 December 2026 |
| Edge Service | `api-gateway` (`spring-cloud-gateway:5.1.0` — stateless; zero PostgreSQL DB; Redis `gw:*` for rate limiting & JWKS/revocation check) |
| Base URL | `https://api.finmind.app/api/v1` *(local dev: `http://localhost:8080/api/v1`)* |
| Machine-Readable Specs | [contracts/openapi/](../../contracts/openapi/) (`common-components.v1.yaml` + 7 `public-*.v1.yaml` files) |

---

## 1. Gateway Routing & Exposure Boundary Table

`api-gateway` is the **sole public HTTP ingress** for the React/TypeScript web application (and future mobile app `A-TECH-09`).

| External Route Prefix | Target Microservice | Edge Auth Policy | Route Timeout | Rate-Limit Tier (Redis `gw:rl:*`) | Detailed Contract |
|---|---|---|---:|---|---|
| `GET /.well-known/jwks.json` | `identity-service` | **Public** | `2s` | Standard IP (`120/min`) | [identity-api.md](identity-api.md) |
| `/api/v1/auth/**` *(except `POST /auth/logout`)* | `identity-service` | **Public** *(login/register/reset/OAuth/refresh)* | `5s` | **Strict Brute-Force** (`10/min` per IP + per-account lockout `OQ-17`) | [identity-api.md](identity-api.md) |
| `POST /api/v1/auth/logout`, `/api/v1/me/**` | `identity-service` | **Authenticated JWT** | `5s` | Standard User (`60/min`) | [identity-api.md](identity-api.md) |
| `/api/v1/consents/**`, `/api/v1/connections/**` *(except OAuth callback state check)* | `consent-service` | **Authenticated JWT** *(OAuth callback validates signed state + session)* | `5s` | Sensitive Mutation (`30/min`) | [consent-api.md](consent-api.md) |
| `/api/v1/transactions/**`, `/api/v1/categories/**`, `/api/v1/budgets/**`, `/api/v1/expenses/**` | `expense-service` | **Authenticated JWT** | `5s` | Standard User (`120/min`) | [expense-api.md](expense-api.md) |
| `/api/v1/imports/**` | `expense-service` | **Authenticated JWT** | **`10s`** | Upload/Import (`15/min`) | [expense-api.md](expense-api.md) |
| `/api/v1/dashboard/**`, `/api/v1/analytics/**` | `analytics-service` | **Authenticated JWT** | `5s` | Standard User (`60/min`) | [analytics-api.md](analytics-api.md) |
| `/api/v1/portfolio/**`, `/api/v1/market-data/**` | `portfolio-service` | **Authenticated JWT** | `6s` | Standard User (`60/min`; `/refresh` `6/min`) | [portfolio-api.md](portfolio-api.md) |
| `/api/v1/news/**`, `/api/v1/watchlist/**` | `news-service` | **Authenticated JWT** | `5s` | Standard User (`60/min`) | [news-api.md](news-api.md) |
| `/api/v1/ai/**` | `ai-cfo-service` | **Authenticated JWT** | **`30s`** | **Tight AI Quota** (`15/min` burst at gateway + daily token/msg cap in `ai-cfo-service`, `OQ-45`) | [ai-cfo-api.md](ai-cfo-api.md) |
| **`/internal/**`, `/actuator/**`** | **BLOCKED AT EDGE** | **DENY ALL** | N/A | Returns `403 INTERNAL_ROUTE_FORBIDDEN` | [internal-service-apis.md](internal-service-apis.md) |

*(Note: Exact numeric rate-limit ceilings are proposed baselines subject to final Security/PO confirmation under `OQ-05` & `OQ-45`.)*

---

## 2. Mandatory Edge Gateway Security & Hygiene Pipeline

Every incoming browser request passes through this fixed filter order in `api-gateway`:
1. **Path Guard:** Immediately reject `/internal/**` and `/actuator/**` with `403 INTERNAL_ROUTE_FORBIDDEN`.
2. **Header Sanitization (Anti-Spoofing):** Unconditionally strip any client-supplied `X-User-Id`, `X-User-Roles`, `X-Email-Verified`, `X-Internal-Service`, `X-Internal-*`, and untrusted proxy headers before forwarding (`ADR-007`, Spike 4).
3. **Correlation & Tracing:** Preserve valid client `X-Correlation-Id` (UUIDv4) or mint a fresh UUIDv4; initialize W3C `traceparent`; echo `X-Correlation-Id` on every response (`A-ERR-11`).
4. **CORS & Response Security Headers:** Allowlist configured web SPA origin(s) only; attach `Strict-Transport-Security`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, and `Cache-Control: no-store` on all financial/auth JSON responses.
5. **Edge JWT Pre-Verification (Protected Routes):** Verify `Authorization: Bearer <jwt>` signature, `iss`, `aud` (`finmind-api`), and `exp` against cached `identity-service` JWKS, and check Redis `id:rev:<jti>` for immediate logout revocation (`IAM-03`). Downstream microservices **independently re-verify** the JWT (`ADR-007`).
6. **Tiered Redis Rate Limiting (`A-SEC-05`):** Enforce per-IP/per-user token buckets; return `429 RATE_LIMIT_EXCEEDED` with `Retry-After` on overflow. On Redis degradation, non-AI routes use conservative local fallback while `/api/v1/ai/**` fails conservatively to protect `GEMINI_API_KEY` spend (`OQ-45`).

---

## 3. Public REST API Endpoint Inventory Summary

| # | Owning Service | Public Endpoints (`/api/v1/`) | OpenAPI 3.1 Specification | Detailed Spec Doc |
|---:|---|---:|---|---|
| 1 | `identity-service` | **18** *(+1 JWKS discovery)* | [public-identity.v1.yaml](../../contracts/openapi/public-identity.v1.yaml) | [identity-api.md](identity-api.md) |
| 2 | `consent-service` | **9** | [public-consent.v1.yaml](../../contracts/openapi/public-consent.v1.yaml) | [consent-api.md](consent-api.md) |
| 3 | `expense-service` | **24** | [public-expense.v1.yaml](../../contracts/openapi/public-expense.v1.yaml) | [expense-api.md](expense-api.md) |
| 4 | `analytics-service` | **8** | [public-analytics.v1.yaml](../../contracts/openapi/public-analytics.v1.yaml) | [analytics-api.md](analytics-api.md) |
| 5 | `portfolio-service` | **9** | [public-portfolio.v1.yaml](../../contracts/openapi/public-portfolio.v1.yaml) | [portfolio-api.md](portfolio-api.md) |
| 6 | `news-service` | **10** | [public-news.v1.yaml](../../contracts/openapi/public-news.v1.yaml) | [news-api.md](news-api.md) |
| 7 | `ai-cfo-service` | **16** | [public-ai-cfo.v1.yaml](../../contracts/openapi/public-ai-cfo.v1.yaml) | [ai-cfo-api.md](ai-cfo-api.md) |
| **Total** | **7 Domain Services (via `api-gateway`)** | **94 public endpoints** *(+1 JWKS)* | **7 Public + 1 Common YAML** | *Zero write/trade investment endpoints (`BR-02`)* |

---

## 4. BRD User Journey to Public API Mapping (BRD §9)

| User Journey | Public Endpoint Sequence | Fault-Isolation Guarantee |
|---|---|---|
| **9.1 New User Onboarding** | `POST /auth/register` → `POST /auth/verify-email` → `GET/PATCH /me/profile` → *(optional)* `POST /consents` or skip → `GET /dashboard/overview` | Works end-to-end with zero external providers connected (`BR-16`). |
| **9.2 Connect Investment Data** *(Gated `DEC-14`)* | `GET /portfolio/capabilities` → `POST /consents` → `POST /connections/indmoney/initiate` → `GET /connections/indmoney/callback` → `GET /connections/indmoney/status` → `GET /portfolio/summary` → `DELETE /connections/indmoney` | Strictly read-only scopes (`insights:write` stripped); disconnect stops calls immediately (`AC-07`). |
| **9.3 Add & Import Expenses** | `GET /categories` → `POST /transactions` OR `POST /imports` → `PUT /imports/{id}/mapping` → `GET /imports/{id}/preview` → `POST /imports/{id}/commit` → `GET /imports/{id}/rejections` | Zero runtime calls to INDmoney, News, or Gemini (`AC-16`); preview never pollutes totals (`BR-07`). |
| **9.4 Ask AI CFO About Spending** | `POST /ai/conversations` → `POST /ai/conversations/{id}/messages` → `GET /ai/conversations/{id}/messages` | Server-side JWT propagation; deterministic math via `expense-service` & `analytics-service` (`BR-09`, `AC-17`). |
| **9.5 Ask AI CFO About Holdings & News** | `POST /ai/conversations/{id}/messages` (multi-tool read-only synthesis) → optional `POST /ai/memory/{id}/approve` | Citations + UTC timestamps + non-causal news + non-advice guardrails (`BR-10`–`13`, `AC-10`–`13`). |

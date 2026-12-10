# FinMind — Frontend Engineering Standards & Architecture Blueprint (React + Vite + TypeScript)

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(Blueprint only — zero `.tsx`/`.ts` implementation files created yet)* |
| Stack Baseline | React `19.3.x` · Vite `8.4.x` · TypeScript (`5.9.x` / `7.0.x` verified in M1) · Tailwind CSS · shadcn/ui (Radix) · TanStack Query `5.108.x` · React Router · React Hook Form + Zod · Recharts |
| Governing Decisions | [DEC-08](../decisions/decision-register.md#dec-08), `A-UX-01`–`08`, `A-NFR-07`, `A-NFR-08`, `AC-15` |

---

## 1. Feature-Based Project Structure (`frontend/`)

```text
frontend/
├── index.html
├── package.json
├── vite.config.ts                      # Dev proxy /api/v1 -> http://localhost:8080 (api-gateway)
├── tsconfig.json                       # strict: true, noUncheckedIndexedAccess: true, exactOptionalPropertyTypes: true
├── src/
│   ├── main.tsx                        # App bootstrap, QueryClientProvider, AuthProvider, ErrorBoundary
│   ├── app/
│   │   ├── router.tsx                  # Route definitions, ProtectedRoute, PublicOnlyRoute, lazy route splitting
│   │   └── layout/                     # Responsive AppShell (Desktop sidebar + Mobile bottom nav per A-UX-01/07)
│   ├── shared/
│   │   ├── api/
│   │   │   ├── generated/              # TypeScript types generated from contracts/openapi/public-*.v1.yaml (openapi-typescript)
│   │   │   ├── httpClient.ts           # Typed fetch wrapper: Bearer injection, X-Correlation-Id, single-flight 401 refresh, RFC 9457 ProblemDetail parser
│   │   │   └── queryKeys.ts            # Centralized TanStack Query key factory
│   │   ├── components/
│   │   │   ├── ui/                     # Accessible Radix/shadcn primitives (Button, Dialog, Table, Tabs, Toast)
│   │   │   ├── states/                 # Standardized LoadingSkeleton, EmptyState, StaleBanner, PartialDataNotice, UnavailableCard, ErrorCallout (A-UX-02)
│   │   │   └── financial/              # MoneyDisplay (decimal-string formatter, never float!), FreshnessBadge, CurrencyTag, CalculationDisclosurePopover
│   │   ├── hooks/                      # useCurrencyFormatter, useCorrelationToast, useCursorPagination
│   │   └── utils/                      # Locale-aware INR/USD formatting (en-IN Lakhs/Crores via Intl.NumberFormat), UTC->user TZ date formatting
│   └── features/                       # Vertical domain slices (zero cross-feature internal imports)
│       ├── auth/                       # Sign-in, Sign-up, Email verify, Password reset, Google OIDC callback, AuthContext
│       ├── onboarding/                 # Journey 9.1 guided setup (Profile prefs -> Optional provider connect or skip)
│       ├── dashboard/                  # Overview, Cash Flow, Savings, Trends, Allocation, Net Worth (PARTIAL badge)
│       ├── expenses/                   # Transactions table/CRUD, Categories, Budgets, Two-step CSV/XLSX Import Wizard, Export
│       ├── portfolio/                  # Connection status, Capabilities, Summary, Holdings table/detail, Allocation, Market data
│       ├── news/                       # India/US Feed, Search, Filters, Relevant non-causal matches, Watchlist, Bookmarks
│       ├── ai-cfo/                     # Chat workspace, Conversation sidebar, Citations/Fact-Calc labels, Memory Review & Approval panel, Usage quota bar
│       └── settings/                   # Profile, Active Sessions, Consents & Connections, AI Memory controls, IAM-06 Export & Delete
└── e2e/                                # Playwright responsive (desktop + mobile) & axe-core WCAG 2.2 AA suites
```

---

## 2. Authentication, Token Handling & Zero-Secret Security (`ADR-007`, `AC-15`, `OQ-03`)

1. **Token Storage Security Posture:**
   - **Access JWT:** Held **strictly in React memory** (module-scoped Auth store) — **NEVER written to `localStorage` or `sessionStorage`** (mitigates XSS token exfiltration).
   - **Refresh Token:** Delivered by `identity-service` as `HttpOnly; Secure; SameSite=Strict` cookie (`credentials: 'include'` on `/api/v1/auth/refresh` — pending final Security sign-off in `OQ-03`).
   - **Single-Flight Silent Refresh:** `httpClient.ts` intercepts `401 UNAUTHORIZED` once per burst, queues concurrent requests behind a single `POST /api/v1/auth/refresh` promise, retries with the new access token, or redirects cleanly to `/login` on `401 TOKEN_REVOKED` / `REFRESH_TOKEN_REUSE_DETECTED`.
2. **Zero Secrets in Frontend (`AC-15`):** Only public non-secret Vite env vars (`VITE_API_BASE_URL`, `VITE_GOOGLE_CLIENT_ID`) exist in `.env`. `GEMINI_API_KEY`, INDmoney OAuth client secrets, and news keys NEVER touch `frontend/`.
3. **Never Trust Client Precision (`A-DQ-02`):** Monetary amounts arrive as exact decimal strings (`"125430.5000"`). `MoneyDisplay` formats strings safely without running JS floating-point arithmetic on totals; all calculations come from backend APIs (`BR-09`).

---

## 3. State Management, Data Fetching & Financial UI State Patterns (`A-UX-02`–`06`)

1. **Server State vs UI State:**
   - **Server state:** Managed 100% by **TanStack Query** (`staleTime` tuned per domain: `30s` expenses/budgets, `60s` dashboard/news, `0` consent/sessions). Mutations invalidate affected query keys and handle `409 OPTIMISTIC_LOCK_CONFLICT` with a reload prompt.
   - **Client/UI state:** Minimal React Context for `AuthSession` and `UserPreferences` (`locale`, `timeZone`, `preferredCurrency`); URL search parameters (`useSearchParams`) store active dashboard date ranges (`DASH-06`), expense filters, and news filters so views are shareable and consistent across widgets.
2. **Forms & Validation:** `react-hook-form` + `zod` schemas mirror OpenAPI 3.1 field constraints (positive decimal regex, ISO date, max lengths, 4,000-char AI prompt cap) and map server `ProblemDetail.fieldErrors[]` directly onto individual form inputs.
3. **Mandatory Six-State Financial UI Contract (`A-UX-02`):**
   Every financial widget and page implements explicit, non-misleading visual components:
   - **`LOADING`:** Accessible skeleton (`aria-busy="true"`).
   - **`EMPTY` (`dataStatus: "EMPTY"`):** Welcoming zero-record guidance with CTA (e.g., *"Add your first expense"*).
   - **`STALE` (`dataStatus: "STALE"`):** Amber warning banner showing exact `retrievedAt` timestamp (`A-ERR-01`).
   - **`PARTIAL` (`dataStatus: "PARTIAL"` / `completenessStatus: "PARTIAL"`):** Inline info badge listing `missingCategories[]` or `failedSources[]` (`BR-05`, `AI-15`).
   - **`UNAVAILABLE` (`dataStatus: "UNAVAILABLE"`):** Neutral card showing `"Data unavailable"` / `"Connect INDmoney"` (or `"Provider gated pending approval"`) — **NEVER renders `₹0.00` for `null` totals (`AC-13`)!**
   - **`ERROR`:** Actionable RFC 9457 error callout with copyable `correlationId` (`A-ERR-11`) and retry button when `retryable === true`.
4. **Accessibility & Responsive Design (`A-NFR-07`, `A-UX-04`–`07`):**
   - **WCAG 2.2 AA compliance:** Keyboard-navigable Radix primitives, visible focus rings, `4.5:1` contrast, `aria-live="polite"` for AI responses and error toasts, and **never using colour alone** to denote gain/loss or budget overrun (`+`/`-` signs + arrow icons + text labels per `A-UX-06`).
   - **Accessible Charts (`A-UX-04`):** Every Recharts chart provides a paired screen-reader summary/data-table toggle, explicit currency, date range, and freshness caption (`A-UX-03`).

---

## 4. Screen-to-Public-API Contract Mapping (`A-UX-01`, `A-UX-08`)

| Primary Nav / Screen | Feature Slice | Public `/api/v1/` Endpoints Consumed |
|---|---|---|
| **Auth & Recovery** (`/login`, `/register`, `/verify-email`, `/reset-password`, `/auth/google/callback`) | `auth/` | `POST /auth/{register,login,refresh,logout,verify-email,verify-email/resend,password-reset/request,password-reset/confirm,oauth/google}` |
| **Onboarding Wizard** (`/onboarding` — Journey 9.1) | `onboarding/` | `GET/PATCH /me/profile`, `GET /connections`, optional `POST /consents` + `/connections/indmoney/initiate` |
| **Overview Dashboard** (`/overview`) | `dashboard/` | `GET /dashboard/{overview,cash-flow,savings,trends,allocation,net-worth}`, `GET /analytics/fx-rates` |
| **Portfolio** (`/portfolio`, `/portfolio/holdings/:id`) | `portfolio/` | `GET /portfolio/{connection-status,capabilities,summary,holdings,holdings/{id},allocation,snapshots}`, `POST /portfolio/refresh`, `GET /market-data/{instrumentId}` |
| **Expenses & Budgets** (`/expenses`, `/expenses/import`, `/budgets`) | `expenses/` | `CRUD /transactions`, `GET /transactions/export`, `GET /expenses/{summary,breakdown}`, `GET /analytics/spending-comparison`, `CRUD /categories`, `CRUD /budgets`, `GET /budgets/status`, `/imports/**` (upload, mapping, preview, commit, rejections) |
| **Financial News** (`/news`, `/news/watchlist`, `/news/bookmarks`) | `news/` | `GET /news`, `/news/search`, `/news/relevant`, `/news/{articleId}`, `GET/POST/DELETE /watchlist`, `GET/POST/DELETE /news/bookmarks` |
| **AI CFO Workspace** (`/ai-cfo`) | `ai-cfo/` | `CRUD /ai/conversations`, `POST/GET /ai/conversations/{id}/messages`, `PATCH .../feedback`, `GET/POST/PATCH/DELETE /ai/memory`, `POST /ai/memory/{id}/approve`, `GET/PATCH /ai/memory/settings`, `GET /ai/usage` |
| **Settings, Security & Data Rights** (`/settings/*`) | `settings/` | `GET/PATCH /me/profile`, `POST /auth/oauth/google/link`, `GET/DELETE /me/sessions`, `GET/POST/DELETE /consents`, `GET /consents/history`, `GET/DELETE /connections/{provider}`, `POST/GET /me/export-requests`, `POST /me/deletion-requests` |

---

## 5. Frontend Testing Strategy

- **Unit & Component Tests (`Vitest` + `@testing-library/react` + `MSW`):** Test `MoneyDisplay` decimal-string formatting, all 6 financial UI states (`EMPTY`/`STALE`/`PARTIAL`/`UNAVAILABLE` never showing `₹0` for `null`), CSV import wizard preview/duplicate resolution flow, AI citation & memory approval flows, and `httpClient` single-flight refresh.
- **Contract Type Sync (`openapi-typescript`):** CI verifies `src/shared/api/generated/` matches `contracts/openapi/public-*.v1.yaml` with zero drift.
- **End-to-End & Accessibility (`Playwright` + `@axe-core/playwright`):** Automated desktop (`1280×800`) and mobile (`390×844`) journeys covering onboarding, manual expenses, CSV import, dashboard partial state, news attribution, AI CFO chat/memory controls, and WCAG 2.2 AA zero-critical-violation assertions.

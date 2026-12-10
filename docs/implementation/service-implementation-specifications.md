# FinMind — Per-Service Implementation Specifications (All 8 Microservices)

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(Specifications only — ZERO Java classes created yet)* |
| Services Covered | All **8** approved physical microservices (`DEC-01` / `ADR-002`): `api-gateway`, `identity-service`, `consent-service`, `expense-service`, `analytics-service`, `portfolio-service`, `news-service`, `ai-cfo-service` |
| Governing Standards | [Monorepo Structure](monorepo-structure.md) · [Backend Engineering Standards](backend-engineering-standards.md) · [Public & Internal API Contracts](../api-contracts/public-api-overview.md) |

---

## 1. `api-gateway` (Port `8080` · Edge Proxy · Reactive WebFlux · Zero DB · Redis `gw:*`)

| Layer / Aspect | Implementation Blueprint |
|---|---|
| **Package Root** | `com.finmind.gateway` (`config/`, `filter/`, `security/`, `error/`) |
| **Web Stack** | `spring-cloud-starter-gateway-server-webflux` (`5.1.0` on Netty `4.2.20`) + `spring-boot-starter-data-redis-reactive` |
| **Controllers / Routes** | Zero domain controllers. Declarative route locator mapping `/api/v1/**` + `/.well-known/jwks.json` to the 7 downstream services with explicit route timeouts (`5s` standard, `10s` imports, `30s` AI). Hard deny filter blocking `/internal/**` and `/actuator/**` → `403 INTERNAL_ROUTE_FORBIDDEN`. |
| **Global Filters (Ordered)** | `1. InternalPathBlockFilter` → `2. ForgedHeaderStripFilter` (removes `X-User-Id`, `X-User-Roles`, `X-Internal-*`) → `3. CorrelationIdFilter` (mints/echoes `X-Correlation-Id` + W3C `traceparent`) → `4. RedisRateLimiterFilter` (`gw:rl:*`) → `5. EdgeJwtAndRevocationFilter` (validates JWT via cached JWKS + checks Redis `id:rev:<jti>`). |
| **Domain / DB / Flyway** | **None.** Zero JPA/PostgreSQL dependencies (enforced by ArchUnit). |
| **Security & CORS** | Explicit allowed SPA origins, `HSTS`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store` on `/api/v1/**`. |
| **Exception Handling** | Custom `ErrorWebExceptionHandler` emitting RFC 9457 `ProblemDetail` (`application/problem+json`) with `correlationId` for `401`, `403`, `429`, `503`, `504`. |
| **Observability** | Reactive Micrometer + OpenTelemetry propagation, route latency histograms, rate-limit drop counters, redacted access logs. |
| **RabbitMQ** | None by default (reads Redis `id:rev:<jti>`); optional consumer of `identity.session.revoked.v1` only if Redis decoupling is ever enabled. |
| **Testing Boundaries** | `WebTestClient` + WireMock downstream stubs + Testcontainers Redis: verify route forwarding, `/internal/**` `403` block, forged `X-User-Id` stripping, `429` rate limiting, `401 TOKEN_REVOKED` denylist check, and route-level fault isolation. |

---

## 2. `identity-service` (Port `8081` · `identity_db` · Redis `id:*` · Layer 1)

| Layer / Aspect | Implementation Blueprint |
|---|---|
| **Package Root** | `com.finmind.identity` (`api/`, `application/`, `domain/`, `infrastructure/{persistence,client,messaging,cache,security,email}/`) |
| **Controllers** | `JwksController` (`/.well-known/jwks.json`), `AuthController` (`10` `/api/v1/auth/**` endpoints), `ProfileController` (`/api/v1/me/profile`), `SessionController` (`/api/v1/me/sessions/**`), `DataRightsController` (`/api/v1/me/{export,deletion}-requests/**`), `InternalUserPreferencesController` (`GET /internal/v1/users/me/preferences`). |
| **Application Services** | `RegistrationService`, `AuthenticationService`, `TokenIssuanceService` (RS256/ES256 JWT + rotating refresh families + reuse detection), `GoogleOidcAuthService` (verified linking `OQ-18`), `ProfileService`, `AccountRecoveryService`, `DataRightsSagaCoordinator` (tracks `data_rights_service_tasks` across 6 services). |
| **Domain Models** | `User`, `UserProfile` (1:1, `INR` default), `AuthIdentity`, `RefreshSession`, `VerificationToken` (SHA-256 hash only), `DataRightsRequest`, `DataRightsServiceTask`. |
| **Repositories** | Spring Data JPA repositories on `identity_db` (`9` tables incl. `outbox_events`, `processed_events`), strictly scoped by `userId`. |
| **Infrastructure Adapters** | `EmailSender` port (`SmtpEmailSender` → Mailpit local / AWS SES prod `OQ-15`), `GoogleOidcClient` (`RestClient`), `RedisRevocationStore` (`id:rev:*`, `id:bf:*`, `id:vfy:*`), `RsaKeyProvider` (JWKS key rotation). |
| **Security & Exceptions** | Public `/api/v1/auth/**` (except `/logout`) + `/.well-known/jwks.json`; JWT Resource Server on `/api/v1/me/**` & `/internal/v1/**`; Argon2id/BCrypt password encoder (`A-SEC-04`); `BaseProblemDetailExceptionHandler` (`DispatcherType.ERROR` permitted). |
| **DB Migrations** | `V1__identity_core_tables.sql` (`users`, `user_profiles`, `auth_identities`, `refresh_sessions`, `verification_tokens`), `V2__identity_datarights_and_messaging.sql` (`data_rights_requests`, `data_rights_service_tasks`, `outbox_events`, `processed_events`). |
| **REST Clients & RabbitMQ** | **Zero outbound internal REST calls (Layer 1).** Publishes `audit.event.v1`, `identity.user.export-requested.v1`, `identity.user.deletion-requested.v1` (+ conditional `identity.session.revoked.v1`) via `outbox_events`; consumes `datarights.service-export.completed.v1` and `datarights.service-deletion.completed.v1` (`q.identity.datarights-replies`). |
| **Testing Boundaries** | Unit tests (password/token family reuse detection, verified Google linking), `@DataJpaTest` PostgreSQL, `@WebMvcTest` IDOR & Security 7 error-dispatch tests, full Testcontainers (Postgres + Redis + RabbitMQ + Mailpit) auth & `IAM-06` saga tests (`T-IAM`, `T-DATA-RIGHTS`). |

---

## 3. `consent-service` (Port `8082` · `consent_audit_db` · **NO Redis** · KMS · Layer 1)

| Layer / Aspect | Implementation Blueprint |
|---|---|
| **Package Root** | `com.finmind.consent` (`api/`, `application/`, `domain/`, `infrastructure/{persistence,crypto,client,messaging,security}/`) |
| **Controllers** | `ConsentController` (`4` `/api/v1/consents/**` endpoints), `ConnectionController` (`5` `/api/v1/connections/**` endpoints), `InternalTokenBrokerController` (`POST /internal/v1/connections/{provider}/{access-token,revoke}`). |
| **Application Services** | `ConsentGovernanceService` (rejects `insights:write` & enforces `email_verified=true`), `ProviderOAuthFlowService` (PKCE S256 via `oauth_auth_states` — gated `DEC-14`), `TokenBrokerService` (verifies `ACTIVE` consent, decrypts via KMS, refreshes if expiring, emits `TOKEN_BROKER_ISSUED` audit), `RevocationService` (single ACID tx: mark `REVOKED` + append `consent_history` + hard-delete `encrypted_token_secrets` + outbox `consent.revoked.v1`), `AuditIngestionService`. |
| **Domain Models** | `ConsentRecord`, `ConsentHistory` (immutable), `ExternalConnection`, `EncryptedTokenSecret` (KMS envelope ciphertext + 12-byte IV), `AuditEvent` (immutable), `OAuthAuthState` (`PF-04`/`DMD-016`). |
| **Repositories** | Spring Data JPA on `consent_audit_db` (`8` tables). App DB role has `INSERT, SELECT` ONLY on `audit_events` & `consent_history` (`REVOKE UPDATE, DELETE`). |
| **Infrastructure Adapters** | `KmsCryptoClient` port (`LocalAesKmsEmulator` for Docker dev; `AwsKmsEnvelopeClient` for AWS staging/prod), `ProviderOAuthClient` (`RestClient` → provider `/token`, `/revoke`, feature-flagged behind `finmind.gates.indmoney-enabled=false`). |
| **Security & Exceptions** | Public endpoints require User JWT (`email_verified=true` on consent/initiate); `/internal/v1/**` requires **BOTH User JWT AND `ServiceAuth` verified exclusively for `portfolio-service`** (`ADR-008`). Zero tokens in responses or logs (`AC-15`). |
| **DB Migrations** | `V1__consent_and_vault_tables.sql` (`consent_records` incl. `CHECK NOT insights:write`, `consent_history`, `external_connections`, `encrypted_token_secrets`, `oauth_auth_states`), `V2__audit_and_messaging.sql` (`audit_events`, `outbox_events`, `processed_events`, immutability role grants). |
| **REST Clients & RabbitMQ** | **Zero outbound internal REST calls (Layer 1).** Publishes `consent.granted.v1`, `consent.revoked.v1` via outbox; consumes `audit.event.v1` (`q.consent.audit-events`), `identity.user.export-requested.v1`, `identity.user.deletion-requested.v1` (`q.consent.datarights`). |
| **Testing Boundaries** | Unit tests (KMS envelope round-trip, `insights:write` rejection, PKCE single-use state), DB immutability test proving `UPDATE/DELETE` on `audit_events` fails at PostgreSQL role level, Testcontainers token-purge + `consent.revoked.v1` outbox test (`T-CONSENT`, `T-SEC-SECRETS`). |

---

## 4. `expense-service` (Port `8083` · `expense_db` · **NO Redis** · **ZERO External Egress** · Layer 2)

| Layer / Aspect | Implementation Blueprint |
|---|---|
| **Package Root** | `com.finmind.expense` (`api/`, `application/`, `domain/`, `infrastructure/{persistence,parsing,messaging,security}/`) |
| **Controllers** | `TransactionController` (`6` endpoints incl. CSV/JSON export), `ExpenseSummaryController` (`2` endpoints), `CategoryController` (`4` endpoints), `BudgetController` (`5` endpoints incl. `/status`), `ImportController` (`7` two-step CSV/XLSX endpoints), `InternalExpenseController` (`4` `/internal/v1/expenses/**` read-only endpoints). |
| **Application Services** | `TransactionLedgerService` (5 `DEC-13` types, optimistic locking, soft-delete), `CategoryService` (system defaults + `OQ-27` in-use guard), `BudgetService`, `ExpenseAggregationService` (deterministic `BigDecimal` summaries by `LocalDate`), `ImportPipelineService` (upload → mapping/locale parse/duplicate candidate match → paginated preview → idempotent ACID commit → downloadable rejection report), `TransactionExportService`. |
| **Domain Models** | `Transaction` (positive `BigDecimal`, self-FK `relatedTransactionId`), `Category`, `Budget`, `ImportBatch`, `ImportStagedRow`, `ImportValidationError`, `DuplicateMatchRule`. |
| **Repositories** | Spring Data JPA on `expense_db` (`9` tables). Leading `user_id` composite indexes & keyset cursor queries (`DMD-014`). |
| **Infrastructure Adapters** | `StatementFileParser` port (`CsvStatementParser` via Apache Commons CSV for `EXP-04`; progressive `ExcelStatementParser` via Apache POI for `EXP-05`), reserved `TransactionIngestionSource` extension interface for post-MVP `EXP-11` (`M11`). |
| **Security & Exceptions** | Independent JWT/JWKS validation; strict `(id, sub)` ownership; `404` anti-IDOR masking; `409 OPTIMISTIC_LOCK_CONFLICT`, `422 UNRESOLVABLE_DUPLICATES`, `422 CATEGORY_IN_USE`. |
| **DB Migrations** | `V1__expense_ledger_and_budgets.sql` (`categories`, `transactions`, `budgets`), `V2__expense_import_pipeline.sql` (`import_batches`, `import_staged_rows`, `import_validation_errors`, `duplicate_match_rules`), `V3__expense_messaging_and_seed_categories.sql` (`outbox_events`, `processed_events`, system default categories). |
| **REST Clients & RabbitMQ** | **ZERO outbound REST calls to any service or external provider (`BR-16`, `AC-16`)!** Publishes `expense.transactions.changed.v1`, `audit.event.v1`, `datarights.service-{export,deletion}.completed.v1`; consumes `identity.user.{export,deletion}-requested.v1` (`q.expense.datarights`). |
| **Testing Boundaries** | Unit tests (5-type deterministic math, CSV locale parsing, duplicate fingerprinting), `@DataJpaTest` keyset pagination & constraints, Testcontainers end-to-end two-step import idempotency & cross-user IDOR tests (`T-EXP`, `T-IMP`, `T-BUD`, `T-SEC-ISO`). |

---

## 5. `analytics-service` (Port `8084` · `analytics_db` · Redis `ana:*` · Layer 3)

| Layer / Aspect | Implementation Blueprint |
|---|---|
| **Package Root** | `com.finmind.analytics` (`api/`, `application/`, `domain/`, `infrastructure/{persistence,client,messaging,cache,security}/`) |
| **Controllers** | `DashboardController` (`6` `/api/v1/dashboard/**` endpoints), `AnalyticsController` (`2` endpoints: `/spending-comparison`, `/fx-rates`), `InternalCalculationsController` (`6` `/internal/v1/analytics/calculations/**` endpoints). |
| **Application Services** | `DashboardOverviewService` (reads Redis/DB projections, falls back to live REST with partial degradation), `DeterministicCalculationEngine` (pure tested `BigDecimal` library for savings rate `OQ-26`, cash flow, MoM comparison `OQ-34`, allocation %, portfolio returns `OQ-36`, partial net worth `BR-05`), `FxConversionService` (enforces `BR-15`; returns `FX_UNAVAILABLE_PER_CURRENCY_ONLY` until `OQ-12`), `ProjectionRefreshHandler`. |
| **Domain Models** | `DashboardProjection`, `PeriodFinancialSummary`, `NetWorthSnapshot`, `NetWorthComponent` (DB-checked `fx_rate_snapshot_id`), `FxRateSnapshot`, `CalculationRun` (immutable audit trace). |
| **Repositories** | Spring Data JPA on `analytics_db` (`8` tables). |
| **Infrastructure Adapters** | Circuit-broken `ExpenseInternalClient` (`2.5s`), `PortfolioInternalClient` (`3.0s`, optional/degradable), `IdentityPreferencesClient` (`1.5s`), `FxRateProviderAdapter` port (stubbed `UNAVAILABLE` until `OQ-12` provider selected), `RedisDashboardCache` (`ana:dash:*`, `ana:fx:*`). |
| **Security & Exceptions** | Independent JWT/JWKS verification; propagates caller JWT on internal `RestClient` calls; degrades optional portfolio failures to `200 OK` (`isPartial=true`, `failedSources`) while passing through `401`. |
| **DB Migrations** | `V1__analytics_projections_and_fx.sql` (`fx_rate_snapshots`, `dashboard_projections`, `period_financial_summaries`, `net_worth_snapshots`, `net_worth_components`), `V2__analytics_calculations_and_messaging.sql` (`calculation_runs`, `outbox_events`, `processed_events`). |
| **REST Clients & RabbitMQ** | Sync REST → `expense-service`, `portfolio-service`, `identity-service` (strictly downward). Consumes `expense.transactions.changed.v1`, `portfolio.snapshot.updated.v1`, `consent.revoked.v1`, `identity.user.{export,deletion}-requested.v1` (`PF-02`); publishes `audit.event.v1`, `datarights.service-{export,deletion}.completed.v1`. |
| **Testing Boundaries** | Pure `BigDecimal` calculation unit suites (`AC-05`, `AC-17`), DB constraint test proving cross-currency `net_worth_components` without `fx_rate_snapshot_id` fails (`BR-15`), WireMock outage tests proving dashboard returns `200 PARTIAL` when portfolio is down (`T-DASH`, `T-RES`). |

---

## 6. `portfolio-service` (Port `8085` · `portfolio_db` · Redis `port:*` · Gated `DEC-14` · Layer 2)

| Layer / Aspect | Implementation Blueprint |
|---|---|
| **Package Root** | `com.finmind.portfolio` (`api/`, `application/`, `domain/`, `infrastructure/{persistence,provider,client,messaging,cache,security}/`) |
| **Controllers** | `PortfolioController` (`8` strictly read-only/refresh endpoints), `MarketDataController` (`GET /api/v1/market-data/{instrumentId}`), `InternalPortfolioController` (`5` `/internal/v1/portfolio/**` endpoints incl. minimized `/symbols`). |
| **Application Services** | `PortfolioQueryService` (serves latest snapshot, `STALE` fallback, or `UNAVAILABLE` with `null` totals — `AC-13`), `PortfolioSyncWorkerService` (coalesced via Redis lock `port:sync:lock:*`, fetches short-lived token in memory from `consent-service`, maps canonical snapshots), `CapabilityDiscoveryService` (`MCP-01`, enforces `is_read_only_verified = TRUE`). |
| **Domain Models** | `ProviderConnectionRef` (**ZERO tokens**), `ProviderCapability`, `Instrument`, `AssetClassification` (`UNCLASSIFIED` explicit), `PortfolioSnapshot` (append-only), `HoldingSnapshot` (append-only, `NUMERIC(20,8)` qty), `MarketDataPoint` (`delayClass`). |
| **Repositories** | Spring Data JPA on `portfolio_db` (`9` tables). |
| **Infrastructure Adapters** | `PortfolioProviderAdapter` port (`IndmoneyMcpAdapter` using Spring AI MCP Client `2.1.0` + `HttpClientStreamableHttpTransport` pinned to `https://mcp.indmoney.com/mcp`, `McpSyncHttpClientRequestCustomizer`, `ReadOnlyMcpPolicy` allowlist, payload cap — **feature-flagged OFF until `DEC-14`/`OQ-06` approval**; `MockFixturePortfolioAdapter` for dev/contract tests ONLY), `ConsentTokenBrokerClient` (User JWT + `ServiceAuth`), `RedisStaleSnapshotCache` (`port:stale:*`, `port:sync:lock:*`, `port:rl:*`). |
| **Security & Exceptions** | Independent JWT/JWKS; ArchUnit rule fails build if any controller/adapter contains write/trade/order routes or persists token columns (`BR-02`, `PORT-09`, `AC-08`). |
| **DB Migrations** | `V1__portfolio_connections_and_catalog.sql` (`provider_connection_refs`, `provider_capabilities`, `instruments`, `asset_classifications`), `V2__portfolio_snapshots_and_market_data.sql` (`portfolio_snapshots`, `holding_snapshots`, `market_data_points`, `outbox_events`, `processed_events`). |
| **REST Clients & RabbitMQ** | Sync REST → `consent-service` ONLY. Publishes `portfolio.snapshot.updated.v1`, `portfolio.sync.requested.v1`, `audit.event.v1`, `datarights.service-{export,deletion}.completed.v1`; consumes `consent.granted.v1`, `consent.revoked.v1`, `portfolio.sync.requested.v1`, `identity.user.{export,deletion}-requested.v1`. |
| **Testing Boundaries** | Contract tests against recorded/malformed MCP payloads (`T-MCP-C`), Resilience4j timeout/stale/payload-cap WireMock tests (`T-RES`), `consent.revoked.v1` immediate halt test (`AC-07`), ArchUnit read-only test (`T-ARCH`, `T-PORT`). |

---

## 7. `news-service` (Port `8086` · `news_db` · Redis `news:*` · Gated `DEC-15` · Layer 3)

| Layer / Aspect | Implementation Blueprint |
|---|---|
| **Package Root** | `com.finmind.news` (`api/`, `application/`, `domain/`, `infrastructure/{persistence,provider,client,messaging,cache,security}/`) |
| **Controllers** | `NewsController` (`4` `/api/v1/news/**` endpoints), `WatchlistController` (`3` `/api/v1/watchlist/**` endpoints), `BookmarkController` (`3` `/api/v1/news/bookmarks/**` endpoints), `InternalNewsController` (`3` bounded `/internal/v1/news/**` endpoints). |
| **Application Services** | `NewsIngestionService` (scheduled metadata-only ingest + `expires_at` licensing TTL cleanup `A-NMC-03`), `NewsSearchAndFeedService`, `EntityNormalizationService` (`entity_aliases` NSE/BSE/NYSE/NASDAQ/ISIN), `RelevanceMatchingService` (calls `portfolio-service` `/symbols` optionally; degrades to watchlist-only; sets `matchReason` & `causalClaim=false`), `WatchlistService`, `BookmarkService`. |
| **Domain Models** | `NewsArticle` (NO full copyrighted body; `isUntrustedExternal=true`), `ArticleEntity`, `EntityAlias`, `WatchlistItem`, `ArticleBookmark`, `ArticleRelevanceMatch` (`CHECK causal_claim = FALSE`). |
| **Repositories** | Spring Data JPA on `news_db` (`8` tables). |
| **Infrastructure Adapters** | `NewsProviderAdapter` port (`MarketauxRestAdapter` candidate / `GNewsRestAdapter` fallback — **feature-flagged OFF until `DEC-15`/`OQ-08` approval**), `PortfolioSymbolsClient` (`2.0s` circuit-broken, optional), `RedisNewsFeedCache` (`news:feed:*`, `news:search:*`). |
| **Security & Exceptions** | Independent JWT/JWKS; strict `user_id` isolation on watchlists, bookmarks, and relevance matches (`AC-02`); returns `503 PROVIDER_NOT_APPROVED_GATED` only when unapproved and no cache exists. |
| **DB Migrations** | `V1__news_catalog_and_entities.sql` (`news_articles`, `article_entities`, `entity_aliases`), `V2__news_user_tables_and_messaging.sql` (`watchlists`, `article_bookmarks`, `article_relevance_matches`, `outbox_events`, `processed_events`, seed core India/US `entity_aliases`). |
| **REST Clients & RabbitMQ** | Sync REST → `portfolio-service` (`/symbols` ONLY, optional). Consumes `consent.revoked.v1` (`q.news.consent-revoked` — `PF-01`, clears `HOLDING_REF` matches), `identity.user.{export,deletion}-requested.v1`; publishes `audit.event.v1`, `datarights.service-{export,deletion}.completed.v1`. |
| **Testing Boundaries** | Contract tests verifying mandatory attribution (`AC-09`) and zero full-body storage (`A-NMC-02`), relevance non-causality unit tests (`AC-10`), `consent.revoked.v1` `HOLDING_REF` cleanup integration test, watchlist/bookmark IDOR tests (`T-NEWS`, `T-SEC-ISO`). |

---

## 8. `ai-cfo-service` (Port `8087` · `ai_cfo_db` · Redis `ai:quota:*` · Spring AI Gemini · Layer 4)

| Layer / Aspect | Implementation Blueprint |
|---|---|
| **Package Root** | `com.finmind.aicfo` (`api/`, `application/`, `domain/`, `tools/`, `guardrails/`, `infrastructure/{persistence,client,messaging,cache,security}/`) |
| **Controllers** | `ConversationController` (`8` endpoints incl. send message & feedback), `FinancialMemoryController` (`7` endpoints incl. `/approve` & `/settings`), `AiUsageController` (`GET /api/v1/ai/usage`). **Zero `/internal/v1/` endpoints (strictly top of DAG).** |
| **Application Services** | `AiOrchestrationService` (quota check → load approved memories + history → assemble versioned prompt → Spring AI `ChatClient` + 17 tools → `OutputPolicyValidator` → persist message/usage/safety audit), `ConversationService` (cascade `derived_summary` clear on delete), `FinancialMemoryService` (enforces explicit `approvedByUserAt` + `memory_consent_logs`), `QuotaEnforcementService`. |
| **Tools & Guardrails** | `tools/` implements the **17 strictly read-only `@Tool` methods** mapped to `/internal/v1/` REST clients (zero `userId` parameter, max-5 calls/turn `ToolTurnBudgetGuard`, byte-size caps). `guardrails/` implements `UntrustedDataSanitizer` (`<untrusted_data>` framing), `OutputPolicyValidator` (blocks directive buy/sell advice `BR-13` & secret patterns `AC-15`), and `StructuredAnswerRepairGuard` (`A-ERR-10`). |
| **Domain Models** | `Conversation`, `ChatMessage`, `AiToolExecution` (redacted, immutable), `FinancialMemory` (DB-enforced `approved_by_user_at`), `MemoryConsentLog`, `ModelUsageRecord`, `AiSafetyAudit`, `AiUserPreferences` (`PF-03`/`DMD-015`). |
| **Repositories** | Spring Data JPA on `ai_cfo_db` (`10` tables). **ZERO JDBC access to any other service's database (`DEC-05`).** |
| **Infrastructure Adapters** | Spring AI `GoogleGenAiChatModel` (`GEMINI_API_KEY` platform key `DEC-11`, Paid Tier prod `R-16`, configurable model `OQ-13`), 5 circuit-broken internal `RestClient`s (`expense`, `analytics`, `portfolio`, `news`, `identity`), `RedisAiQuotaStore` (`ai:quota:msg:*`, `ai:quota:tok:*`). |
| **Security & Exceptions** | Independent JWT/JWKS; propagates caller JWT into all 5 internal `RestClient`s via Spring `SecurityContextHolder`; Gemini outage returns `503 AI_SERVICE_UNAVAILABLE` (`A-ERR-03`); quota overflow returns `429 AI_QUOTA_EXCEEDED`. |
| **DB Migrations** | `V1__ai_conversations_and_tools.sql` (`conversations`, `chat_messages`, `ai_tool_executions`), `V2__ai_memory_and_preferences.sql` (`financial_memories`, `memory_consent_logs`, `ai_user_preferences`), `V3__ai_usage_safety_and_messaging.sql` (`model_usage_records`, `ai_safety_audits`, `outbox_events`, `processed_events`). |
| **REST Clients & RabbitMQ** | Sync REST → Layers 3, 2, 1 (strictly downward). Consumes `identity.user.{export,deletion}-requested.v1`; publishes `audit.event.v1`, `datarights.service-{export,deletion}.completed.v1`. |
| **Testing Boundaries** | ArchUnit `T-ARCH` (zero write/trade tools, zero `userId` tool params, zero cross-DB JDBC), deterministic mock-LLM & WireMock cross-domain/outage/injection tests (Spikes 4–6 expanded), live Gemini evaluation suite `T-AI-EVAL` (`OQ-44`, once `GEMINI_API_KEY` is provided), cross-user conversation/memory IDOR tests (`T-AI`, `T-SEC-ISO`). |

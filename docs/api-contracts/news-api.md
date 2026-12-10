# FinMind — Financial News, Watchlist & Bookmarks Public REST API Contract (`/api/v1/news`, `/api/v1/watchlist`)

| Field | Value |
|---|---|
| Owning Service | `news-service` (`news_db` + Redis `news:*`) |
| OpenAPI 3.1 Spec | [public-news.v1.yaml](../../contracts/openapi/public-news.v1.yaml) |
| Endpoint Count | **10** public `/api/v1/` endpoints |
| Data Model Ref | [news-service-data-model.md](../data-models/news-service-data-model.md) |
| External Gate | **GATED (`DEC-15`)** — Marketaux (REST) retained as unapproved evaluation candidate, GNews as fallback pending live India+US tests & commercial display licensing (`OQ-08`, `OQ-09`) |
| BRD Requirements | `NEWS-01`–`NEWS-09`, `BR-01`, `BR-11`, `BR-14`, `A-NMC-01`–`05`, `A-ERR-02`, `AC-02`, `AC-09`, `AC-10`, `PAC-10` |
| Unresolved OQs Preserved | `OQ-08` (news provider & `BR-03` consent scope), `OQ-09` (summary provenance & cache TTL), `OQ-11` (entity alias source), `OQ-39` (`NEWS-04` Should vs `NEWS-05` Must), `OQ-40` (min `matchScore`), `OQ-41` ("breaking" recency threshold) |

---

## 1. Attribution, Copyright & Non-Causality Contract Rules

1. **Mandatory Attribution (`NEWS-02`, `AC-09`):** Every article DTO MUST return non-null `headline`, `publisherName`, `publishedAt` (UTC), and `sourceUrl` (`https://`).
2. **Metadata-Only / Zero Full Copyrighted Body (`A-NMC-02`):** Responses return ONLY provider-permitted short `summarySnippet` (max 1,000 chars); no full copyrighted body text field exists.
3. **Non-Causal Relevance Matching (`NEWS-05`, `BR-11`, `AC-10`):** Every `/api/v1/news/relevant` item includes a non-empty `matchReason`, `matchSource` (`HOLDING_REF` or `WATCHLIST`), and `causalClaim: false`.
4. **Untrusted Content Flag (`A-NMC-05`):** Every article carries `isUntrustedExternal: true`.
5. **Graceful Degradation (`A-ERR-02`, `BR-16`):** If `portfolio-service` is disconnected or down, `/api/v1/news/relevant` degrades cleanly to watchlist-only matching with `portfolioMatchingStatus: "UNAVAILABLE"`.

---

## 2. Endpoint Specifications

### 2.1 News Feed, Search & Relevance (`/api/v1/news/**`) — 4 Endpoints

#### 1. `GET /api/v1/news`
- **Purpose:** Retrieve cursor-paginated latest India (`IN`) and US (`US`) attributed financial news feed with consistent filter parameters (`NEWS-01`, `NEWS-02`, `NEWS-06`, `NEWS-07`).
- **Auth / AuthZ:** Authenticated JWT.
- **Query Parameters:** `region` (`IN | US | GLOBAL`), `market` (`NSE | BSE | NYSE | NASDAQ`), `topic` (string, max 64), `from` (UTC `date-time`), `to` (UTC `date-time`), `deduplicateClusters` (`boolean`, default `true` — `NEWS-08`), `limit` (`1..50`, default `20`), `cursor`.
- **Response (`200 OK`):** `NewsFeedResponse` `{ dataStatus ("AVAILABLE"|"STALE"|"UNAVAILABLE"), providerGateStatus, items: NewsArticleDto[] ({ id, headline, publisherName, summarySnippet, sourceUrl, regionCode, marketCode, primaryTopic, clusterKey, publishedAt, eventAt, ingestedAt, recencyLabel ("RECENT"|"STANDARD"|"ARCHIVED" — never "BREAKING" past OQ-41 threshold), isUntrustedExternal: true, entities: [{ canonicalSymbol, exchange, entityName, industry, matchScore }] }), page, freshness }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 INVALID_DATE_RANGE`, `401`, `429`, `503 PROVIDER_NOT_APPROVED_GATED` *(if no cached/approved feed exists)*.
- **Idempotency / Rate Limit:** Idempotent (Redis `news:feed:*` cached) · `60 req/min` per user.
- **Requirements:** `NEWS-01`, `NEWS-02`, `NEWS-06`, `NEWS-07`, `NEWS-08`, `AC-09`, `PAC-10`, `OQ-08`, `OQ-09`, `OQ-41`.

#### 2. `GET /api/v1/news/search`
- **Purpose:** Search financial news by company name, ticker symbol, sector, topic, or free text using the same shared filter semantics (`NEWS-03`, `NEWS-06`). Returns transparent `appliedQuery` / `normalizedSymbols[]` explaining matching logic.
- **Auth / AuthZ:** Authenticated JWT.
- **Query Parameters:** `q` (max 120), `ticker` (max 32), `company` (max 120), `sector` (max 80), `topic` (max 64), `region`, `market`, `from`, `to`, `limit` (`1..50`, default `20`), `cursor`. *(At least one of `q`, `ticker`, `company`, `sector`, `topic` required.)*
- **Response (`200 OK`):** `NewsSearchResponse` (extends `NewsFeedResponse` with `matchingExplanation: { normalizedSymbols[], matchedAliases[], providerSearchUsed }`).
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`, `503`.
- **Idempotency / Rate Limit:** Idempotent (Redis `news:search:*` cached) · `60 req/min` per user.
- **Requirements:** `NEWS-03`, `NEWS-06`, `A-NMC-04`, `AC-09`.

#### 3. `GET /api/v1/news/relevant`
- **Purpose:** Retrieve news potentially relevant to the user's connected portfolio holdings and/or personal watchlist with explicit explainable `matchReason` and strict `causalClaim: false` (`NEWS-05`, `BR-11`, `AC-10`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`; reads only holding ticker symbols (never balances) from `portfolio-service` via user JWT.
- **Query Parameters:** `source` (`ALL` default | `HOLDING_REF` | `WATCHLIST`), `region`, `from`, `to`, `limit` (`1..50`, default `20`), `cursor`.
- **Response (`200 OK`):** `RelevantNewsResponse` `{ dataStatus, portfolioMatchingStatus ("AVAILABLE"|"UNAVAILABLE"|"DISCONNECTED"), watchlistCount, items: [{ article: NewsArticleDto, matchSource ("HOLDING_REF"|"WATCHLIST"), matchedSymbol, matchReason, confidenceScore, causalClaim: false, matchedAt }], page, freshness }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `NEWS-05`, `BR-01`, `BR-11`, `AC-10`, `OQ-39`, `OQ-40`.

#### 4. `GET /api/v1/news/{articleId}`
- **Purpose:** Retrieve full attributed metadata, normalized entity associations, and canonical publisher URL for a single stored article (`NEWS-02`, `NEWS-07`).
- **Auth / AuthZ:** Authenticated JWT.
- **Path Parameters:** `articleId` (`uuid`, required).
- **Response (`200 OK`):** `NewsArticleDto` (plus `isBookmarked: boolean` scoped to `sub`).
- **Status & Errors:** `200`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `NEWS-02`, `NEWS-07`, `AC-09`.

### 2.2 User Watchlist (`/api/v1/watchlist/**`) — 3 Endpoints

#### 5. `GET /api/v1/watchlist`
- **Purpose:** Retrieve authenticated user's private symbol watchlist (`NEWS-04`, `BR-01`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Response (`200 OK`):** `{ items: WatchlistItemDto[] }` (`{ id, canonicalSymbol, exchange, marketCode, displayLabel, createdAt }`).
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `NEWS-04`, `BR-01`, `AC-02`, `OQ-39`.

#### 6. `POST /api/v1/watchlist`
- **Purpose:** Add an India (`IN`) or US (`US`) instrument symbol to the user's watchlist (`NEWS-04`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Request Schema:** `{ canonicalSymbol (required, 1..64), exchange (optional, max 24), marketCode (required "IN"|"US"|"GLOBAL"), displayLabel (required, 1..160) }`.
- **Response (`201 Created`):** `WatchlistItemDto`.
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `401`, `409 DUPLICATE_RESOURCE`, `429`.
- **Idempotency / Rate Limit:** Unique `(user, symbol, exchange)` · `30 req/min` per user.
- **Requirements:** `NEWS-04`, `BR-01`, `OQ-39`.

#### 7. `DELETE /api/v1/watchlist/{watchlistItemId}`
- **Purpose:** Remove an item from the user's watchlist (`NEWS-04`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(watchlistItemId, sub)` enforced (`404` on foreign ID).
- **Path Parameters:** `watchlistItemId` (`uuid`, required).
- **Response (`204 No Content`):** Empty body.
- **Status & Errors:** `204`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `30 req/min` per user.
- **Requirements:** `NEWS-04`, `BR-01`, `AC-02`.

### 2.3 Private Article Bookmarks (`/api/v1/news/bookmarks/**`) — 3 Endpoints (`NEWS-09`, Could)

#### 8. `GET /api/v1/news/bookmarks`
- **Purpose:** List authenticated user's private saved/bookmarked articles (`NEWS-09`, `BR-01`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Query Parameters:** `limit` (`1..50`, default `20`), `cursor`.
- **Response (`200 OK`):** `CursorPage<BookmarkedArticleDto>` (`{ bookmarkId, bookmarkedAt, article: NewsArticleDto }`).
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `NEWS-09`, `BR-01`, `AC-02`.

#### 9. `POST /api/v1/news/bookmarks`
- **Purpose:** Privately bookmark a stored news article (`NEWS-09`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Request Schema:** `{ articleId (required uuid) }`.
- **Response (`201 Created`):** `BookmarkedArticleDto`.
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `401`, `404 RESOURCE_NOT_FOUND` (article), `409 DUPLICATE_RESOURCE`, `429`.
- **Idempotency / Rate Limit:** Unique `(user, articleId)` · `30 req/min` per user.
- **Requirements:** `NEWS-09`, `BR-01`.

#### 10. `DELETE /api/v1/news/bookmarks/{articleId}`
- **Purpose:** Remove a private bookmark for `articleId` (`NEWS-09`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `(sub, articleId)`.
- **Path Parameters:** `articleId` (`uuid`, required).
- **Response (`204 No Content`):** Empty body.
- **Status & Errors:** `204`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `30 req/min` per user.
- **Requirements:** `NEWS-09`, `BR-01`, `AC-02`.

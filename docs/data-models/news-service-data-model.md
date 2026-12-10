# FinMind — News Service Data Model (`news_db`)

| Field | Value |
|---|---|
| Owning Service | `news-service` |
| Database Name | `news_db` (PostgreSQL, exclusive ownership — `DEC-05`) |
| Redis Usage | **Yes** — `news:feed:<region>:<filter_hash>` (shared feed cache shielding provider daily/minute quotas `NEWS-01`, `R-07`), `news:search:<query_hash>` (short-TTL search cache) |
| External Provider Gate | **GATED (`DEC-15`)** — Marketaux (REST) retained as unapproved candidate; GNews (REST) as commercial fallback (`OQ-08`, `OQ-09`) |
| BRD Requirements | `NEWS-01`–`NEWS-09`, `BR-01`, `BR-11`, `BR-14`, `A-NMC-01`–`05`, `A-ERR-02`, `AC-02`, `AC-09`, `AC-10`, `AC-12`, `PAC-10` |
| Linked ADRs & OQs | `ADR-002`, `ADR-005`, `ADR-011` · `OQ-08`, `OQ-09`, `OQ-11`, `OQ-39`, `OQ-40`, `OQ-41` |

---

## 1. Domain Model (DDD)

### Aggregates, Roots, Entities & Value Objects
1. **`NewsArticleCatalog` Aggregate (Root: `news_articles` + Child: `article_entities`):**
   - Shared licensed public market-news metadata catalog covering India (`IN`) and US (`US`) markets (`NEWS-01`).
   - **Copyright & Attribution Invariants (`NEWS-02`, `A-NMC-02`, `A-NMC-03`, `AC-09`):**
     - `publisher_name`, `published_at` (UTC), and `source_url` (`https://`) are strictly `NOT NULL`.
     - Stores ONLY provider-permitted short `summary_snippet` (`VARCHAR(1000)`) — **NO full copyrighted article body column exists anywhere in `news_db`**.
     - `is_untrusted_external = TRUE` enforced by `CHECK` constraint (`A-NMC-05`, `A-AIR-08`), reminding all consumers (especially `ai-cfo-service`) to treat text inside `<untrusted_data>` delimiters.
     - `expires_at` supports provider-mandated metadata/snippet cache TTLs (`A-NMC-03`, `OQ-09`).
2. **`EntityAliasDictionary` (Reference Entity: `entity_aliases`):**
   - Normalizes company names, NSE (`INFY.NS`), BSE (`500209`), US (`INFY`, `AAPL`), and ISIN identifiers (`A-NMC-04`, `OQ-11`) so holdings and watchlist symbols match reliably across providers.
3. **`UserWatchlist` Aggregate (Root: `watchlists`):**
   - Strictly user-scoped (`user_id` — `NEWS-04`, `BR-01`, `AC-02`).
4. **`UserBookmark` Aggregate (Root: `article_bookmarks`):**
   - Private user-saved articles (`NEWS-09`, `Could` priority, `BR-01`).
5. **`RelevanceMatch` Read/Cache Entity (`article_relevance_matches`):**
   - Persists or materializes explainable news-to-holding / news-to-watchlist matches (`NEWS-05`, `AC-10`).
   - **Hard Non-Causality Invariant (`BR-11`, `AC-10`):** `match_reason` is `NOT NULL` and **`causal_claim` is enforced `FALSE` at the database level (`CHECK (causal_claim = FALSE)`)**.
   - **Non-Duplication Rule:** `news_db` **never** stores portfolio balances, quantities, or holding valuations (`portfolio_db`); `match_source = 'HOLDING_REF'` records only the matched ticker symbol obtained dynamically from `portfolio-service` via user JWT.

---

## 2. Entity-Relationship Diagram

```mermaid
erDiagram
    news_articles ||--o{ article_entities : "mentions"
    news_articles ||--o{ article_bookmarks : "bookmarked by"
    news_articles ||--o{ article_relevance_matches : "matched for user"
    entity_aliases }o--o{ article_entities : "normalizes ticker"

    news_articles {
        uuid id PK
        varchar provider_code
        varchar provider_article_id
        varchar headline
        varchar publisher_name
        varchar summary_snippet
        varchar source_url
        varchar region_code
        varchar market_code
        varchar primary_topic
        varchar cluster_key
        timestamptz published_at
        timestamptz event_at
        timestamptz ingested_at
        timestamptz expires_at
        boolean is_untrusted_external
        timestamptz created_at
    }

    article_entities {
        uuid id PK
        uuid article_id FK
        varchar canonical_symbol
        varchar exchange
        char_2 country_code
        varchar entity_name
        varchar industry
        numeric match_score
        varchar highlight_snippet
    }

    entity_aliases {
        uuid id PK
        varchar canonical_symbol
        varchar exchange
        varchar isin
        varchar company_name
        varchar alias_normalized
        char_2 country_code
        timestamptz updated_at
    }

    watchlists {
        uuid id PK
        uuid user_id
        varchar canonical_symbol
        varchar exchange
        varchar market_code
        varchar display_label
        timestamptz created_at
        timestamptz deleted_at
    }

    article_bookmarks {
        uuid id PK
        uuid user_id
        uuid article_id FK
        timestamptz created_at
    }

    article_relevance_matches {
        uuid id PK
        uuid user_id
        uuid article_id FK
        varchar match_source
        varchar matched_symbol
        varchar match_reason
        numeric confidence_score
        boolean causal_claim
        timestamptz matched_at
    }

    outbox_events {
        uuid id PK
        varchar event_type
        varchar status
        timestamptz created_at
    }

    processed_events {
        uuid event_id PK
        varchar consumer_name
        timestamptz processed_at
    }
```

---

## 3. Table-by-Table Data Dictionary (`news_db`)

### 3.1 `news_articles`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `provider_code` | `VARCHAR(48)` | `NOT NULL` | E.g., `'MARKETAUX'` or `'GNEWS'` (`DEC-15` gated). |
| `provider_article_id` | `VARCHAR(128)` | `NOT NULL` | Original provider ID (`A-DQ-01`). |
| `headline` | `VARCHAR(500)` | `NOT NULL` | `NEWS-02`. |
| `publisher_name` | `VARCHAR(160)` | `NOT NULL` | Explicit original attribution (`NEWS-02`, `AC-09`). |
| `summary_snippet` | `VARCHAR(1000)` | `NULL` | Permitted short excerpt ONLY — **never full copyrighted article text** (`A-NMC-02`, `OQ-09`). |
| `source_url` | `VARCHAR(1024)` | `NOT NULL`, `CHECK (source_url ~ '^https?://')` | Working original link (`NEWS-02`, `AC-09`). |
| `region_code` | `VARCHAR(16)` | `NOT NULL`, `CHECK (region_code IN ('IN','US','GLOBAL'))` | `NEWS-01`, `NEWS-06`. |
| `market_code` | `VARCHAR(24)` | `NULL` | E.g., `NSE`, `BSE`, `NYSE`, `NASDAQ` (`NEWS-06`). |
| `primary_topic` | `VARCHAR(64)` | `NULL` | Sector/macro filter (`NEWS-03`, `NEWS-06`). |
| `cluster_key` | `VARCHAR(128)` | `NULL` | Optional story deduplication grouping (`NEWS-08` Could). |
| `published_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC publication timestamp (`NEWS-07`, `BR-14`, `AC-09`). |
| `event_at` | `TIMESTAMPTZ` | `NULL` | Separate event timestamp when supplied (`NEWS-07`). |
| `ingested_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC retrieval freshness timestamp. |
| `expires_at` | `TIMESTAMPTZ` | `NULL` | Licensing-compliant cache retention expiry (`A-NMC-03`). |
| `is_untrusted_external` | `BOOLEAN` | `NOT NULL DEFAULT TRUE`, `CHECK (is_untrusted_external = TRUE)` | Explicit untrusted-content marker (`A-NMC-05`). |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| **Unique constraints** | `uq_news_provider_article (provider_code, provider_article_id)` | — | Prevents duplicate ingestion from same provider. |

### 3.2 `article_entities` & `entity_aliases`
- **`article_entities`:** `id UUID PK`, `article_id UUID NOT NULL FK → news_articles(id) ON DELETE CASCADE`, `canonical_symbol VARCHAR(64) NOT NULL`, `exchange VARCHAR(24) NULL`, `country_code CHAR(2) NULL CHECK (country_code IS NULL OR country_code ~ '^[A-Z]{2}$')`, `entity_name VARCHAR(200) NOT NULL`, `industry VARCHAR(120) NULL`, `match_score NUMERIC(10,4) NULL` (supports Marketaux `match_score` filtering — `OQ-40`), `highlight_snippet VARCHAR(500) NULL`, `UNIQUE (article_id, canonical_symbol, exchange)`.
- **`entity_aliases`:** `id UUID PK`, `canonical_symbol VARCHAR(64) NOT NULL`, `exchange VARCHAR(24) NOT NULL`, `isin VARCHAR(16) NULL`, `company_name VARCHAR(200) NOT NULL`, `alias_normalized VARCHAR(200) NOT NULL`, `country_code CHAR(2) NOT NULL CHECK (country_code ~ '^[A-Z]{2}$')`, `created_at / updated_at TIMESTAMPTZ NOT NULL`, `UNIQUE (alias_normalized, exchange)`.

### 3.3 `watchlists`, `article_bookmarks`, and `article_relevance_matches` *(User-Scoped)*
- **`watchlists`:** `id UUID PK`, `user_id UUID NOT NULL`, `canonical_symbol VARCHAR(64) NOT NULL`, `exchange VARCHAR(24) NULL`, `market_code VARCHAR(8) NOT NULL CHECK (IN ('IN','US','GLOBAL'))`, `display_label VARCHAR(160) NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `deleted_at TIMESTAMPTZ NULL`. Partial unique `uq_watchlist_user_sym (user_id, canonical_symbol, COALESCE(exchange,'')) WHERE deleted_at IS NULL` (`NEWS-04`, `BR-01`).
- **`article_bookmarks`:** `id UUID PK`, `user_id UUID NOT NULL`, `article_id UUID NOT NULL FK → news_articles(id) ON DELETE CASCADE`, `created_at TIMESTAMPTZ NOT NULL`, `UNIQUE (user_id, article_id)` (`NEWS-09`, `BR-01`).
- **`article_relevance_matches`:** `id UUID PK`, `user_id UUID NOT NULL`, `article_id UUID NOT NULL FK → news_articles(id) ON DELETE CASCADE`, `match_source VARCHAR(16) NOT NULL CHECK (IN ('HOLDING_REF','WATCHLIST'))`, `matched_symbol VARCHAR(64) NOT NULL`, `match_reason VARCHAR(300) NOT NULL` (`NEWS-05`, `AC-10`), `confidence_score NUMERIC(6,4) NULL`, **`causal_claim BOOLEAN NOT NULL DEFAULT FALSE CHECK (causal_claim = FALSE)`** (`BR-11`), `matched_at TIMESTAMPTZ NOT NULL`, `UNIQUE (user_id, article_id, match_source, matched_symbol)`.
- **Messaging tables:** `outbox_events`, `processed_events`.

---

## 4. Query Patterns, Indexing, Performance, and Unresolved Decisions

| Index | Columns | Documented Query Pattern Served |
|---|---|---|
| `idx_news_region_pub_id` | `(region_code, published_at DESC, id DESC)` | Keyset-paginated India/US news feed (`NEWS-01`, `NEWS-06`). |
| `idx_news_topic_pub` | `(primary_topic, published_at DESC)` | Topic-filtered feed (`NEWS-06`). |
| `idx_news_expires` | `(expires_at) WHERE expires_at IS NOT NULL` | Scheduled licensing-TTL cleanup (`A-NMC-03`). |
| `idx_art_ent_sym_art` | `(canonical_symbol, article_id)` | Ticker/company search & holding/watchlist matching (`NEWS-03`, `NEWS-05`). |
| `idx_watchlists_user` | `(user_id, created_at DESC) WHERE deleted_at IS NULL` | User watchlist retrieval (`NEWS-04`). |
| `idx_bookmarks_user_created` | `(user_id, created_at DESC)` | User saved articles (`NEWS-09`). |
| `idx_rel_matches_user_matched` | `(user_id, matched_at DESC)` | Relevant portfolio/watchlist news feed (`NEWS-05`, `AC-10`). |

- **Account Deletion (`IAM-06`):** Consuming `identity.user.deletion-requested.v1` hard-deletes all user rows in `watchlists`, `article_bookmarks`, and `article_relevance_matches` while leaving shared public `news_articles` intact.
- **Unresolved Decisions:** `OQ-08` (provider selection + `BR-03` consent scope), `OQ-09` (summary provenance & storage TTL), `OQ-11` (entity alias reference source), `OQ-39` (`NEWS-04` Should vs `NEWS-05` Must), `OQ-40` (minimum `match_score` / fuzzy vs exact matching), `OQ-41` ("breaking" news age threshold).

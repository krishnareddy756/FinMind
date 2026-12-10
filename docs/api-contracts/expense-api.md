# FinMind — Expense, Category, Budget & Import Public REST API Contract

| Field | Value |
|---|---|
| Owning Service | `expense-service` (`expense_db` · **NO Redis** · **ZERO sync dependencies on external providers or other services** — guarantees `BR-16`, `AC-16`) |
| OpenAPI 3.1 Spec | [public-expense.v1.yaml](../../contracts/openapi/public-expense.v1.yaml) |
| Endpoint Count | **24** public `/api/v1/` endpoints |
| Data Model Ref | [expense-service-data-model.md](../data-models/expense-service-data-model.md) |
| BRD Requirements | `EXP-01`–`EXP-10`, `EXP-12` *(future `EXP-11` deferred to `M11`)*, `BR-01`, `BR-06`–`09`, `BR-14`–`16`, `DEC-12`, `DEC-13`, `A-DQ-02`–`06`, `A-IMP-01`–`08`, `AC-02`–`05`, `AC-16`, `PAC-08` |
| Unresolved OQs Preserved | `OQ-20` (export format), `OQ-22` (deleted tx retention), `OQ-26` (savings formula for refund/transfer/SIP), `OQ-27` (default income categories & delete rule), `OQ-28` (multi-currency aggregation), `OQ-29`–`32` (CSV/Excel limits, partial commit, duplicate rule config), `OQ-33` (budget rollover), `OQ-34` (reporting period & incomplete-period rule) |

---

## 1. Domain & Financial Contract Rules

- **Authentication & Isolation:** Authenticated JWT required on all 24 endpoints. Every query/mutation enforces `user_id = sub`; accessing another user's `transactionId`, `categoryId`, `budgetId`, or `importId` returns `404 RESOURCE_NOT_FOUND` (`BR-01`, `AC-02`).
- **Five Transaction Types (`DEC-13`, `DMD-008`):** `INCOME | EXPENSE | TRANSFER | REFUND | INVESTMENT_CONTRIBUTION`. `amount` is ALWAYS a strictly positive exact decimal string (`> 0`, max 4 decimal places); direction is carried by `txType`.
- **Calendar Dates & Currency (`DMD-002`, `DMD-003`):** `transactionDate` uses ISO `YYYY-MM-DD` (`LocalDate`); `currency` uses ISO 4217 uppercase defaulting to `'INR'`.
- **Two-Step Import Guarantee (`BR-07`, `BR-08`, `DMD-009`):** Staged rows never appear in `/api/v1/transactions` or `/api/v1/expenses/summary` until `POST /api/v1/imports/{importId}/commit` succeeds atomically.
- **Async Side Effects:** Every committed mutation writes `expense.transactions.changed.v1` and `audit.event.v1` into local `outbox_events` in the same ACID PostgreSQL transaction.

---

## 2. Endpoint Specifications

### 2.1 Transactions (`/api/v1/transactions/**`) — 6 Endpoints

#### 1. `POST /api/v1/transactions`
- **Purpose:** Manually record a transaction across any of the 5 `DEC-13` types (`EXP-01`, `AC-03`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`; `categoryId` must be an active system category or owned by `sub`; optional `relatedTransactionId` must be owned by `sub`.
- **Headers / Request Schema:** Optional `Idempotency-Key` (`uuid`); `{ txType (required enum), amount (required positive decimal string), currency (optional ISO 4217, default "INR"), transactionDate (required YYYY-MM-DD), categoryId (required uuid), merchant (optional, max 160), note (optional, max 500), relatedTransactionId (optional uuid), investmentSymbolRef (optional, max 64) }`.
- **Response (`201 Created`):** `TransactionDto` (includes `id`, `sourceType: "MANUAL"`, `version: 0`, `createdAt`, `updatedAt`) + `ETag: W/"0"`.
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `400 UNSUPPORTED_CURRENCY`, `401`, `404 RESOURCE_NOT_FOUND` (invalid category or related tx), `409 IDEMPOTENCY_KEY_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** Optional `Idempotency-Key` · `120 req/min` per user.
- **Requirements:** `EXP-01`, `DEC-12`, `DEC-13`, `BR-01`, `A-DQ-02`, `A-DQ-03`, `AC-03`.

#### 2. `GET /api/v1/transactions`
- **Purpose:** Retrieve cursor-paginated, filtered transaction history (`EXP-07`, `PAC-08`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`, `deleted_at IS NULL`.
- **Query Parameters:** `fromDate` (`YYYY-MM-DD`), `toDate` (`YYYY-MM-DD`), `categoryId` (`uuid`), `txType` (enum), `currency` (`CHAR(3)`), `sourceType` (`MANUAL | CSV_IMPORT | EXCEL_IMPORT`), `q` (search merchant/note, max 120), `sort` (`transactionDate:desc` default | `transactionDate:asc` | `amount:desc` | `amount:asc`), `limit` (`1..100`, default `25`), `cursor`.
- **Response (`200 OK`):** `CursorPage<TransactionDto>`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 INVALID_DATE_RANGE`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `120 req/min` per user.
- **Requirements:** `EXP-07`, `BR-01`, `A-NFR-03`, `PAC-08`.

#### 3. `GET /api/v1/transactions/{transactionId}`
- **Purpose:** Retrieve a single transaction by ID (`EXP-02`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(transactionId, sub)` enforced (`404` on foreign ID).
- **Path Parameters:** `transactionId` (`uuid`, required).
- **Response (`200 OK`):** `TransactionDto` + `ETag: W/"<version>"`.
- **Status & Errors:** `200`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `120 req/min` per user.
- **Requirements:** `EXP-02`, `BR-01`, `AC-02`.

#### 4. `PATCH /api/v1/transactions/{transactionId}`
- **Purpose:** Edit an existing transaction with optimistic locking (`EXP-02`, `DMD-005`) and emit `audit.event.v1` + `expense.transactions.changed.v1`.
- **Auth / AuthZ:** Authenticated JWT · Ownership `(transactionId, sub)` enforced.
- **Headers / Request Schema:** `If-Match` or `expectedVersion`; partial `{ txType?, amount?, currency?, transactionDate?, categoryId?, merchant?, note?, relatedTransactionId?, investmentSymbolRef?, expectedVersion? }` (explicit `null` clears optional fields).
- **Response (`200 OK`):** Updated `TransactionDto` with incremented `version` and new `ETag`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `404 RESOURCE_NOT_FOUND`, `409 OPTIMISTIC_LOCK_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** Optimistic-lock guarded · `120 req/min` per user.
- **Requirements:** `EXP-02`, `BR-01`, `AC-02`, `AC-03`, `DMD-005`.

#### 5. `DELETE /api/v1/transactions/{transactionId}`
- **Purpose:** Soft-delete a transaction (`deleted_at = NOW()`), emit `audit.event.v1` + `expense.transactions.changed.v1` (`EXP-02`, retention pending `OQ-22`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(transactionId, sub)` enforced.
- **Path Parameters:** `transactionId` (`uuid`, required).
- **Response (`204 No Content`):** Empty body.
- **Status & Errors:** `204`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `120 req/min` per user.
- **Requirements:** `EXP-02`, `BR-01`, `AC-02`, `AC-03`, `OQ-22`.

#### 6. `GET /api/v1/transactions/export`
- **Purpose:** Export user-entered/imported transactions in CSV or JSON format scoped strictly to `sub` (`EXP-12`, `OQ-20`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `format` (`CSV` default | `JSON`), `fromDate`, `toDate`, `categoryId`, `txType`.
- **Response (`200 OK`):** `text/csv; charset=utf-8` (`Content-Disposition: attachment; filename="finmind-transactions.csv"`) or `application/json`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 INVALID_DATE_RANGE`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `10 req/min` per user.
- **Requirements:** `EXP-12`, `BR-01`, `OQ-20`.

### 2.2 Deterministic Period Summaries (`/api/v1/expenses/**`) — 2 Endpoints

#### 7. `GET /api/v1/expenses/summary`
- **Purpose:** Deterministic period totals across all 5 `DEC-13` types grouped by currency (`EXP-08`, `BR-06`, `BR-09`, `AC-05`). Never fabricates FX conversion if multi-currency (`OQ-28`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `periodYm` (`YYYY-MM`) OR `fromDate` + `toDate` (required; mutually exclusive with `periodYm`).
- **Response (`200 OK`):** `ExpensePeriodSummaryResponse` `{ dataStatus ("AVAILABLE" | "EMPTY"), periodStart, periodEnd, isPeriodComplete, coverageDisclosure, currencyBreakdowns: [{ currency, totalIncome, totalExpenses, totalRefunds, totalTransfers, totalInvestmentContributions, netCashFlow, transactionCount }], calculationDisclosure }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 INVALID_DATE_RANGE`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `120 req/min` per user.
- **Requirements:** `EXP-08`, `DEC-12`, `DEC-13`, `BR-06`, `BR-09`, `AC-05`, `OQ-26`, `OQ-28`, `OQ-34`.

#### 8. `GET /api/v1/expenses/breakdown`
- **Purpose:** Deterministic spending (or income) breakdown by category for a reporting period (`EXP-10`, `PAC-09`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `periodYm` OR `fromDate` + `toDate`, `txType` (`EXPENSE` default | `INCOME`), `currency` (optional filter).
- **Response (`200 OK`):** `{ dataStatus, periodStart, periodEnd, isPeriodComplete, coverageDisclosure, txType, currencyGroups: [{ currency, totalAmount, categories: [{ categoryId, categoryName, amount, sharePct, transactionCount }] }] }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `120 req/min` per user.
- **Requirements:** `EXP-10`, `BR-06`, `BR-09`, `PAC-09`.

### 2.3 Categories (`/api/v1/categories/**`) — 4 Endpoints

#### 9. `GET /api/v1/categories`
- **Purpose:** List system-seeded default categories (`isSystem = true`) and user's active custom categories (`EXP-03`, `OQ-27`).
- **Auth / AuthZ:** Authenticated JWT · Returns system categories + user's own rows only.
- **Query Parameters:** `categoryType` (optional `EXPENSE | INCOME | TRANSFER | INVESTMENT | GENERAL`), `includeInactive` (`boolean`, default `false`).
- **Response (`200 OK`):** `{ items: CategoryDto[] }`.
- **Status & Errors:** `200`, `400`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `120 req/min` per user.
- **Requirements:** `EXP-03`, `OQ-27`.

#### 10. `POST /api/v1/categories`
- **Purpose:** Create a user-defined custom category (`EXP-03`).
- **Auth / AuthZ:** Authenticated JWT · Bound to `sub`, `isSystem = false`.
- **Request Schema:** `{ name (required, 1..80), categoryType (required enum) }`.
- **Response (`201 Created`):** `CategoryDto`.
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `401`, `409 DUPLICATE_RESOURCE`, `429`.
- **Idempotency / Rate Limit:** Non-idempotent (unique name constraint prevents duplicates) · `60 req/min` per user.
- **Requirements:** `EXP-03`, `BR-01`.

#### 11. `PATCH /api/v1/categories/{categoryId}`
- **Purpose:** Rename or activate/deactivate a user's custom category (`EXP-03`, `OQ-27`). System categories cannot be edited (`403`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(categoryId, sub)` + `isSystem = false` enforced.
- **Request Schema:** `{ name?, isActive?, expectedVersion? }`.
- **Response (`200 OK`):** Updated `CategoryDto`.
- **Status & Errors:** `200`, `400`, `401`, `403` (system category), `404 RESOURCE_NOT_FOUND`, `409 DUPLICATE_RESOURCE`, `409 OPTIMISTIC_LOCK_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** Optimistic-lock guarded · `60 req/min` per user.
- **Requirements:** `EXP-03`, `OQ-27`.

#### 12. `DELETE /api/v1/categories/{categoryId}`
- **Purpose:** Delete/deactivate a custom category (`EXP-03`). Never cascade-deletes transactions (`OQ-27`): if transactions reference the category and no `reassignToCategoryId` is provided, returns `422 CATEGORY_IN_USE`.
- **Auth / AuthZ:** Authenticated JWT · Ownership `(categoryId, sub)` + `isSystem = false`.
- **Query Parameters:** `reassignToCategoryId` (optional `uuid` — if supported under `OQ-27`).
- **Response (`204 No Content`):** Empty body.
- **Status & Errors:** `204`, `401`, `403` (system category), `404 RESOURCE_NOT_FOUND`, `422 CATEGORY_IN_USE`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `EXP-03`, `OQ-27`.

### 2.4 Budgets (`/api/v1/budgets/**`) — 5 Endpoints

#### 13. `GET /api/v1/budgets`
- **Purpose:** List user's monthly category and overall informational budgets (`EXP-09`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `periodYm` (optional `YYYY-MM`).
- **Response (`200 OK`):** `{ items: BudgetDto[] }` (`categoryId: null` indicates overall monthly budget).
- **Status & Errors:** `200`, `400`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `120 req/min` per user.
- **Requirements:** `EXP-09`, `BR-01`.

#### 14. `POST /api/v1/budgets`
- **Purpose:** Create a monthly category or overall spending budget (`EXP-09`). Strictly informational; never moves money.
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Request Schema:** `{ categoryId (nullable uuid), periodYm (required YYYY-MM), limitAmount (required positive decimal string), currency (optional ISO 4217, default "INR"), rolloverEnabled (optional boolean, default false; OQ-33) }`.
- **Response (`201 Created`):** `BudgetDto`.
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `401`, `404 RESOURCE_NOT_FOUND` (category), `409 DUPLICATE_RESOURCE`, `429`.
- **Idempotency / Rate Limit:** Unique `(user, category, periodYm)` enforced · `60 req/min` per user.
- **Requirements:** `EXP-09`, `DEC-12`, `OQ-33`.

#### 15. `PATCH /api/v1/budgets/{budgetId}`
- **Purpose:** Update budget limit or rollover flag with optimistic locking (`EXP-09`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(budgetId, sub)`.
- **Request Schema:** `{ limitAmount?, rolloverEnabled?, expectedVersion? }`.
- **Response (`200 OK`):** Updated `BudgetDto`.
- **Status & Errors:** `200`, `400`, `401`, `404 RESOURCE_NOT_FOUND`, `409 OPTIMISTIC_LOCK_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** Optimistic-lock guarded · `60 req/min` per user.
- **Requirements:** `EXP-09`, `DMD-005`.

#### 16. `DELETE /api/v1/budgets/{budgetId}`
- **Purpose:** Soft-delete a budget (`EXP-09`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(budgetId, sub)`.
- **Response (`204 No Content`):** Empty body.
- **Status & Errors:** `204`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `EXP-09`, `BR-01`.

#### 17. `GET /api/v1/budgets/status`
- **Purpose:** Compute deterministic monthly budget utilization (budget limit vs committed `EXPENSE` spend, remaining amount, utilization %, over-budget indicator — `EXP-09`, `BR-06`, `BR-09`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `periodYm` (required `YYYY-MM`).
- **Response (`200 OK`):** `BudgetStatusResponse` `{ periodYm, isPeriodComplete, coverageDisclosure, overallBudget (nullable BudgetUtilizationDto), categoryBudgets: BudgetUtilizationDto[] }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `120 req/min` per user.
- **Requirements:** `EXP-09`, `BR-06`, `BR-09`.

### 2.5 Two-Step CSV & Excel Import Pipeline (`/api/v1/imports/**`) — 7 Endpoints

#### 18. `POST /api/v1/imports`
- **Purpose:** Upload a CSV (MVP `EXP-04`) or XLSX (progressive `EXP-05`) statement file, validate extension/MIME/size/row limits (`A-IMP-01`), extract headers/sheet names, and create an `import_batches` row (`status = 'UPLOADED'`). **Writes zero transactions (`BR-07`).**
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Request (`multipart/form-data`):** `file` (required binary, `.csv` or `.xlsx`; baseline cap `10 MB` pending `OQ-29`/`OQ-32`).
- **Response (`201 Created`):** `ImportBatchDto` `{ importId, fileFormat, originalFilename, fileSizeBytes, detectedSheets[], detectedHeaders[], sampleRows[], status: "UPLOADED", version, createdAt }`.
- **Status & Errors:** `201`, `400 INVALID_IMPORT_FILE`, `401`, `413 PAYLOAD_TOO_LARGE`, `429 RATE_LIMIT_EXCEEDED`.
- **Idempotency / Rate Limit:** Non-idempotent (creates new batch) · `15 req/min` per user.
- **Requirements:** `EXP-04`, `EXP-05`, `A-IMP-01`, `BR-07`, `OQ-29`, `OQ-32`.

#### 19. `GET /api/v1/imports`
- **Purpose:** List user's import batch history (`EXP-04`, `A-IMP-05`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `limit` (`1..50`, default `20`), `cursor`.
- **Response (`200 OK`):** `CursorPage<ImportBatchSummaryDto>`.
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `EXP-04`, `A-IMP-05`.

#### 20. `GET /api/v1/imports/{importId}`
- **Purpose:** Retrieve single import batch metadata, status, and row counters (`totalRows`, `acceptedRows`, `rejectedRows`, `duplicateRows`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(importId, sub)`.
- **Response (`200 OK`):** `ImportBatchDto`.
- **Status & Errors:** `200`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `EXP-04`, `A-IMP-05`.

#### 21. `PUT /api/v1/imports/{importId}/mapping`
- **Purpose:** Submit column mapping (`date`, `amount`, `txType`/debit-credit, `currency`, `category`, `merchant`, `note`), optional XLSX `sheetName`, and `localeUsed`; validates all rows into `import_staged_rows` + `import_validation_errors`, runs documented duplicate-candidate detection (`EXP-06`, `BR-08`), and transitions batch to `PREVIEW_READY` (`A-IMP-02`–`05`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(importId, sub)`.
- **Request Schema (`ImportMappingRequest`):** `{ sheetName?, localeUsed (default "en-IN"), defaultCurrency (default "INR"), dateFormat?, columnMapping: { dateColumn, amountColumn, txTypeColumn?, debitCreditIndicator?, categoryColumn?, merchantColumn?, noteColumn?, currencyColumn? }, expectedVersion? }`.
- **Response (`200 OK`):** Updated `ImportBatchDto` (`status: "PREVIEW_READY"`, counts populated, plus active `duplicateRuleSummary` per `A-IMP-06`).
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 INVALID_IMPORT_FILE`, `401`, `404`, `409 IMPORT_INVALID_STATE`, `409 OPTIMISTIC_LOCK_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** Idempotent re-mapping while `UPLOADED` or `PREVIEW_READY` · `15 req/min` per user.
- **Requirements:** `EXP-04`, `EXP-05`, `EXP-06`, `BR-07`, `BR-08`, `A-IMP-02`–`06`, `OQ-31`.

#### 22. `GET /api/v1/imports/{importId}/preview`
- **Purpose:** Paginated inspection of staged rows categorized into `ACCEPTED`, `REJECTED` (with field-level `validationErrors[]`), and `DUPLICATE_CANDIDATE` (with matched existing `duplicateOfTxSummary`) prior to commit (`EXP-04`, `EXP-06`, `AC-04`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(importId, sub)`.
- **Query Parameters:** `rowStatus` (optional `ACCEPTED | REJECTED | DUPLICATE_CANDIDATE`), `page` (`0+`), `size` (`1..200`, default `50`).
- **Response (`200 OK`):** `ImportPreviewResponse` `{ batchSummary, duplicateRuleSummary, items: ImportStagedRowDto[], page }`.
- **Status & Errors:** `200`, `400`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `EXP-04`, `EXP-06`, `BR-07`, `BR-08`, `A-IMP-04`, `A-IMP-05`, `AC-04`.

#### 23. `POST /api/v1/imports/{importId}/commit`
- **Purpose:** Explicitly confirm and atomically commit `ACCEPTED` rows plus user-resolved `DUPLICATE_CANDIDATE` rows into `transactions`, emit `expense.transactions.changed.v1` + `audit.event.v1`, and transition batch to `COMMITTED` (`BR-07`, `BR-08`, `AC-04`). Ambiguous duplicates without explicit resolution are rejected with `422 UNRESOLVABLE_DUPLICATES`.
- **Auth / AuthZ:** Authenticated JWT · Ownership `(importId, sub)`.
- **Headers / Request Schema:** **Required** `Idempotency-Key` (`uuid`); `{ acknowledgeRejectedRows (boolean — confirms partial-commit awareness per OQ-30), duplicateResolutions: [{ stagedRowId (uuid), action ("SKIP_DUPLICATE" | "KEEP_BOTH") }], expectedVersion? }`.
- **Response (`200 OK`):** `ImportCommitResponse` `{ importId, status: "COMMITTED", committedCount, skippedDuplicateCount, rejectedCount, committedAt, rejectionsReportUrl }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `404 RESOURCE_NOT_FOUND`, `409 IMPORT_INVALID_STATE`, `409 IDEMPOTENCY_KEY_CONFLICT`, `409 OPTIMISTIC_LOCK_CONFLICT`, `422 UNRESOLVABLE_DUPLICATES`, `429`.
- **Idempotency / Rate Limit:** **Mandatory `Idempotency-Key`** (`import_batches.idempotency_key` unique constraint) · `15 req/min` per user.
- **Requirements:** `EXP-04`, `EXP-06`, `BR-07`, `BR-08`, `A-IMP-07`, `A-IMP-08`, `A-NFR-04`, `AC-04`, `OQ-30`.

#### 24. `GET /api/v1/imports/{importId}/rejections`
- **Purpose:** Download actionable row-level validation errors for rejected rows (`A-IMP-04`, `A-IMP-07`, `AC-04`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(importId, sub)`.
- **Query Parameters:** `format` (`CSV` default | `JSON`).
- **Response (`200 OK`):** `text/csv; charset=utf-8` or `application/json` containing `{ rowNumber, fieldName, errorCode, errorMessage, rawRowData }`.
- **Status & Errors:** `200`, `400`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `30 req/min` per user.
- **Requirements:** `EXP-04`, `A-IMP-04`, `A-IMP-07`, `AC-04`.

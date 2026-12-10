# FinMind — AI CFO, Conversations, Memory & Quota Public REST API Contract (`/api/v1/ai`)

| Field | Value |
|---|---|
| Owning Service | `ai-cfo-service` (`ai_cfo_db` + Redis `ai:quota:*` · Spring AI + Google Gemini Developer API Paid Tier `DEC-09`, `DEC-11`) |
| OpenAPI 3.1 Spec | [public-ai-cfo.v1.yaml](../../contracts/openapi/public-ai-cfo.v1.yaml) |
| Endpoint Count | **16** public `/api/v1/` endpoints |
| Data Model Ref | [ai-cfo-service-data-model.md](../data-models/ai-cfo-service-data-model.md) *(plus preflight addendum `PF-03` for user-level `memoryEnabled` setting)* |
| BRD Requirements | `AI-01`–`AI-07`, `AI-10`–`AI-16`, `BR-01`, `BR-02`, `BR-09`–`13`, `A-MEM-01`–`05`, `A-AIR-01`–`08`, `A-SEC-18`–`25`, `AC-02`, `AC-08`, `AC-11`–`17`, `PAC-11`–`14`, `PAC-17`, `PAC-18` |
| Unresolved OQs Preserved | `OQ-13` (exact Gemini model ID), `OQ-22` (chat/memory retention), `OQ-42` (memory approval UX), `OQ-43` (history opt-out & tool-output retention), `OQ-44` (AI quality exit thresholds), `OQ-45` (per-user daily message/token quotas), `OQ-46` (legal financial-advice boundary & disclaimers), `OQ-48` (streaming SSE vs synchronous JSON & feedback UI) |

---

## 1. AI Grounding, Isolation & Safety Contract Rules

1. **Zero Client Identity Trust (`AI-01`, `BR-01`, Spike 4):** No request or tool schema accepts `userId`; authenticated `sub` comes strictly from the verified JWT and is propagated server-side to downstream REST tools.
2. **Structured Grounded Response (`AI-13`, `AI-14`, `AI-15`, `BR-10`–`13`, `AC-12`, `AC-13`):** Every assistant reply distinguishes `ASSISTANT` (grounded answer) vs `CLARIFICATION` (explicit clarifying question — `AI-13`), separates `facts[]`, `calculations[]`, and `interpretations[]` (`BR-10`), includes `citations[]` (news publisher, UTC `publishedAt`, `sourceUrl`), `freshnessMetadata`, `isPartial`, `failedSources[]`, `caveats[]`, and `adviceDisclaimer` (`OQ-46`).
3. **Explicit User-Approved Memory Only (`A-MEM-02`, `PAC-17`, `DMD-013`):** AI-proposed memories enter as `approvalStatus: "PROPOSED"` and are **never** injected into Gemini prompts until the user explicitly calls `POST /api/v1/ai/memory/{memoryId}/approve` (or creates a manual memory via `POST /api/v1/ai/memory`).
4. **Synchronous JSON Baseline + Streaming Option (`OQ-48`):** Phase 3 specifies synchronous `application/json` (`200 OK`) as the baseline contract; if Product Owner approves SSE streaming (`text/event-stream`) under `OQ-48`, an additive `?stream=true` / `Accept: text/event-stream` extension will emit identical final validated envelopes after the Output Policy Guard completes.
5. **Quota & Outage Protection (`DEC-11`, `OQ-45`, `AC-16`):** Exceeding daily message/token quotas returns `429 AI_QUOTA_EXCEEDED`; Gemini API outage returns `503 AI_SERVICE_UNAVAILABLE` with `correlationId` while all non-AI FinMind endpoints stay `200 OK`.

---

## 2. Endpoint Specifications

### 2.1 Conversations & Messages (`/api/v1/ai/conversations/**`) — 8 Endpoints

#### 1. `POST /api/v1/ai/conversations`
- **Purpose:** Create a new persistent AI CFO conversation thread (`AI-01`, `AI-07`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Request Schema:** Optional `{ title (1..160, default "New Conversation"), historyEnabled (boolean, default true — OQ-43) }`.
- **Response (`201 Created`):** `ConversationDto` `{ id, title, historyEnabled, isArchived: false, lastMessageAt: null, version: 0, createdAt, updatedAt }`.
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Non-idempotent · `30 req/min` per user.
- **Requirements:** `AI-01`, `AI-07`, `BR-01`, `OQ-43`.

#### 2. `GET /api/v1/ai/conversations`
- **Purpose:** Cursor-paginated list of the user's conversations ordered by `lastMessageAt DESC, id DESC` (`AI-07`, `AC-14`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`, `deleted_at IS NULL`.
- **Query Parameters:** `includeArchived` (`boolean`, default `false`), `limit` (`1..50`, default `20`), `cursor`.
- **Response (`200 OK`):** `CursorPage<ConversationSummaryDto>`.
- **Status & Errors:** `200`, `400`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `AI-07`, `BR-01`, `AC-02`, `AC-14`.

#### 3. `GET /api/v1/ai/conversations/{conversationId}`
- **Purpose:** Retrieve conversation metadata and latest message window (`AI-07`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(conversationId, sub)` enforced (`404` on foreign ID).
- **Path Parameters:** `conversationId` (`uuid`, required).
- **Response (`200 OK`):** `ConversationDetailDto` (conversation fields + `recentMessages[]` up to 25).
- **Status & Errors:** `200`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `AI-07`, `BR-01`, `AC-02`, `AC-14`.

#### 4. `PATCH /api/v1/ai/conversations/{conversationId}`
- **Purpose:** Rename, archive/unarchive, or toggle `historyEnabled` on a conversation with optimistic locking (`AI-07`, `OQ-43`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(conversationId, sub)`.
- **Request Schema:** `{ title?, isArchived?, historyEnabled?, expectedVersion? }`.
- **Response (`200 OK`):** Updated `ConversationDto`.
- **Status & Errors:** `200`, `400`, `401`, `404 RESOURCE_NOT_FOUND`, `409 OPTIMISTIC_LOCK_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** Optimistic-lock guarded · `30 req/min` per user.
- **Requirements:** `AI-07`, `OQ-43`, `DMD-005`.

#### 5. `DELETE /api/v1/ai/conversations/{conversationId}`
- **Purpose:** Delete conversation, soft-delete messages, **clear `derived_summary` immediately**, and log cascade cleanup (`AI-07`, `A-MEM-04`, `AC-14`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(conversationId, sub)`.
- **Path Parameters:** `conversationId` (`uuid`, required).
- **Response (`204 No Content`):** Empty body.
- **Status & Errors:** `204`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `30 req/min` per user.
- **Requirements:** `AI-07`, `A-MEM-04`, `AC-14`, `OQ-22`.

#### 6. `POST /api/v1/ai/conversations/{conversationId}/messages`
- **Purpose:** Submit a natural-language user question to the AI CFO (`AI-01`–`06`, `AI-10`–`16`). Checks Redis daily quota, loads approved memories (`approval_status = 'APPROVED'`), invokes Gemini via Spring AI with read-only allowlisted tools & max-5 turn cap, wraps external news/MCP text in `<untrusted_data>`, runs Output Policy Guard (`BR-13`, `AC-15`), persists both user and assistant messages, and returns the structured grounded reply.
- **Auth / AuthZ:** Authenticated JWT · Ownership `(conversationId, sub)` enforced.
- **Headers / Request Schema:** **Required** `Idempotency-Key` (`uuid`); `{ content (required, 1..4000 chars), contextHints? ({ reportingCurrency?, periodYm? }) }`.
- **Response (`200 OK`):** `AiTurnResponse` `{ userMessage: ChatMessageDto, assistantMessage: ChatMessageDto ({ id, role ("ASSISTANT"|"CLARIFICATION"|"SYSTEM_ERROR"), content, promptVersion, modelId, isPartial, failedSources[], citations[], freshnessMetadata, factCalcLabels: { retrievedFacts[], deterministicCalculations[], interpretations[] }, caveats[], adviceDisclaimer, proposedMemories[] (if OQ-42 approves AI proposals — always approvalStatus="PROPOSED"), toolExecutionsSummary[], correlationId, createdAt }), usageSnapshot: { totalTokens, remainingDailyMessages, remainingDailyTokens } }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `404 RESOURCE_NOT_FOUND`, `409 IDEMPOTENCY_KEY_CONFLICT`, `413 PAYLOAD_TOO_LARGE` (> 4,000 chars), `429 RATE_LIMIT_EXCEEDED`, `429 AI_QUOTA_EXCEEDED`, `503 AI_SERVICE_UNAVAILABLE`, `504 UPSTREAM_TIMEOUT`.
- **Idempotency / Rate Limit:** **Mandatory `Idempotency-Key`** · `15 req/min` gateway burst + daily Redis quota (`OQ-45`).
- **Requirements:** `AI-01`–`AI-06`, `AI-10`–`AI-16`, `BR-01`, `BR-02`, `BR-09`–`13`, `AC-08`, `AC-11`–`17`, `PAC-11`–`14`, `PAC-18`.

#### 7. `GET /api/v1/ai/conversations/{conversationId}/messages`
- **Purpose:** Cursor-paginated chronological transcript of messages inside a conversation (`AI-07`, `AC-14`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(conversationId, sub)`.
- **Query Parameters:** `limit` (`1..100`, default `30`), `cursor`, `order` (`asc` default | `desc`).
- **Response (`200 OK`):** `CursorPage<ChatMessageDto>`.
- **Status & Errors:** `200`, `400`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `AI-07`, `BR-01`, `AC-14`.

#### 8. `PATCH /api/v1/ai/conversations/{conversationId}/messages/{messageId}/feedback`
- **Purpose:** Record optional thumbs `UP` / `DOWN` user feedback on an assistant response (`A-PA-04`, `OQ-48`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(conversationId, messageId, sub)`.
- **Request Schema:** `{ feedback ("UP" | "DOWN" | null) }`.
- **Response (`200 OK`):** `{ messageId, userFeedback }`.
- **Status & Errors:** `200`, `400`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `A-PA-04`, `OQ-48`.

### 2.2 User-Approved Financial Memory (`/api/v1/ai/memory/**`) — 7 Endpoints

#### 9. `GET /api/v1/ai/memory`
- **Purpose:** Inspect all financial memory items (approved, pending-approval proposals, and disabled items — `AI-07`, `A-MEM-04`, `AC-14`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Query Parameters:** `approvalStatus` (optional `PROPOSED | APPROVED | REJECTED | DISABLED`), `category` (`PREFERENCE | STATED_GOAL | STABLE_FACT | CONTEXT_NOTE`).
- **Response (`200 OK`):** `{ memoryEnabled (boolean), items: FinancialMemoryDto[] }` (`{ id, memoryCategory, memoryKey, memoryValue, sourceOrigin, sourceConversationId, approvalStatus, approvedByUserAt, containsSensitiveData, retentionExpiresAt, version, createdAt, updatedAt }`).
- **Status & Errors:** `200`, `400`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `AI-07`, `A-MEM-02`, `A-MEM-04`, `AC-14`, `PAC-17`.

#### 10. `POST /api/v1/ai/memory`
- **Purpose:** Allow the user to manually add and explicitly approve a preference, stated informational goal (`AS-04`), or stable context fact (`A-MEM-02`, `OQ-42`). Sets `sourceOrigin = "USER_MANUAL"`, `approvalStatus = "APPROVED"`, `approvedByUserAt = NOW()`, and logs `APPROVED` in `memory_consent_logs`.
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Request Schema:** `{ memoryCategory ("PREFERENCE"|"STATED_GOAL"|"STABLE_FACT"|"CONTEXT_NOTE"), memoryKey (1..96), memoryValue (1..500), explicitUserApproval: true }`.
- **Response (`201 Created`):** `FinancialMemoryDto`.
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `401`, `422 MEMORY_APPROVAL_REQUIRED` (if `explicitUserApproval !== true`), `429`.
- **Idempotency / Rate Limit:** Non-idempotent · `30 req/min` per user.
- **Requirements:** `AI-07`, `A-MEM-02`, `PAC-17`, `OQ-42`.

#### 11. `POST /api/v1/ai/memory/{memoryId}/approve`
- **Purpose:** Explicitly approve (or reject) a `PROPOSED` financial memory item (`A-MEM-02`, `PAC-17`, `OQ-42`). Sets `approvedByUserAt = NOW()` on approval and appends immutable `memory_consent_logs`.
- **Auth / AuthZ:** Authenticated JWT · Ownership `(memoryId, sub)` enforced.
- **Request Schema:** `{ decision ("APPROVE" | "REJECT"), editedValue? (optional correction before approving, 1..500), expectedVersion? }`.
- **Response (`200 OK`):** Updated `FinancialMemoryDto`.
- **Status & Errors:** `200`, `400`, `401`, `404 RESOURCE_NOT_FOUND`, `409 OPTIMISTIC_LOCK_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** Optimistic-lock guarded · `30 req/min` per user.
- **Requirements:** `AI-07`, `A-MEM-02`, `PAC-17`, `OQ-42`.

#### 12. `PATCH /api/v1/ai/memory/{memoryId}`
- **Purpose:** Correct `memoryValue`, disable (`DISABLED`), or re-enable (`APPROVED`, requiring existing `approvedByUserAt`) a memory item (`A-MEM-04`, `AC-14`). Appends `memory_consent_logs`.
- **Auth / AuthZ:** Authenticated JWT · Ownership `(memoryId, sub)`.
- **Request Schema:** `{ memoryValue?, approvalStatus? ("APPROVED"|"DISABLED"), expectedVersion? }`.
- **Response (`200 OK`):** Updated `FinancialMemoryDto`.
- **Status & Errors:** `200`, `400`, `401`, `404 RESOURCE_NOT_FOUND`, `409 OPTIMISTIC_LOCK_CONFLICT`, `422 MEMORY_APPROVAL_REQUIRED`, `429`.
- **Idempotency / Rate Limit:** Optimistic-lock guarded · `30 req/min` per user.
- **Requirements:** `AI-07`, `A-MEM-04`, `AC-14`.

#### 13. `DELETE /api/v1/ai/memory/{memoryId}`
- **Purpose:** Delete a memory item, cascade-purge any derived conversation summaries referencing it (`A-MEM-04`), and append `DELETED` + `CASCADE_SUMMARY_PURGED` in `memory_consent_logs` (`AC-14`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(memoryId, sub)`.
- **Response (`204 No Content`):** Empty body.
- **Status & Errors:** `204`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `30 req/min` per user.
- **Requirements:** `AI-07`, `A-MEM-04`, `AC-14`, `OQ-22`.

#### 14. `GET /api/v1/ai/memory/settings`
- **Purpose:** Retrieve user-level AI memory & history opt-in/opt-out preferences *(preflight addendum `PF-03` — `A-MEM-04`, `OQ-43`)*.
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Response (`200 OK`):** `{ memoryEnabled: boolean, defaultHistoryEnabled: boolean, version, updatedAt }`.
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `AI-07`, `A-MEM-04`, `OQ-43`.

#### 15. `PATCH /api/v1/ai/memory/settings`
- **Purpose:** Globally enable or disable optional financial memory injection and default conversation history saving (`A-MEM-04`, `AC-14`, `OQ-43`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Request Schema:** `{ memoryEnabled?, defaultHistoryEnabled?, expectedVersion? }`.
- **Response (`200 OK`):** Updated memory settings DTO.
- **Status & Errors:** `200`, `400`, `401`, `409 OPTIMISTIC_LOCK_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** Optimistic-lock guarded · `30 req/min` per user.
- **Requirements:** `AI-07`, `A-MEM-04`, `AC-14`, `OQ-43`.

### 2.3 AI Usage & Quota Status (`/api/v1/ai/usage`) — 1 Endpoint

#### 16. `GET /api/v1/ai/usage`
- **Purpose:** Expose authenticated user's current daily AI message and token consumption against platform-managed quotas (`DEC-11`, `OQ-45`, `A-OBS-03`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Response (`200 OK`):** `{ quotaDateUtc (YYYY-MM-DD), messagesUsedToday, dailyMessageLimit (configurable OQ-45), remainingMessages, tokensUsedToday, dailyTokenLimit (configurable OQ-45), remainingTokens, resetsAtUtc }`.
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `DEC-11`, `AI-16`, `A-OBS-03`, `OQ-45`.

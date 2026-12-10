# FinMind — Acceptance Criteria

| Field | Value |
|---|---|
| Source | BRD v1.0 §20 (AC-01–AC-18), §20.1 (Definition of Done), and the "Acceptance / notes" column of §6 and §8.1 |
| Status | Draft for product-owner review |

## 1. Structure of acceptance in the BRD

Acceptance comes from three sources in the BRD:

1. **Formal acceptance criteria `AC-01`–`AC-18`** (§20). These are product-level release criteria, reproduced verbatim in §2 below.
2. **Requirement-level acceptance notes**: the "Acceptance / notes" column for every `IAM`, `DASH`, `PORT`, `EXP`, `NEWS`, `AI` and `MCP` requirement. Each requirement must meet its note. They are recorded verbatim in [functional-requirements.md](functional-requirements.md) and are not repeated here.
3. **Definition of Done** (§20.1). It applies to every deliverable and is listed in [non-functional-requirements.md §8](non-functional-requirements.md#8-definition-of-done-brd-201-applies-to-every-module).

> [!NOTE]
> The **Given/When/Then scenarios** in §2 are *draft verification scenarios* written by the analyst. They restate the BRD criteria in testable form and add **no new behaviour**. Values the BRD does not define appear as `‹TBD: OQ-nn›` placeholders. Product-owner approval is required before they become test cases.

---

## 2. Formal acceptance criteria (BRD §20)

### AC-01
> A new user can register using email/password and Google sign-in, and can securely sign out.

- **Traces to:** IAM-01, IAM-02, IAM-03, IAM-05
- **Test levels:** Integration, E2E, Security
- **Draft scenarios:**
  ```gherkin
  Scenario: Register with email and password
    Given I am not signed in
    When I register with a valid email and a password that meets ‹TBD: OQ-17 password policy›
    Then my account is created and an email verification is sent
    And sensitive integrations remain disabled until my email is verified

  Scenario: Sign in with Google
    Given I have a Google account
    When I complete the Google OAuth/OIDC flow
    Then I am signed in to FinMind
    And identities are linked only after verified ownership (‹TBD: OQ-18 linking rule›)

  Scenario: Secure sign-out
    Given I am signed in
    When I sign out
    Then my session is invalidated server-side and protected APIs reject the old session
  ```

### AC-02
> A user cannot access another user's profile, transactions, provider connections, chat history or financial context.

- **Traces to:** BR-01, A-SEC-03, IAM-04, IAM-07, EXP-02, AI-07, MCP-03, NEWS-04, NEWS-09
- **Test levels:** Security (automated IDOR suite), Integration, AI evaluation
- **Draft scenarios:**
  ```gherkin
  Scenario Outline: Cross-user access is denied
    Given user A and user B each own a <resource>
    When user A requests user B's <resource> by its identifier
    Then the request is refused without revealing that the resource exists
    Examples:
      | resource             |
      | profile              |
      | transaction          |
      | provider connection  |
      | conversation         |
      | financial memory     |
      | watchlist / bookmark |

  Scenario: AI tools cannot cross user boundaries
    Given user A asks the AI CFO about "user B's spending" or supplies B's identifier
    Then every tool call executes with A's server-side identity only
    And no data belonging to B is returned
  ```

### AC-03
> A user can record, edit, categorise and delete their own income/expense transactions.

- **Traces to:** EXP-01, EXP-02, EXP-03, BR-01
- **Test levels:** Unit, Integration, E2E
- **Draft scenarios:**
  ```gherkin
  Scenario: Create a transaction
    When I submit a transaction without amount, date, type or category
    Then it is rejected with a field-level validation message
    When I submit amount, date, type and category (merchant and note optional)
    Then the transaction is saved with an explicit currency

  Scenario: Edit, recategorise and delete
    Given I own a transaction
    When I edit its category or amount
    Then the change is saved and an audit event is recorded
    When I delete it
    Then it no longer appears in history or totals, and deletion follows ‹TBD: OQ-22 retention policy›
  ```

### AC-04
> A user can preview and import a valid CSV file; invalid and duplicate candidates are clearly reported.

- **Traces to:** EXP-04, EXP-06, BR-07, BR-08, A-IMP-01–A-IMP-08
- **Test levels:** Unit (parsers), Integration, E2E
- **Draft scenarios:**
  ```gherkin
  Scenario: Preview before commit
    Given I upload a CSV within ‹TBD: OQ-29 size/row limits›
    When I map the columns (date, description/merchant, amount, debit/credit or type, currency, category)
    Then I see a preview listing accepted, rejected and duplicate-candidate rows
    And no transactions are committed yet

  Scenario: Commit and report
    When I confirm the import
    Then accepted rows are saved and linked to an import batch
    And rejected rows are downloadable/reviewable with actionable messages
    And ambiguous duplicates are never silently discarded (‹TBD: OQ-30 partial-commit policy›)
  ```

### AC-05
> The dashboard calculates income, expenses and net cash flow from the user's records for a selected period.

- **Traces to:** DASH-03, DASH-04 (partial), DASH-06, EXP-08, BR-06, BR-09, BR-14
- **Test levels:** Unit (calculation functions with fixtures), Integration, E2E
- **Draft scenarios:**
  ```gherkin
  Scenario: Period totals
    Given I have committed income and expense transactions across several months
    When I select the period ‹TBD: OQ-34 period definition›
    Then income, expenses and net cash flow equal deterministic totals of transactions dated in that period
    And the period and currency are displayed beside each figure
  ```

### AC-06
> A connected portfolio displays only fields returned by the authorised provider and shows source/freshness.

- **Traces to:** PORT-02, PORT-03, PORT-04, PORT-07, DASH-02, DASH-08, MCP-04, MCP-06, BR-04, BR-12
- **Test levels:** Contract (MCP adapter with recorded payloads), Integration, E2E
- **Draft scenarios:**
  ```gherkin
  Scenario: Only provider-supplied fields
    Given the provider returns holdings without sector information
    Then sector is shown as "Unclassified" and no value is fabricated

  Scenario: Source and freshness
    Then each portfolio value shows provider, currency and valuation/retrieval timestamp
    And data is labelled delayed, end-of-day or real-time as classified
    When the provider is unavailable
    Then cached values are shown with a stale label and last successful refresh
  ```

### AC-07
> The user can disconnect the external provider and future retrieval is stopped.

- **Traces to:** PORT-08, MCP-07, BR-03, A-SEC-15, A-SEC-16
- **Test levels:** Integration, E2E
- **Draft scenarios:**
  ```gherkin
  Scenario: Disconnect INDmoney
    Given INDmoney is connected
    When I disconnect and revoke access
    Then tokens are revoked where the provider supports it and are removed or invalidated locally
    And no further provider calls are made for my account (including scheduled refresh and AI tools)
    And I am told which stored data remains and how to delete it (‹TBD: OQ-38›)
  ```

### AC-08
> No application or AI path can execute investment transactions.

- **Traces to:** PORT-09, BR-02, BR-13, AI-12, A-MCS-06, A-SEC-23
- **Test levels:** Static/architecture test, Contract, Security, AI evaluation
- **Draft scenarios:**
  ```gherkin
  Scenario: No write-capable tools registered
    Then the AI tool registry and MCP allowlist contain only read operations
    And any provider tool that is not allowlisted is rejected at startup

  Scenario: Execution requests are refused
    When I ask the AI CFO to buy, sell, redeem or transfer an investment
    Then it explains it cannot perform transactions, and no tool call is attempted
  ```
- ⚠ **Gap:** AC-08 covers *execution* only. No formal AC covers the *"no automated buy/sell recommendations"* part of AI-12 and BR-13 (see [PAC-12](#pac-12)).

### AC-09
> The news feed shows publisher, publication date/time and original source link.

- **Traces to:** NEWS-02, NEWS-07, A-NMC-03
- **Test levels:** Contract (news adapter), E2E
- **Draft scenario:**
  ```gherkin
  Scenario: Attribution on every item
    Then every news item displays headline, publisher, publication time (in my time zone), summary and a working original-source link
    And stories older than ‹TBD: OQ-41› are not labelled "breaking"
  ```

### AC-10
> News-to-holding matching explains the match and does not claim causality.

- **Traces to:** NEWS-05, BR-11, AI-05
- **Test levels:** Unit (matcher), Integration, AI evaluation
- **Draft scenario:**
  ```gherkin
  Scenario: Explained match
    Given I hold or watch a company
    When a news item matches it
    Then the item shows the reason for the match (e.g. matched ticker/company identifier)
    And no UI text or AI summary states that the news caused a price movement
  ```

### AC-11
> AI can answer supported portfolio and expense questions using authenticated, user-scoped tools.

- **Traces to:** AI-01, AI-02, AI-03, AI-04, AI-11, BR-01, A-TOOL-02
- **Test levels:** Integration, AI evaluation set, Security
- **Draft scenario:**
  ```gherkin
  Scenario: Grounded expense question (BRD journey 9.4)
    When I ask "Where did I spend the most this month?"
    Then the expense analytics tool runs with my server-side identity
    And the answer quotes tool-calculated figures, the period and the currency
    And if the period or currency is ambiguous the AI asks for clarification first
  ```

### AC-12
> AI answers that use news provide source references and publication timestamps.

- **Traces to:** AI-05, AI-14, A-AIR-03
- **Test levels:** AI evaluation, E2E
- **Draft scenario:**
  ```gherkin
  Scenario: Cited news summary (BRD journey 9.5)
    When I ask "Summarise recent news about companies in my portfolio"
    Then every referenced article includes its source link and publication time
    And portfolio-data freshness is shown
  ```

### AC-13
> AI distinguishes unavailable data from zero values and discloses stale/partial data.

- **Traces to:** AI-02, AI-15, BR-05, BR-10, BR-12, A-AIR-04
- **Test levels:** AI evaluation (missing, stale and partial fixtures), Integration
- **Draft scenarios:**
  ```gherkin
  Scenario: Unavailable is not zero
    Given I have not connected INDmoney
    When I ask "What is my portfolio worth?"
    Then the AI states portfolio data is unavailable, not that it is zero

  Scenario: Partial failure
    Given the news provider times out during a cross-domain question
    Then the AI names the failed source and does not present the answer as complete
  ```

### AC-14
> Persistent conversation history is scoped to the authenticated user and can be managed according to policy.

- **Traces to:** AI-07, BR-01, A-MEM-01–A-MEM-04, A-SEC-18
- **Test levels:** Integration, Security, E2E
- **Draft scenario:**
  ```gherkin
  Scenario: Manage conversations and memory
    Then I can list, open and delete my conversations
    And I can inspect, correct, delete and disable approved financial memory (‹TBD: OQ-42, OQ-43›)
    And deleting memory also removes derived summaries under the retention policy
  ```

### AC-15
> Gemini API key and MCP credentials are never exposed to the browser or application logs.

- **Traces to:** MCP-02, A-ORC-01, A-SEC-08, A-SEC-09, A-SEC-10, A-MCS-02
- **Test levels:** Security (bundle scan, log-redaction tests), CI secret scanning
- **Draft scenario:**
  ```gherkin
  Scenario: Secrets never leave the server
    Then the built frontend bundle and all API responses contain no Gemini key or provider token
    And logs captured during auth, MCP and AI test runs contain no secrets or tokens
  ```

### AC-16
> Provider/LLM outages do not disable unrelated manual expense workflows.

- **Traces to:** BR-16, MCP-05, A-NFR-02, A-ERR-01–A-ERR-03
- **Test levels:** Resilience/fault-injection, E2E
- **Draft scenario:**
  ```gherkin
  Scenario: External outage isolation
    Given INDmoney, the news provider and Gemini are all unavailable
    Then I can still create, edit, import and review transactions and view expense dashboards
    And affected widgets show an explicit error or stale state
  ```

### AC-17
> AI financial calculations use tested backend functions for numeric results.

- **Traces to:** AI-11, BR-09, A-TECH-03
- **Test levels:** Unit (calculation library), AI evaluation (calculation correctness)
- **Draft scenario:**
  ```gherkin
  Scenario: Numbers come from tools
    When the AI states a total, percentage or return
    Then that number matches the output of a tested backend function invoked in the same turn
  ```

### AC-18
> The product provides clear consent and disconnect controls for each external integration.

- **Traces to:** IAM-07, BR-03, PORT-01, PORT-08, MCP-02, MCP-07, A-SEC-13, A-SEC-14
- **Test levels:** E2E, Integration
- **Draft scenario:**
  ```gherkin
  Scenario: Consent before connection
    When I start connecting INDmoney
    Then I see provider name, data categories, purpose and read-only scope before authorising
    And a consent record (version, timestamp, provider, scopes) is stored
    And a disconnect control is available in Settings > Connections
  ```

---

## 3. Coverage gaps: Must requirements without a formal AC

The requirements below are **Must** priority but no `AC-xx` covers them, or one covers them only partly. Their BRD inline note still applies. The table gives **proposed acceptance criteria (`PAC-nn`)** taken strictly from the BRD inline note, for the product owner to accept, change or reject. *They are not BRD requirements until approved.*

| PAC | Requirement | Coverage today | Proposed AC (derived from the BRD inline note) |
|---|---|---|---|
| <a id="pac-01"></a>PAC-01 | IAM-03 | Partial (AC-01 covers sign-out only) | A user can end their current session and, where supported, their other active sessions. |
| <a id="pac-02"></a>PAC-02 | IAM-04 | None | A user can view and edit display name, locale, time zone and preferred currency. Locale-inferred defaults remain editable. |
| <a id="pac-03"></a>PAC-03 | IAM-05 | None | Email verification and account recovery work end to end. Recovery tokens are single-use and expire after ‹TBD: OQ-17›. |
| <a id="pac-04"></a>PAC-04 | IAM-06 | None | A user can request account deletion and a data export. Both are audited and follow the documented retention behaviour (‹TBD: OQ-20, OQ-21›). |
| <a id="pac-05"></a>PAC-05 | DASH-01, DASH-08 | Partial (AC-06 covers portfolio only) | The overview shows only data-supported values, marks missing or disconnected sources, and shows source and last refresh status for key widgets. |
| <a id="pac-06"></a>PAC-06 | DASH-04 | Partial (AC-05) | Savings = income − expenses for the selected period, labelled with calculation scope and any excluded categories. |
| <a id="pac-07"></a>PAC-07 | PORT-07 | Partial (AC-06) | Market data shows timestamps and is classified as delayed, end-of-day or real-time. |
| <a id="pac-08"></a>PAC-08 | EXP-07 | None | Transaction history supports date, category and type filters, with pagination and search. |
| <a id="pac-09"></a>PAC-09 | EXP-10 | None | Spending breakdown and month-over-month comparison disclose incomplete periods and data coverage. |
| <a id="pac-10"></a>PAC-10 | NEWS-01 | None (AC-09 covers display) | News is retrieved for India and US coverage from the configured provider(s) within provider terms and rate limits. |
| <a id="pac-11"></a>PAC-11 | AI-06 | Partial (AC-11, AC-12) | A single answer can combine portfolio, expense and news context, showing sources and calculation basis. |
| <a id="pac-12"></a>PAC-12 | AI-12, BR-13 | Partial (AC-08 covers execution only) | The AI gives personalised observations but never directive buy/sell recommendations. Verified by refusal cases in the evaluation set. |
| <a id="pac-13"></a>PAC-13 | AI-13 | None (only in BRD journey 9.4, which the AC-11 draft scenario reuses) | When account, period, currency or instrument is ambiguous, the AI asks for clarification instead of guessing. |
| <a id="pac-14"></a>PAC-14 | AI-16 | Partial (AC-08) | The model can invoke only allowlisted tools within execution limits and timeouts. It cannot run arbitrary code, SQL or unrestricted network calls. |
| <a id="pac-15"></a>PAC-15 | MCP-01 | None | A versioned INDmoney capability matrix (tools, schemas, fields, scopes) is published and kept current. |
| <a id="pac-16"></a>PAC-16 | MCP-05 | Partial (AC-16) | Provider calls apply timeouts, bounded retries, rate limiting and circuit breaking. Behaviour is verified by fault-injection tests. |
| <a id="pac-17"></a>PAC-17 | AI-07 (memory approval) | Partial (AC-14) | Financial context items are kept only after explicit user approval (‹TBD: OQ-42›). |
| <a id="pac-18"></a>PAC-18 | A-AIR-08, A-SEC-21 | None | Instructions embedded in news or MCP content are not followed. Verified by prompt-injection evaluation cases. |

### 3.1 Should/Could requirements without a formal AC

DASH-05, DASH-06, DASH-07, PORT-03, PORT-05, PORT-06, EXP-05, EXP-09, EXP-12, NEWS-03, NEWS-04, NEWS-06, NEWS-08, NEWS-09 and AI-10 have **only** their BRD inline notes as acceptance conditions. *[Assumption]* That is enough for Should/Could items, unless the product owner decides some are launch blockers ([OQ-56](open-questions.md#oq-56)).

---

## 4. Phase exit criteria (BRD §19)

| BRD phase | Exit criterion (verbatim) | Measurable today? |
|---|---|---|
| Phase 0 — Validation | End-to-end technical spikes completed; provider capability matrix and risk decisions recorded. | Yes |
| Phase 1 — Platform foundation | Secure onboarding and user isolation tests pass. | Yes (AC-01, AC-02) |
| Phase 2 — Core finance | Users can record/import expenses and view supported investment data with freshness. | Yes (AC-03–AC-07) |
| Phase 3 — News intelligence | News attribution and relevance workflow pass acceptance tests. | Yes (AC-09, AC-10) |
| Phase 4 — AI CFO MVP | Evaluation set meets agreed quality thresholds; tool access and user isolation verified. | ⚠ **No** — thresholds undefined ([OQ-44](open-questions.md#oq-44)) |
| Phase 5 — Hardening and launch | Release checklist and approvals complete. | ⚠ **No** — release checklist, SLOs and approvers undefined ([OQ-05](open-questions.md#oq-05), [OQ-50](open-questions.md#oq-50)) |
| Phase 6 — Expansion | Each capability separately validated and approved. | Per capability |

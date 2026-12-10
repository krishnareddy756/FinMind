# FinMind — RabbitMQ Asynchronous Event Catalog & Topology

| Field | Value |
|---|---|
| SDD Phase | Phase 3 — API and Event Contract Specifications |
| Status | **Proposed — Pending Product-Owner & Engineering Review** |
| Date | 10 December 2026 |
| Broker & Exchange | RabbitMQ · Topic Exchange `finmind.events` (durable) · Retry Exchange `finmind.retry` · Dead-Letter Exchange `finmind.dlx` |
| Machine-Readable Schemas | [contracts/events/](../../contracts/events/) (`event-envelope.v1.schema.json` + 11 event payload JSON Schemas, Draft 2020-12) |
| Governing Decisions | [DEC-03](../decisions/decision-register.md#dec-03), [ADR-004](../architecture/architecture-decisions.md#adr-004), [DMD-007](../data-models/data-model-decisions.md#dmd-007) |

---

## 1. Reconciliation of Phase 1 RabbitMQ Workflow Inventory

Per Phase 3 §6, the discrepancy between the six rows reported in Phase 1 [service-interaction-matrix.md §3](../architecture/service-interaction-matrix.md#3-asynchronous-rabbitmq-interaction-matrix), the conceptual catalogue in [communication-architecture.md §4.2](../architecture/communication-architecture.md#42-conceptual-event-catalogue-and-ownership), and [microservice-boundaries.md §2](../architecture/microservice-boundaries.md#2-detailed-microservice-boundary-specifications) is formally reconciled as follows:

- **Why the count looked inconsistent in Phase 1:** `service-interaction-matrix.md §3` listed **6 table rows** by splitting *Expense Change* and *Portfolio Snapshot Updated* into two rows (both serving *Dashboard Projection Refresh*) while combining *Account Export* and *Account Deletion* into a single Data Rights row — giving 5 conceptual domains across 6 rows. Meanwhile, `communication-architecture.md §4.2` enumerated **11 routing keys** (including `consent.granted.v1` and optional `identity.session.revoked.v1`), and `microservice-boundaries.md §2.4` mentioned an optional self-consumed `expense.import.parse-requested.v1`.
- **Authoritative Reconciled MVP Inventory — Exactly 6 Canonical Asynchronous Workflows (10 Mandatory Events + 1 Conditional Event):**
  1. **Audit Ingestion** (`audit.event.v1`)
  2. **Consent Grant, Revocation & Cleanup** (`consent.granted.v1`, `consent.revoked.v1` — adding `q.news.consent-revoked` per preflight finding `PF-01`)
  3. **Dashboard Projection Refresh** (`expense.transactions.changed.v1`, `portfolio.snapshot.updated.v1`)
  4. **Portfolio Background Synchronization** (`portfolio.sync.requested.v1`, also triggered on `consent.granted.v1`)
  5. **Account Data Export (`IAM-06`)** (`identity.user.export-requested.v1`, `datarights.service-export.completed.v1` — symmetrical across all 6 downstream services per `PF-02`)
  6. **Account Deletion (`IAM-06`)** (`identity.user.deletion-requested.v1`, `datarights.service-deletion.completed.v1`)
- **Explicit Disposition of Phase 1 Optional Items (Zero Invented Workflows):**
  - `identity.session.revoked.v1`: Retained as **Conditional / Optional** (schema provided) — required ONLY if `api-gateway` is deployed without direct read access to `identity-service`'s Redis `id:rev:<jti>` denylist.
  - `expense.import.parse-requested.v1`: **Deferred / Excluded from MVP** — CSV/XLSX parsing runs synchronously within the `10s` import budget for MVP limits (`OQ-29`); re-evaluate only if PO approves multi-tens-of-MB files.

---

## 2. Exchange, Queue, Retry & Dead-Letter Topology

```mermaid
flowchart LR
    OUT["Producers (7 Services)<br/>Local PostgreSQL outbox_events<br/>(Transactional Outbox)"] -->|"AMQP Publish (persistent)"| EX(("Topic Exchange:<br/>finmind.events"))

    EX -->|"audit.event.v1"| Q1["q.consent.audit-events"]
    EX -->|"consent.granted.v1"| Q2["q.portfolio.consent-granted"]
    EX -->|"consent.revoked.v1"| Q3["q.portfolio.consent-revoked<br/>q.analytics.consent-revoked<br/>q.news.consent-revoked"]
    EX -->|"expense.transactions.changed.v1"| Q4["q.analytics.expense-changed"]
    EX -->|"portfolio.snapshot.updated.v1"| Q5["q.analytics.portfolio-updated"]
    EX -->|"portfolio.sync.requested.v1"| Q6["q.portfolio.sync-worker"]
    EX -->|"identity.user.export-requested.v1<br/>identity.user.deletion-requested.v1"| Q7["6 Per-Service Data-Rights Queues:<br/>q.&lt;svc&gt;.datarights"]
    EX -->|"datarights.service-export.completed.v1<br/>datarights.service-deletion.completed.v1"| Q8["q.identity.datarights-replies"]

    Q1 & Q2 & Q3 & Q4 & Q5 & Q6 & Q7 & Q8 -.->|"Transient Fail (Attempt 1..3)"| RETRY(("Delay Retry Exchange:<br/>finmind.retry<br/>TTL: 5s → 30s → 120s"))
    RETRY -.->|"TTL Expired → Re-deliver"| EX
    Q1 & Q2 & Q3 & Q4 & Q5 & Q6 & Q7 & Q8 -.->|"Retries Exhausted OR Schema Error"| DLX(("Dead-Letter Exchange:<br/>finmind.dlx"))
    DLX --> DLQ["Per-Consumer DLQs:<br/>dlq.&lt;consumer&gt;.&lt;purpose&gt;"]
```

---

## 3. Master RabbitMQ Event Catalog (`10` Mandatory + `1` Conditional Events)

Every event uses durable exchange **`finmind.events`**, version **`v1`**, local **`outbox_events`** publishing (`DMD-007`), and consumer **`processed_events`** deduplication (`A-NFR-04`).

| # | Workflow | Event Name / Routing Key | Ver | Publisher(s) | Consumer(s) & Queue(s) | Envelope Identity & Trace Fields | Idempotency Strategy | Retry & DLQ Policy | JSON Schema |
|---:|---|---|---|---|---|---|---|---|---|
| 1 | **1. Audit Ingestion** | `audit.event.v1` | `v1` | All 7 domain services | `consent-service` (`q.consent.audit-events`) | `eventId`, `aggregateId`, `userId` (nullable only for pre-auth fail), `correlationId`, `causationId`, `occurredAt` | `PK(eventId)` in `consent_audit_db.audit_events` + `processed_events` | 3 TTL retries (`5s/30s/120s`) → `dlq.consent.audit-events` | [audit-event.v1.schema.json](../../contracts/events/audit-event.v1.schema.json) |
| 2 | **2. Consent & Cleanup** | `consent.granted.v1` | `v1` | `consent-service` | `portfolio-service` (`q.portfolio.consent-granted`) | `eventId`, `aggregateId` (`externalConnectionId`), `userId`, `correlationId`, `causationId`, `occurredAt` | `processed_events(eventId)` + upsert `provider_connection_refs` by `externalConnectionId` | 3 retries → `dlq.portfolio.consent-granted` | [consent-granted.v1.schema.json](../../contracts/events/consent-granted.v1.schema.json) |
| 3 | **2. Consent & Cleanup** | `consent.revoked.v1` | `v1` | `consent-service` | `portfolio-service` (`q.portfolio.consent-revoked`), `analytics-service` (`q.analytics.consent-revoked`), `news-service` (`q.news.consent-revoked` — `PF-01`) | `eventId`, `aggregateId` (`consentRecordId`), `userId`, `correlationId`, `causationId`, `occurredAt` | `processed_events(eventId)` + idempotent state `REVOKED` & cache/match purge (`OQ-38`) | 3 retries → per-consumer `dlq.<svc>.consent-revoked` | [consent-revoked.v1.schema.json](../../contracts/events/consent-revoked.v1.schema.json) |
| 4 | **3. Dashboard Refresh** | `expense.transactions.changed.v1` | `v1` | `expense-service` | `analytics-service` (`q.analytics.expense-changed`) | `eventId`, `aggregateId` (`transactionId` or `importBatchId`), `userId`, `correlationId`, `causationId`, `occurredAt` | `processed_events(eventId)` + idempotent recompute by `(userId, affectedPeriodYm[])` & Redis `ana:dash:*` flush | 3 retries → `dlq.analytics.expense-changed` | [expense-transactions-changed.v1.schema.json](../../contracts/events/expense-transactions-changed.v1.schema.json) |
| 5 | **3. Dashboard Refresh** | `portfolio.snapshot.updated.v1` | `v1` | `portfolio-service` | `analytics-service` (`q.analytics.portfolio-updated`) | `eventId`, `aggregateId` (`snapshotId`), `userId`, `correlationId`, `causationId`, `occurredAt` | `processed_events(eventId)` + idempotent projection refresh if `retrievedAt >= current` | 3 retries → `dlq.analytics.portfolio-updated` | [portfolio-snapshot-updated.v1.schema.json](../../contracts/events/portfolio-snapshot-updated.v1.schema.json) |
| 6 | **4. Portfolio Sync** | `portfolio.sync.requested.v1` | `v1` | `portfolio-service` | `portfolio-service` (`q.portfolio.sync-worker`) | `eventId`, `aggregateId` (`connectionRefId`), `userId`, `correlationId`, `causationId`, `occurredAt` | `processed_events(eventId)` + Redis in-flight lock `port:sync:lock:<userId>:<provider>` | 3 retries (respecting provider `429 Retry-After`) → `dlq.portfolio.sync-worker` | [portfolio-sync-requested.v1.schema.json](../../contracts/events/portfolio-sync-requested.v1.schema.json) |
| 7 | **5. Account Export (`IAM-06`)** | `identity.user.export-requested.v1` | `v1` | `identity-service` | 6 downstream services: `q.{consent,expense,analytics,portfolio,news,ai-cfo}.datarights` | `eventId`, `aggregateId` (`requestId`), `userId`, `correlationId`, `causationId`, `occurredAt` | `processed_events(eventId)` + idempotent by `requestId` per service | 3 retries (`10s/60s/300s`) → `dlq.<svc>.datarights` | [identity-user-export-requested.v1.schema.json](../../contracts/events/identity-user-export-requested.v1.schema.json) |
| 8 | **5. Account Export (`IAM-06`)** | `datarights.service-export.completed.v1` | `v1` | `consent`, `expense`, `analytics` (`PF-02`), `portfolio`, `news`, `ai-cfo` | `identity-service` (`q.identity.datarights-replies`) | `eventId`, `aggregateId` (`requestId`), `userId`, `correlationId`, `causationId` (= parent `export-requested.eventId`), `occurredAt` | `processed_events(eventId)` + upsert `data_rights_service_tasks(request_id, target_service)` | 3 retries → `dlq.identity.datarights-replies` | [datarights-service-export-completed.v1.schema.json](../../contracts/events/datarights-service-export-completed.v1.schema.json) |
| 9 | **6. Account Deletion (`IAM-06`)** | `identity.user.deletion-requested.v1` | `v1` | `identity-service` | 6 downstream services: `q.{consent,expense,analytics,portfolio,news,ai-cfo}.datarights` | `eventId`, `aggregateId` (`requestId`), `userId`, `correlationId`, `causationId`, `occurredAt` | `processed_events(eventId)` + idempotent hard-delete / pseudonymize by `userId` & `requestId` | 3 retries (`10s/60s/300s`) → `dlq.<svc>.datarights` | [identity-user-deletion-requested.v1.schema.json](../../contracts/events/identity-user-deletion-requested.v1.schema.json) |
| 10 | **6. Account Deletion (`IAM-06`)** | `datarights.service-deletion.completed.v1` | `v1` | `consent`, `expense`, `analytics`, `portfolio`, `news`, `ai-cfo` | `identity-service` (`q.identity.datarights-replies`) | `eventId`, `aggregateId` (`requestId`), `userId`, `correlationId`, `causationId` (= parent `deletion-requested.eventId`), `occurredAt` | `processed_events(eventId)` + upsert `data_rights_service_tasks(request_id, target_service)` | 3 retries → `dlq.identity.datarights-replies` | [datarights-service-deletion-completed.v1.schema.json](../../contracts/events/datarights-service-deletion-completed.v1.schema.json) |
| 11* | *Conditional (Session Revoke)* | `identity.session.revoked.v1` | `v1` | `identity-service` | `api-gateway` (`q.gateway.session-revoked` — *enabled only if gateway doesn't share Redis `id:rev:*`*) | `eventId`, `aggregateId` (`sessionId`), `userId`, `correlationId`, `causationId`, `occurredAt` | `processed_events` / idempotent `jti` denylist insert | 3 retries (`2s/10s/30s`) → `dlq.gateway.session-revoked` | [identity-session-revoked.v1.schema.json](../../contracts/events/identity-session-revoked.v1.schema.json) |

---

## 4. Transactional Outbox, Retry, DLQ & Poison-Message Policies

1. **Transactional Outbox (`DMD-007`):** Producers **never** publish directly to RabbitMQ inside a business transaction. They insert into local `outbox_events(status = 'PENDING')` in the same PostgreSQL ACID transaction as the domain mutation. A background outbox relay publishes with RabbitMQ Publisher Confirms and marks `status = 'PUBLISHED'`.
2. **Idempotent Consumers (`A-NFR-04`):** Consumers open a local PostgreSQL transaction, check/insert `processed_events(event_id, event_type, consumer_name, correlation_id, processed_at)` (catching duplicate key violation as a clean `ACK`), apply the state change, and commit before sending AMQP `basicAck`.
3. **Retry vs Direct DLQ Classification:**
   - **Retryable (transient DB connection, temporary 503, lock contention):** `basicNack(requeue=false)` to `finmind.retry` with `x-retry-count` header incremented (`5s → 30s → 120s`, max 3 attempts; `10s → 60s → 300s` for `IAM-06` data-rights sagas).
   - **Non-Retryable (JSON Schema validation error, malformed JSON, unknown enum, permanent `4xx`):** Immediately route to `finmind.dlx` → `dlq.<consumer>.<purpose>` without wasting retries.
4. **Operational DLQ Governance (`A-OBS-02`):** Any DLQ message count `> 0` raises an alert referencing `correlationId` and `eventId` (zero raw PII/tokens in alert logs `A-OBS-06`). Replay is safe because every consumer enforces `processed_events` idempotency.
5. **AMQP Headers Standard:** Every message carries AMQP headers `x-correlation-id`, `x-causation-id`, `traceparent`, `x-schema-version` (`v1`), `x-event-type`, and `x-retry-count` (`0..3`).

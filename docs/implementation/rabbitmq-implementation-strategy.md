# FinMind — RabbitMQ Asynchronous Messaging Implementation Strategy

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(Blueprint only — ZERO listener/publisher Java code created yet)* |
| Messaging Stack | RabbitMQ `4.0-management-alpine` (local & Testcontainers; Amazon MQ for RabbitMQ in AWS) · `spring-boot-starter-amqp:4.2.0` (`amqp-client:5.37.1`) · Jackson 3 + JSON Schema Draft 2020-12 (`com.networknt:json-schema-validator`) |
| Authoritative Contracts | [RabbitMQ Event Catalog](../api-contracts/rabbitmq-event-catalog.md) · [Event Schema Specifications](../api-contracts/event-schema-specifications.md) · `contracts/events/*.schema.json` (`12` schemas) |
| Reconciled Inventory (`PF-05`) | **6 canonical workflows · 10 mandatory events + 1 conditional (`identity.session.revoked.v1`)** |

---

## 1. Exchange, Queue & Binding Provisioning Strategy

1. **Shared Exchanges (Declared Idempotently on Startup):**
   - `finmind.events` (`TopicExchange`, durable=true, autoDelete=false) — primary domain event bus.
   - `finmind.retry` (`DirectExchange`, durable=true) — routes transient failures into per-tier TTL delay queues that dead-letter back into `finmind.events` (preserving original routing key).
   - `finmind.dlx` (`DirectExchange`, durable=true) — terminal dead-letter exchange feeding per-consumer `dlq.<consumer>.<purpose>` queues.
2. **Consumer-Owned Queues:** Each consuming microservice declares **strictly its own** `@Bean Queue`, `Binding`, retry queues, and `dlq.*` via Spring AMQP `Declarables` so services remain independently deployable (`DEC-01`) with zero centralized broker-config coupling.

---

## 2. Transactional Outbox Publishing Pattern (`DMD-007`)

Producers NEVER call `RabbitTemplate.convertAndSend(...)` directly inside a business `@Transactional` method:
1. Inside the business PostgreSQL transaction, the service writes domain changes AND inserts a row into local `outbox_events(status = 'PENDING', event_type, routing_key, schema_version = 'v1', correlation_id, causation_id, user_id, payload)`.
2. Before inserting into `outbox_events`, `finmind-common-messaging` validates the serialized `EventEnvelope` against `contracts/events/<event>.schema.json` (in `local`/`test`/`staging` and fast-fail tests) and asserts zero forbidden secret keys (`accessToken`, `refreshToken`, `password`, `apiKey`).
3. **Outbox Relay Worker:** A lightweight scheduled poller (every `500ms`–`1000ms`, using `SELECT ... FROM outbox_events WHERE status = 'PENDING' ORDER BY created_at ASC LIMIT 50 FOR UPDATE SKIP LOCKED` for multi-replica safety) publishes each row with **RabbitMQ Publisher Confirms (`CORRELATED`)**, attaching AMQP headers `x-correlation-id`, `x-causation-id`, `traceparent`, `x-event-type`, `x-schema-version`, and `x-retry-count=0`.
4. Only after receiving broker `ACK` does the relay mark `status = 'PUBLISHED'` and `published_at = NOW()`. A nightly retention job prunes `PUBLISHED` rows older than `7 days`.

---

## 3. Idempotent Consumer, Retry & Dead-Letter Processing (`A-NFR-04`)

1. **Manual ACK Mode (`AcknowledgeMode.MANUAL` or Spring AMQP `RejectAndDontRequeueRecoverer`):** Never auto-requeue failing messages infinitely!
2. **Consumer Transaction & Deduplication:**
   - Validate incoming envelope against `contracts/events/<event>.schema.json`. On schema/deserialization error → immediately throw `NonRetryableMessageException` → route directly to `finmind.dlx` (`dlq.*`) without retries.
   - Restore `x-correlation-id`, `x-causation-id`, and `traceparent` into SLF4J MDC + OpenTelemetry span.
   - Open local PostgreSQL `@Transactional`, attempt `INSERT INTO processed_events(event_id, event_type, consumer_name, correlation_id, processed_at) ON CONFLICT DO NOTHING`. If `0` rows inserted (already processed), commit & `ACK` cleanly (idempotent skip!).
   - Execute domain handler and commit before sending broker `ACK`.
3. **Bounded Exponential Retry via Delay Queues:**
   - On transient error (`TransientDataAccessException`, lock timeout, temporary 503): inspect `x-retry-count`.
   - Standard workflows: attempt 1 → `5s` TTL queue, attempt 2 → `30s`, attempt 3 → `120s`; attempt > 3 → publish to `finmind.dlx` → `dlq.<consumer>.<purpose>`.
   - `IAM-06` data-rights sagas: `10s → 60s → 300s` (max 3 retries) → `dlq.<svc>.datarights`.
4. **Pruning:** Scheduled daily job deletes `processed_events` rows older than `30 days`.

---

## 4. Event-to-Implementation Owner Mapping (`11` Versioned Events)

| # | Event Routing Key | Publishing Service & Trigger | Consuming Service(s) & Queue(s) | Handler Behavior & Observability |
|---:|---|---|---|---|
| 1 | `audit.event.v1` | All 7 domain services (auth, consent, ledger mutation, MCP call, data rights) | `consent-service` → `q.consent.audit-events` | Scrub-check & append-only insert into `consent_audit_db.audit_events` (`PK = eventId`). |
| 2 | `consent.granted.v1` | `consent-service` (`POST /connections/{p}/callback`) | `portfolio-service` → `q.portfolio.consent-granted` | Upsert `provider_connection_refs` (zero tokens) & emit `portfolio.sync.requested.v1`. |
| 3 | `consent.revoked.v1` | `consent-service` (`DELETE /consents/{id}`, `/connections/{p}`, `IAM-06`) | `portfolio-service` (`q.portfolio.consent-revoked`), `analytics-service` (`q.analytics.consent-revoked`), `news-service` (`q.news.consent-revoked`, `PF-01`) | Halt sync + apply `OQ-38` cleanup; flush Redis `ana:dash:*` & `port:stale:*`; delete `HOLDING_REF` news matches. |
| 4 | `expense.transactions.changed.v1` | `expense-service` (CRUD & import commit) | `analytics-service` → `q.analytics.expense-changed` | Invalidate Redis `ana:dash:<userId>:*` & recompute `period_financial_summaries` / `dashboard_projections`. |
| 5 | `portfolio.snapshot.updated.v1` | `portfolio-service` (sync completion) | `analytics-service` → `q.analytics.portfolio-updated` | Invalidate Redis `ana:dash:<userId>:*` & upsert `net_worth_snapshots` / `dashboard_projections`. |
| 6 | `portfolio.sync.requested.v1` | `portfolio-service` (`POST /portfolio/refresh` or `consent.granted.v1`) | `portfolio-service` → `q.portfolio.sync-worker` | Acquire Redis lock `port:sync:lock:*`, broker token from `consent-service`, invoke read-only adapter, persist snapshot. |
| 7 | `identity.user.export-requested.v1` | `identity-service` (`POST /me/export-requests`) | All 6 downstream services → `q.<svc>.datarights` *(incl. `analytics-service`, `PF-02`)* | Export user rows to encrypted artifact ref; emit `datarights.service-export.completed.v1` with `causationId = eventId`. |
| 8 | `datarights.service-export.completed.v1` | All 6 downstream services | `identity-service` → `q.identity.datarights-replies` | Update `data_rights_service_tasks`; when all 6 complete, assemble bundle & mark `COMPLETED`. |
| 9 | `identity.user.deletion-requested.v1` | `identity-service` (`POST /me/deletion-requests`) | All 6 downstream services → `q.<svc>.datarights` | Hard-delete user rows / destroy OAuth tokens / flush Redis / pseudonymize statutory audit; emit completion reply. |
| 10 | `datarights.service-deletion.completed.v1` | All 6 downstream services | `identity-service` → `q.identity.datarights-replies` | Update `data_rights_service_tasks`; finalize `users.account_status = 'DELETED'` per `OQ-21`. |
| 11* | `identity.session.revoked.v1` *(Conditional)* | `identity-service` (logout / revoke-all) | `api-gateway` → `q.gateway.session-revoked` *(disabled while gateway reads Redis `id:rev:*` directly)* | Insert revoked `jti` into gateway cache until `expiresAt`. |

---

## 5. Observability & Local Testcontainers Testing

- **Metrics (`A-OBS-02`):** Export `finmind_outbox_pending_count`, `finmind_amqp_consumed_total{eventType,outcome}`, `finmind_amqp_retry_total`, and `finmind_amqp_dlq_depth{queue}` (CloudWatch alarm whenever DLQ depth `> 0`).
- **Integration Testing (`Testcontainers RabbitMQ` + `Awaitility 4.3.0`):** Every producer/consumer verifies (1) outbox commit → broker publish, (2) JSON Schema Draft 2020-12 compliance, (3) duplicate `eventId` redelivery produces zero duplicate side effects, (4) transient failure retries and succeeds, and (5) poison/invalid payload routes directly to `dlq.*` without retry loops.

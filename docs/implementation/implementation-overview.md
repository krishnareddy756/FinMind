# FinMind — SDD Phase 4 Implementation Overview & Cross-Phase Reconciliation

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint & Engineering Specification *(Specification only — ZERO production Java/React/SQL/Docker/CI code written)* |
| Status | **Proposed — Final Pre-Implementation Blueprint Pending Product-Owner Approval** |
| Date | 10 December 2026 |
| Authoritative Baselines | Phase 0 [Requirements](../requirements/functional-requirements.md) · Phase 1 [Architecture](../architecture/architecture-overview.md) (`ADR-001`–`014`) · Phase 2 [Data Models](../data-models/data-dictionary.md) (`DMD-001`–`016`) · Phase 3 [API & Event Contracts](../api-contracts/public-api-overview.md) |
| Architectural Mandate | **8 physical microservices from day one (`DEC-01` / `ADR-001`)** inside a single Git monorepo (`DEC-02`), PostgreSQL database-per-service (`DEC-05`), selective Redis (`DEC-06`), synchronous REST + justified RabbitMQ (`DEC-03`), Docker local first → AWS ECS Fargate later (`DEC-04`). |

---

## 1. Blueprint Objectives & Entry Readiness

This Phase 4 specification package (`docs/implementation/`, 14 documents) translates FinMind's approved requirements, system architecture, 61-table database design, 116 OpenAPI 3.1 operations, 17 read-only AI tools, and 11 RabbitMQ event schemas into an unambiguous engineering playbook so teams can execute **Milestone 1 (`M1`) through Milestone 11 (`M11`)** incrementally without architectural drift or hidden assumptions.

### Consolidated Platform Quantitative Baseline (Reconciled Across Phases 0–4)
| Dimension | Verified Count | Authoritative Source |
|---|---:|---|
| Physical Microservices | **8** (`api-gateway` + 7 domain services) | [microservice-boundaries.md](../architecture/microservice-boundaries.md) |
| PostgreSQL Databases / Tables | **7 DBs / 61 Tables** (`47` domain + `14` outbox/processed) | [data-dictionary.md](../data-models/data-dictionary.md) |
| Selective Redis Services | **6 Yes / 2 No** (`consent-service` & `expense-service` excluded) | [data-dictionary.md §5](../data-models/data-dictionary.md#5-consolidated-redis-key-namespace-governance-inventory-dec-06) |
| Public REST Operations | **94 `/api/v1/` + 1 JWKS** (`95` gateway routes) | [public-api-overview.md](../api-contracts/public-api-overview.md) |
| Internal REST Operations | **21 `/internal/v1/`** (strictly blocked at edge) | [internal-service-apis.md](../api-contracts/internal-service-apis.md) |
| Read-Only AI Tools | **17 allowlisted tools** (zero `userId`, zero write/trade) | [ai-tool-contracts.md](../api-contracts/ai-tool-contracts.md) |
| RabbitMQ Workflows / Events | **6 canonical workflows / 10 mandatory + 1 conditional events** | [rabbitmq-event-catalog.md](../api-contracts/rabbitmq-event-catalog.md) |
| Traced BRD Identifiers | **102 / 102** (`68` FRs + `16` BRs + `18` ACs) | [implementation-traceability-matrix.md](implementation-traceability-matrix.md) |

---

## 2. Preflight Reconciliation of Addenda `PF-01`–`PF-05`

All five Phase 3 preflight addenda were audited against BRD requirements, owning services, data models, and OpenAPI/JSON Schema contracts, and reconciled consistently across Phases 1–4:

| Addendum | Original Requirement(s) | Owning Service(s) | Smallest Necessary Change Applied | Affected Specifications Updated | Decision & Governance Status |
|---|---|---|---|---|---|
| **PF-01** | `PORT-08`, `MCP-07`, `NEWS-05`, `BR-03`, `AC-07` | `news-service` (consumer), `consent-service` (publisher) | Add `q.news.consent-revoked` binding to `consent.revoked.v1` so `news-service` clears `HOLDING_REF` entries in `article_relevance_matches` while preserving `WATCHLIST` matches. Zero DB schema changes. | Phase 1 `communication-architecture.md`, `service-interaction-matrix.md`, `microservice-boundaries.md`; Phase 3 `rabbitmq-event-catalog.md`, `api-design-standards.md`; `decision-register.md`. | **Reconciled (Engineering Consistency Fix)** — aligns Phase 1 with Phase 2/3. |
| **PF-02** | `IAM-06`, `PAC-04`, `OQ-20` | `analytics-service` (producer/consumer), `identity-service` (coordinator) | `analytics-service` consumes both `identity.user.export-requested.v1` and `identity.user.deletion-requested.v1` and publishes both completion events symmetrically with the other 5 downstream services. | Phase 1 `communication-architecture.md`, `service-interaction-matrix.md`, `microservice-boundaries.md`; Phase 3 `api-design-standards.md`; `decision-register.md`. | **Reconciled (Engineering Consistency Fix)** — export format remains `Pending` (`OQ-20`). |
| **PF-03** | `AI-07`, `A-MEM-04`, `AC-14`, `OQ-43` | `ai-cfo-service` (`ai_cfo_db`) | Add `ai_user_preferences` (`user_id PK`, `memory_enabled`, `default_history_enabled`, `version`, timestamps) to `ai_cfo_db` (`9 → 10` tables) backing `GET/PATCH /api/v1/ai/memory/settings`. | Phase 2 `ai-cfo-service-data-model.md`, `data-dictionary.md`, `cross-service-data-ownership.md`, `data-model-decisions.md` (`DMD-015`); Phase 3 `api-design-standards.md`; `decision-register.md`. | **Proposed (`DMD-015`) — Requires PO Confirmation alongside `OQ-43`** (history opt-out UX not silently finalized). |
| **PF-04** | `PORT-01`, `MCP-02`, `A-SEC-05`, `ADR-005`, `ADR-008` | `consent-service` (`consent_audit_db`) | Add ephemeral KMS-encrypted `oauth_auth_states` (`state_hash PK`, KMS-wrapped `code_verifier`, 10-min TTL, `consumed_at`) to `consent_audit_db` (`7 → 8` tables), keeping `consent-service` 100% Redis-free. | Phase 2 `consent-service-data-model.md`, `data-dictionary.md`, `cross-service-data-ownership.md`, `data-model-decisions.md` (`DMD-016`); Phase 3 `api-design-standards.md`; `decision-register.md`. | **Proposed (`DMD-016`) — Requires Security Confirmation**; INDmoney OAuth remains **Gated (`DEC-14` / `OQ-06`)**. |
| **PF-05** | `DEC-03`, `ADR-004` | Platform-wide (RabbitMQ topology) | Reconcile Phase 1's 6 table rows / 11 routing keys into exactly **6 canonical workflows** (`10` mandatory events + `1` conditional `identity.session.revoked.v1`); explicitly defer `expense.import.parse-requested.v1` pending `OQ-29`. | Phase 1 `communication-architecture.md`, `service-interaction-matrix.md`, `microservice-boundaries.md`; Phase 3 `rabbitmq-event-catalog.md`, `api-design-standards.md`; `decision-register.md`. | **Reconciled (Architecture Baseline)** — zero invented workflows. |

---

## 3. Cross-Phase Consistency Audit Summary

| Audit Check | Result | Verification Evidence |
|---|---|---|
| Every public endpoint has one real owning microservice | **PASS** | `94` `/api/v1/` (+ `1` JWKS) operations mapped 1:1 across 7 domain specs behind `api-gateway`. |
| Every internal endpoint follows the acyclic 4-layer DAG | **PASS** | All `21` `/internal/v1/` calls flow strictly downward (`L4 ai-cfo → L3 analytics/news → L2 expense/portfolio → L1 identity/consent`). Zero circular sync edges. |
| Every RabbitMQ event has a single schema, publisher, and explicit consumer(s) | **PASS** | `11` event schemas validated via JSON Schema Draft 2020-12 (`10` mandatory + `1` conditional) across `6` canonical workflows. |
| Database models support every field required by API contracts | **PASS** | `PF-03` (`ai_user_preferences`) and `PF-04` (`oauth_auth_states`) closed the only two missing table backings; all `61` tables map cleanly to OpenAPI DTOs. |
| Authorization rules consistent across public & internal contracts | **PASS** | Zero `userId` client/tool inputs; JWT/JWKS validated at edge and every downstream service; `404` anti-IDOR masking; `consent-service` token broker requires User JWT + `ServiceAuth`. |
| AI tools strictly read-only | **PASS** | `17` read-only tools only; zero write/trade/order/consent tools; static ArchUnit (`T-ARCH`) gate mandatory. |
| Zero cross-service database access or shared write tables | **PASS** | `7` exclusive PostgreSQL databases, `7` least-privilege DB users, `0` cross-service foreign keys. |
| Unresolved business/security/legal decisions preserved open | **PASS** | All `54` unresolved `OQ`s (`13` Blocked + `39` Pending + `2` Partially Resolved) remain explicitly flagged — zero silent finalization. |

---

## 4. Phase 4 Implementation Specification Index

1. [implementation-overview.md](implementation-overview.md) — Executive summary & `PF-01`–`PF-05` reconciliation
2. [monorepo-structure.md](monorepo-structure.md) — Repository layout, Maven multi-module & `libs/` rules
3. [backend-engineering-standards.md](backend-engineering-standards.md) — Java 21 / Spring Boot 4.2 layered conventions, security & observability
4. [frontend-engineering-standards.md](frontend-engineering-standards.md) — React/Vite/TypeScript SPA architecture & screen-to-API map
5. [dependency-version-baseline.md](dependency-version-baseline.md) — Verified Java, Spring, DB, Test & Frontend dependency versions
6. [service-implementation-specifications.md](service-implementation-specifications.md) — Per-service blueprint for all 8 microservices
7. [database-migration-strategy.md](database-migration-strategy.md) — Flyway ownership, migration groups for all 61 tables & Testcontainers
8. [rabbitmq-implementation-strategy.md](rabbitmq-implementation-strategy.md) — Outbox relay, idempotent consumers, retry/DLQ & schema validation
9. [testing-and-quality-strategy.md](testing-and-quality-strategy.md) — Test pyramid, AC-01–AC-18 verification & CI quality gates
10. [local-development-environment.md](local-development-environment.md) — Docker Compose topology, profiles, health checks & secrets
11. [ci-cd-strategy.md](ci-cd-strategy.md) — Path-filtered pipelines, security scanners, contract validation & promotion
12. [aws-deployment-implementation-plan.md](aws-deployment-implementation-plan.md) — Future ECS Fargate, ALB, RDS, MQ, KMS & IaC mapping
13. [milestone-implementation-roadmap.md](milestone-implementation-roadmap.md) — Dependency-ordered `M1`–`M11` milestones with explicit exit gates
14. [implementation-traceability-matrix.md](implementation-traceability-matrix.md) — End-to-end BRD → Service → DB → API/Event → Milestone → Test trace

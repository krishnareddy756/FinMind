# FinMind — CI/CD Pipeline & Release Governance Strategy

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(Blueprint only — ZERO `.github/workflows/*.yml` files created yet)* |
| Platform | GitHub Actions (`ubuntu-latest`, Docker enabled for Testcontainers `2.0.5`) → Amazon ECR → AWS ECS Fargate (`M10`) |
| Governing Decisions | [DEC-02](../decisions/decision-register.md#dec-02), [ADR-003](../architecture/architecture-decisions.md#adr-003), [ADR-014](../architecture/architecture-decisions.md#adr-014), `A-NFR-05`, `A-DOD-01`–`08` |

---

## 1. Path-Filtered Monorepo Pipeline Topology

To keep PR feedback fast while preserving independent deployability of all 8 microservices and the frontend:

| Workflow (Future `.github/workflows/`) | Trigger Filter | Jobs Executed | Mandatory Blocking Gate? |
|---|---|---|---|
| **`contracts-and-docs.yml`** | `contracts/**`, `docs/**`, `scripts/**` | Runs `scripts/validate-contracts.py` (OpenAPI 3.1 + `$ref` + JSON Schema Draft 2020-12 + negative `insights:write` test), markdown link check, and `openapi-typescript` frontend type drift check. | **Yes (Hard Fail)** |
| **`security-scan.yml`** | Every PR & `main` push | Gitleaks secret scan (`AC-15`), Semgrep/CodeQL SAST (`A-NFR-05`), OWASP Dependency-Check / Trivy SCA on Maven & npm lockfiles. | **Yes (Hard Fail on secrets or Critical/High CVEs)** |
| **`backend-ci.yml`** | `pom.xml`, `libs/**`, `services/<svc>/**` | Detects changed paths via `dorny/paths-filter`. If `libs/**` or root `pom.xml` changes → fans out matrix across all 8 services. Otherwise builds **only impacted services** via `./mvnw -pl services/<svc> -am verify`: Spotless format check, Maven Enforcer, unit tests, ArchUnit (`T-ARCH`), Testcontainers Postgres/RabbitMQ/Redis integration + IDOR (`T-SEC-ISO`) + secret-redaction (`T-SEC-SECRETS`), JaCoCo risk-tier checks, and Springdoc diff check. | **Yes (Hard Fail)** |
| **`frontend-ci.yml`** | `frontend/**`, `contracts/openapi/public-*.yaml` | `npm ci`, ESLint, Prettier check, `tsc --noEmit`, `openapi-typescript` drift check, Vitest + Testing Library unit/component suite, production `vite build`, and bundle secret grep (verifying zero `GEMINI_API_KEY` or internal URLs in `dist/`). | **Yes (Hard Fail)** |
| **`e2e-nightly.yml`** | Nightly schedule & release tags | Boots Docker Compose `full` profile, runs Playwright E2E (desktop + mobile viewports), `@axe-core/playwright` WCAG 2.2 AA audit, and resilience fault-injection suite (`T-RES`). | **Yes (Release Gate)** |
| **`release-service.yml`** | Merge to `main` (per changed service) / manual promotion | Builds multi-stage Docker image tagged `sha-<git_sha>` (immutable), runs Trivy container CVE scan + CycloneDX SBOM generation, pushes to Amazon ECR, deploys independently to ECS Fargate `dev` → `staging` → *(manual approval)* `prod`. | **Yes (Zero-downtime deploy)** |

---

## 2. Independent Service Release & Rollback Flow (Future AWS `M10`)

1. **Per-Service Artifact Promotion:** Each of the 8 microservices pushes to its own ECR repository (`finmind/api-gateway`, `finmind/expense-service`, etc.) and updates ONLY its own ECS Fargate Task Definition & Service. The frontend builds static assets pushed to versioned Amazon S3 + CloudFront invalidation.
2. **Database Migration Safety During Deploy:**
   - Flyway migrations run in expand-contract style (`database-migration-strategy.md §4`) before shifting ALB/Service Connect traffic to new ECS tasks (either via dedicated one-shot ECS migration task or locked Flyway startup check on single-task leader).
   - RDS automated snapshot taken prior to production schema migrations (`A-NFR-12`).
3. **Automated ECS Deployment Circuit Breaker:** Every ECS service enables `deploymentCircuitBreaker { enable = true, rollback = true }`. If new tasks fail `/actuator/health/readiness` probes or trip CloudWatch 5xx alarms during rolling replacement, ECS automatically rolls back to the previous task definition while expand-compatible schemas keep the prior version healthy.

---

## 3. Branch Protection & Merge Rules (`main`)

- Direct pushes to `main` blocked once M1 implementation starts; all changes land via Pull Requests.
- Required status checks: `contracts-and-docs`, `security-scan`, impacted `backend-ci` / `frontend-ci` matrix jobs, and code-owner review (with Security reviewer required on changes under `services/identity-service/**`, `services/consent-service/**`, `services/api-gateway/**`, `services/ai-cfo-service/src/**/guardrails/**`, and `infra/aws/**`).

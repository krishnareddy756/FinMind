# FinMind — Deployment and Infrastructure Architecture

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification *(Conceptual topology only — NO Dockerfiles, Compose files, Terraform, or cloud deployments created in Phase 1)* |
| Status | **Proposed — Pending Product-Owner & Infrastructure Review** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [DEC-02](../decisions/decision-register.md#dec-02), [DEC-04](../decisions/decision-register.md#dec-04), [DEC-05](../decisions/decision-register.md#dec-05), [DEC-06](../decisions/decision-register.md#dec-06), [ADR-014](architecture-decisions.md#adr-014) |

---

## 1. Deployment Strategy (`DEC-04`)

1. **Local Docker-First Development:** All 8 microservices, the React/Vite frontend, PostgreSQL (per-service logical databases), Redis, RabbitMQ, Mailpit (dev SMTP), and optional OpenTelemetry/Jaeger telemetry run locally via Docker Compose for fast, reproducible developer onboarding and zero cloud cost during build phases.
2. **Future AWS Production Deployment:** Designed cleanly for AWS ECS Fargate + ALB + Amazon RDS PostgreSQL + ElastiCache Redis + Amazon MQ (RabbitMQ) + Secrets Manager + KMS + CloudWatch + ECR + GitHub Actions CI/CD (BRD Appendix A). **No cloud resources are provisioned or billed in Phase 1**; AWS region (e.g., `ap-south-1` Mumbai candidate for Indian data residency — `OQ-04`) and staging/prod budgets remain subject to PO + Legal approval.

---

## 2. Future AWS Production Deployment Topology Diagram

```mermaid
flowchart TB
    subgraph Internet["Public Internet"]
        USER["Browser / Future Mobile Users"]
        EXT_API["External HTTPS Providers<br/>Google OIDC · Gemini API (Paid Tier)<br/>INDmoney MCP [Gated] · News [Gated] · FX [Pending] · SES"]
    end

    subgraph EdgeAWS["AWS Edge & Static Hosting"]
        CF["Amazon CloudFront + S3<br/>(React + Vite + TS Static Bundle)"]
        WAF["AWS WAF"]
    end

    subgraph VPC["AWS VPC (Region TBD — e.g. ap-south-1 Mumbai, OQ-04)"]
        subgraph PubSub["Public Subnets (Multi-AZ)"]
            ALB["Application Load Balancer<br/>(HTTPS TLS 1.2+ Termination)"]
            NAT["NAT Gateway<br/>(Controlled Egress to External APIs)"]
        end

        subgraph AppSub["Private Application Subnets — AWS ECS Fargate (Multi-AZ)"]
            ECS_GW["ECS Service: api-gateway"]
            ECS_ID["ECS Service: identity-service"]
            ECS_CON["ECS Service: consent-service"]
            ECS_EXP["ECS Service: expense-service"]
            ECS_ANA["ECS Service: analytics-service"]
            ECS_PORT["ECS Service: portfolio-service"]
            ECS_NEWS["ECS Service: news-service"]
            ECS_AI["ECS Service: ai-cfo-service"]
            OTEL["OTel Collector Sidecar / Service"]
        end

        subgraph DataSub["Private Data Subnets (Multi-AZ · No Public IP)"]
            RDS[("Amazon RDS PostgreSQL<br/>(Encrypted at Rest · Automated Backups)<br/>7 Isolated Databases + Least-Privilege Users:<br/>identity_db · consent_audit_db · expense_db<br/>analytics_db · portfolio_db · news_db · ai_cfo_db")]
            REDIS[("Amazon ElastiCache Redis<br/>(TLS + AUTH · Justified Workloads Only)")]
            AMQ[["Amazon MQ for RabbitMQ<br/>(TLS AMQPS · Multi-AZ Broker)"]]
        end
    end

    subgraph SecurityOps["AWS Security, Registry & Observability"]
        ECR["Amazon ECR<br/>(Immutable Signed Container Images)"]
        SM["AWS Secrets Manager<br/>(Per-Service Scoped Secrets)"]
        KMS["AWS KMS<br/>(Envelope Key — consent-service Only)"]
        CW["Amazon CloudWatch<br/>(Redacted Logs · Metrics · Alarms · Traces)"]
    end

    USER ==>|"HTTPS"| CF
    USER ==>|"HTTPS API"| WAF
    WAF ==> ALB
    ALB -->|"Private HTTP/HTTPS"| ECS_GW

    ECS_GW --> ECS_ID & ECS_CON & ECS_EXP & ECS_ANA & ECS_PORT & ECS_NEWS & ECS_AI

    ECS_ID & ECS_CON & ECS_EXP & ECS_ANA & ECS_PORT & ECS_NEWS & ECS_AI --- RDS
    ECS_GW & ECS_ID & ECS_ANA & ECS_PORT & ECS_NEWS & ECS_AI --- REDIS
    ECS_ID & ECS_CON & ECS_EXP & ECS_ANA & ECS_PORT & ECS_NEWS & ECS_AI -.->|"AMQPS"| AMQ

    ECS_ID & ECS_AI & ECS_PORT & ECS_NEWS & ECS_ANA -->|"Controlled Egress"| NAT
    NAT ==>|"HTTPS"| EXT_API

    ECS_CON --- KMS
    AppSub -.->|"Task IAM Role (Least Privilege)"| SM
    ECR -.->|"Image Pull"| AppSub
    AppSub -.->|"OTLP / Redacted Logs"| OTEL
    OTEL -.-> CW
```

---

## 3. AWS Component Design, Network Segmentation and Security Groups

### 3.1 Managed AWS Services Rationale

| Component | AWS Service | Architectural Notes & Cost Awareness |
|---|---|---|
| **Frontend Static Delivery** | Amazon S3 + CloudFront | Zero server compute cost for SPA assets; global/India edge caching; CSP & security headers at CloudFront. |
| **Compute (8 Services)** | AWS ECS Fargate | Serverless container isolation without EC2 OS patching; each of the 8 microservices scales independently on CPU/memory/request metrics. Service-to-service discovery via AWS Cloud Map / ECS Service Connect (private DNS, zero public exposure). |
| **Ingress & Protection** | AWS WAF + Public ALB | TLS 1.2+ termination, managed OWASP WAF rules, health checks routing **strictly to `api-gateway`** (domain services are never exposed on the ALB). |
| **Databases (7 Logical DBs)** | Amazon RDS PostgreSQL | **Cost-aware MVP tiering:** Start with 1–2 Multi-AZ RDS instances hosting 7 strictly segregated databases with separate least-privilege PostgreSQL roles (and optional dedicated RDS instance for `consent_audit_db` if compliance/isolation requires it). Because every service uses its own JDBC URL & Flyway schema (`DEC-05`), splitting any database onto its own RDS instance later requires **zero application code changes**. Automated encrypted backups + tested restore drills (`A-NFR-12`, `OQ-05`). |
| **Cache (Selective)** | Amazon ElastiCache for Redis | TLS + AUTH enabled; logical key-prefix isolation (`gw:rl:*`, `id:rev:*`, `ana:dash:*`, `port:stale:*`, `news:feed:*`, `ai:quota:*`). Never stores authoritative financial records (`DEC-06`). |
| **Message Broker** | Amazon MQ for RabbitMQ | Fully managed AMQPS RabbitMQ broker supporting topic exchange `finmind.events`, retry TTL queues, and DLQs without self-managing Erlang clusters (`DEC-03`). |
| **Secrets & Encryption** | AWS Secrets Manager + AWS KMS | Per-service ECS Task Execution / Task IAM Roles enforce strict least privilege (`A-SEC-06`): only `ai-cfo-service` can read `GEMINI_API_KEY`; only `consent-service` can call KMS `GenerateDataKey`/`Decrypt` for external OAuth tokens (`A-SEC-09`). |
| **Registry & Observability** | Amazon ECR + CloudWatch + OTel | Immutable image tags + ECR vulnerability scanning; OpenTelemetry Collector ships redacted structured JSON logs, Micrometer metrics (incl. Gemini token/cost & MCP freshness `A-OBS-03/04`), and distributed traces to CloudWatch / X-Ray (`A-OBS-05/06`). |

### 3.2 Network Segmentation & Least-Privilege Security Groups

| Security Group | Inbound Allowed From | Outbound Allowed To |
|---|---|---|
| `sg-alb` (Public Subnet) | `0.0.0.0/0` on `443` (HTTPS via WAF) | `sg-api-gateway` on gateway port only |
| `sg-api-gateway` (Private App) | `sg-alb` only | `sg-domain-services` (external `/api/v1` ports), `sg-redis` (`6379` TLS) |
| `sg-domain-services` (Private App — fine-grained per service) | `sg-api-gateway` + **explicitly allowed upstream service SGs only** (e.g., `sg-consent` allows `/internal/v1` inbound ONLY from `sg-portfolio`; `sg-expense` allows inbound ONLY from `sg-api-gateway`, `sg-analytics`, `sg-ai-cfo`) | Own RDS SG (`5432` TLS), RabbitMQ (`5671` AMQPS), Redis (only services justified in `data-ownership-architecture.md`), VPC endpoints (Secrets Manager/KMS/CloudWatch), NAT `443` (ONLY services needing external HTTPS: `identity`, `consent`, `portfolio`, `news`, `analytics`, `ai-cfo` — **`expense-service` requires ZERO internet egress!**) |
| `sg-rds` (Private Data) | `sg-domain-services` on `5432` TLS only | None |
| `sg-redis` (Private Data) | Justified service SGs (`api-gateway`, `identity`, `analytics`, `portfolio`, `news`, `ai-cfo`) on `6379` TLS only | None |
| `sg-rabbitmq` (Private Data) | Domain service SGs on `5671` AMQPS only | None |

> **High-Value Isolation Proof:** Notice that `expense-service` requires **zero outbound internet egress** — structurally guaranteeing `BR-16` and limiting exfiltration blast radius!

---

## 4. Local Docker Compose Development Architecture (Conceptual)

*(Conceptual blueprint only — actual `docker-compose.yml` and Dockerfiles will be authored in Phase 2/M1.)*

| Local Container Group | Containers | Role in Local Development |
|---|---|---|
| **Data & Messaging Infra** | `postgres` (init script creates 7 separate DBs + 7 separate DB users), `redis`, `rabbitmq` (with management UI `:15672`), `mailpit` (captures verification/reset emails locally) | Full parity with production DB-per-service, Redis, and RabbitMQ boundaries (`DEC-04`, `DEC-05`). |
| **Backend Microservices** | `api-gateway` (`:8080`) + 7 Spring Boot containers on private Docker bridge network (each reads ONLY its own DB credentials and its scoped env vars from git-ignored `.env.local`) | Supports selective Compose profiles (e.g., `core` profile = gateway + identity + consent + expense + analytics; `full` profile adds portfolio + news + ai-cfo) so laptops aren't forced to run all 8 JVMs when working on one domain. |
| **Frontend Dev Server** | `web-client` (`Vite` `:5173` proxying `/api/v1` to `api-gateway:8080`) | Fast HMR responsive web development. |
| **Optional Telemetry Profile** | `otel-collector` + `jaeger` / `prometheus` | Local verification of correlation IDs, distributed traces, and redacted log output (`A-OBS-01`–`06`). |

---

## 5. CI/CD Pipeline Architecture (GitHub Actions — Conceptual)

1. **Monorepo Path Filtering:** PRs touching `services/<svc>/**` trigger build, unit tests, Testcontainers PostgreSQL/RabbitMQ integration tests, ArchUnit boundary/allowlist checks, and Docker image build **only for impacted services** (shared `libs/**` triggers all dependent services).
2. **Mandatory Security Gates (`A-NFR-05`, `AC-15`):** Secret scanning (zero keys in commits), SAST, SCA dependency CVE scan, and container image scan before merge/deploy.
3. **Independent Release Promotion:** Each microservice builds an immutable versioned container image pushed to Amazon ECR and deploys independently to ECS Fargate (dev → staging → prod) with Flyway backward-compatible schema migrations, rolling zero-downtime health checks, and automated rollback on unhealthy tasks.

---

## 6. Unresolved Infrastructure Decisions (Explicitly Tracked)

- **AWS Region & Data Residency (`OQ-04`, `A-SEC-26`):** Confirm `ap-south-1` (Mumbai) for RDS/ECS/MQ and assess cross-border data transfer implications for Google Gemini Developer API inference (`R-16`).
- **Environment Count, Budget, SLOs & RPO/RTO (`OQ-04`, `OQ-05`):** Confirm dev/staging/prod topology, monthly cloud cost ceiling, availability SLO, and RDS backup retention / RPO / RTO targets before Phase 5 (`M10`).

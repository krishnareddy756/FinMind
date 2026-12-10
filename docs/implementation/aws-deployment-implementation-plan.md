# FinMind — Future AWS Production Deployment Implementation Plan

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(Planning only — ZERO AWS resources provisioned or billed)* |
| Target Milestone | `M10` (Production Hardening & Launch — after local Docker MVP validation in `M1`–`M9`) |
| Governing Decisions | [DEC-04](../decisions/decision-register.md#dec-04), [ADR-014](../architecture/architecture-decisions.md#adr-014), [Deployment Architecture](../architecture/deployment-architecture.md) |
| Explicit Unresolved Gates | `OQ-04` (AWS region & Indian data residency — `ap-south-1` Mumbai candidate; staging/prod count & monthly cloud budget), `OQ-05` (SLOs, load profile, RPO/RTO), `OQ-53` (compliance review & external pen-test) |

---

## 1. Infrastructure-as-Code Structure (`infra/aws/` — Future Terraform Modules)

```text
infra/aws/
├── modules/
│   ├── networking/          # VPC, 2–3 AZ public/private-app/private-data subnets, NAT GW, VPC endpoints (SM, KMS, ECR, CW)
│   ├── edge-frontend/       # S3 static bucket (OAC), CloudFront distribution, ACM TLS cert, CSP headers, AWS WAFv2
│   ├── load-balancer/       # Public HTTPS ALB routing STRICTLY to api-gateway target group
│   ├── ecs-cluster/         # ECS Fargate cluster, Service Connect private namespace (finmind.internal), OTel collector
│   ├── ecs-service/         # Reusable module instantiated independently 8 times (1 per microservice, own IAM role & SG)
│   ├── rds-postgresql/      # Multi-AZ RDS PostgreSQL 16, KMS storage encryption, automated backups, 7 isolated DBs & roles
│   ├── elasticache-redis/   # Redis 7 replication group (TLS + AUTH), accessed ONLY by the 6 justified services
│   ├── amazon-mq/           # Managed Amazon MQ for RabbitMQ (Multi-AZ AMQPS, TLS 1.2+)
│   └── observability/       # CloudWatch Log Groups (retention per OQ-22), dashboards, alarms (5xx, latency, DLQ>0, Gemini spend)
└── environments/
    ├── staging/             # Mirrors prod topology at minimal Fargate/RDS sizing (1 task/service)
    └── prod/                # Multi-AZ high availability (min 2 tasks/service, auto-scaling, deletion protection)
```

---

## 2. Service-to-AWS Mapping, Sizing & Least-Privilege IAM

| FinMind Component | AWS Resource | Initial Prod Task Sizing (Baseline — Tuned via `OQ-05`) | Least-Privilege IAM & Egress Boundary |
|---|---|---|---|
| **React Web SPA** | S3 + CloudFront + WAF | Serverless CDN | OAC-only S3 read; strict CSP & HSTS headers |
| **`api-gateway`** | ECS Fargate (behind ALB) | `0.5 vCPU / 1 GB` × 2 tasks | Public ALB inbound ONLY; Redis `6379` TLS + private Service Connect to 7 services |
| **`identity-service`** | ECS Fargate | `0.5 vCPU / 1 GB` × 2 tasks | Secrets: `identity_db`, JWT private key, Google OIDC, SES; Egress: Google OIDC & AWS SES |
| **`consent-service`** | ECS Fargate | `0.5 vCPU / 1 GB` × 2 tasks | **SOLE service with AWS KMS `GenerateDataKey`/`Decrypt` IAM permission (`ADR-008`)**; NO Redis; Egress: approved provider `/token`, `/revoke` |
| **`expense-service`** | ECS Fargate | `0.5 vCPU / 1 GB` × 2 tasks | Secrets: `expense_db`, RabbitMQ; **NO Redis, ZERO NAT/internet egress (`BR-16` structural isolation!)** |
| **`analytics-service`** | ECS Fargate | `0.5 vCPU / 1 GB` × 2 tasks | Secrets: `analytics_db`, Redis, RabbitMQ, future FX API key (`OQ-12`) |
| **`portfolio-service`** | ECS Fargate | `0.5 vCPU / 1 GB` × 2 tasks | Secrets: `portfolio_db`, Redis, RabbitMQ, internal service-auth credential; Egress: pinned `https://mcp.indmoney.com/mcp` *(when `DEC-14` approved)* |
| **`news-service`** | ECS Fargate | `0.5 vCPU / 1 GB` × 2 tasks | Secrets: `news_db`, Redis, RabbitMQ, News API key *(when `DEC-15` approved)* |
| **`ai-cfo-service`** | ECS Fargate | `1.0 vCPU / 2 GB` × 2 tasks | **SOLE service with `GEMINI_API_KEY` Secrets Manager read (`DEC-11`)**; Egress: Google Gemini Developer API (Paid Tier `R-16`) |
| **PostgreSQL (7 DBs)** | Amazon RDS PostgreSQL 16 | Multi-AZ `db.t4g.medium` (start) — optional dedicated instance for `consent_audit_db` | Private Data Subnets; TLS enforced (`rds.force_ssl=1`); KMS encrypted; 7 isolated DBs + 7 app roles; zero code change to split instances later |
| **Redis Cache** | Amazon ElastiCache Redis 7 | `cache.t4g.micro` / `small` (Multi-AZ) | Private Data Subnets; TLS + AUTH; inbound SG strictly limited to 6 justified services |
| **RabbitMQ Broker** | Amazon MQ for RabbitMQ | `mq.t3.micro` (staging) / `mq.m5.large` Active/Standby (prod) | Private Data Subnets; AMQPS `5671` TLS only; zero public broker access |
| **Container Registry** | Amazon ECR | 8 service repos | Immutable tags (`sha-*`), scan-on-push enabled, lifecycle policy keeping last 20 images |

---

## 3. CloudWatch Observability, Alarms & Disaster Recovery (`A-OBS-01`–`06`, `A-NFR-12`)

- **Log Redaction Defense-in-Depth:** Application Logback redacts secrets before stdout (`AC-15`); CloudWatch Log Group Data Protection Policies add a second cloud-level scan blocking accidental credential/PII logging.
- **Mandatory Production Alarms:**
  1. `api-gateway` 5xx rate `> 1%` or p95 latency exceeding `OQ-05` SLO.
  2. Any RabbitMQ `dlq.*` queue depth `> 0` (`A-OBS-02`).
  3. `ai-cfo-service` daily Gemini token spend approaching `OQ-45` monthly ceiling or circuit breaker open.
  4. `portfolio-service` / `news-service` upstream 429/5xx spike or stale-cache fallback ratio spike (`A-OBS-04`).
  5. RDS CPU/storage/connection-pool saturation & Redis eviction spike.
- **Backup & Restore Verification (`A-NFR-12`, `OQ-05`):** Automated daily RDS encrypted snapshots + PITR; quarterly restore drill into isolated staging RDS verifying Flyway schema integrity & data checksums before launch (`M10`).

# FinMind — Local Development Environment Blueprint (Docker Compose)

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(Blueprint only — ZERO Dockerfiles or `docker-compose.yml` created yet)* |
| Governing Decisions | [DEC-04](../decisions/decision-register.md#dec-04), [DEC-05](../decisions/decision-register.md#dec-05), [DEC-06](../decisions/decision-register.md#dec-06), [ADR-014](../architecture/architecture-decisions.md#adr-014) |
| Target Location | `infra/docker/docker-compose.yml` + `infra/docker/.env.example` + `infra/docker/postgres/init/01-init-databases-and-roles.sql` |

---

## 1. Local Docker Compose Topology & Port Map

All containers attach to a private user-defined bridge network (`finmind-net`). Only `api-gateway` (`8080`), `frontend` (`5173`), and dev operator UIs (`15672` RabbitMQ, `8025` Mailpit, `16686` Jaeger) need host port bindings by default (individual service ports `8081`–`8087` may optionally bind to `127.0.0.1` for local debugging).

| Container / Service | Image / Build | Internal Port | Host Port (Localhost) | Profile(s) | Dependencies (`condition: service_healthy`) | Persistent Volume |
|---|---|---:|---:|---|---|---|
| **`postgres`** | `postgres:16-alpine` | `5432` | `127.0.0.1:5432` | `infra`, `core`, `full` | None (runs `01-init-databases-and-roles.sql` creating 7 DBs + 7 roles) | `finmind_pg_data` |
| **`redis`** | `redis:7-alpine` *(requirepass)* | `6379` | `127.0.0.1:6379` | `infra`, `core`, `full` | None | `finmind_redis_data` |
| **`rabbitmq`** | `rabbitmq:4.0-management-alpine` | `5672`, `15672` | `127.0.0.1:5672`, `127.0.0.1:15672` | `infra`, `core`, `full` | None | `finmind_rmq_data` |
| **`mailpit`** | `axllent/mailpit:latest` | `1025`, `8025` | `127.0.0.1:1025`, `127.0.0.1:8025` | `infra`, `core`, `full` | None (captures verification & password-reset emails `IAM-01`/`05`) | None (ephemeral) |
| **`api-gateway`** | `services/api-gateway/Dockerfile` | `8080` | `8080` | `core`, `full` | `redis`, `identity-service` | None |
| **`identity-service`** | `services/identity-service/Dockerfile` | `8081` | `127.0.0.1:8081` | `core`, `full` | `postgres`, `redis`, `rabbitmq`, `mailpit` | None |
| **`consent-service`** | `services/consent-service/Dockerfile` | `8082` | `127.0.0.1:8082` | `core`, `full` | `postgres`, `rabbitmq` *(NO Redis!)* | None |
| **`expense-service`** | `services/expense-service/Dockerfile` | `8083` | `127.0.0.1:8083` | `core`, `full` | `postgres`, `rabbitmq` *(NO Redis!)* | None |
| **`analytics-service`** | `services/analytics-service/Dockerfile` | `8084` | `127.0.0.1:8084` | `core`, `full` | `postgres`, `redis`, `rabbitmq` | None |
| **`portfolio-service`** | `services/portfolio-service/Dockerfile` | `8085` | `127.0.0.1:8085` | `full` | `postgres`, `redis`, `rabbitmq`, `consent-service` | None |
| **`news-service`** | `services/news-service/Dockerfile` | `8086` | `127.0.0.1:8086` | `full` | `postgres`, `redis`, `rabbitmq` | None |
| **`ai-cfo-service`** | `services/ai-cfo-service/Dockerfile` | `8087` | `127.0.0.1:8087` | `full` | `postgres`, `redis`, `rabbitmq` | None |
| **`frontend`** | `frontend/Dockerfile.dev` (Node 22 + Vite) | `5173` | `5173` | `core`, `full` | `api-gateway` | Bind mount `./frontend/src` (HMR) |
| **`jaeger`** *(optional)* | `jaegertracing/all-in-one:latest` | `4317`, `16686` | `127.0.0.1:16686` | `obs` | None (receives OTLP traces from all 8 services) | None |

### Developer Ergonomics via Compose Profiles (`R-12` Mitigation)
- **`infra` profile (`postgres` + `redis` + `rabbitmq` + `mailpit`):** Run when developing 1–2 Spring Boot services directly in IDE with `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`.
- **`core` profile (`infra` + `api-gateway` + `identity` + `consent` + `expense` + `analytics` + `frontend`):** Fast daily workflow for M1–M5 & M7 (requires ~4 GB RAM vs running all 8 JVMs).
- **`full` profile (all 8 microservices + `frontend` + `infra`):** Full cross-domain E2E & Playwright testing.
- **`obs` profile:** Adds Jaeger OTLP collector for debugging distributed traces and `X-Correlation-Id` hops (`A-OBS-05`).

---

## 2. Health Checks & Container Hardening

1. **Infrastructure Health Checks:**
   - `postgres`: `pg_isready -U postgres` (`interval: 5s, retries: 10`)
   - `redis`: `redis-cli -a "$REDIS_PASSWORD" ping` (`interval: 5s, retries: 10`)
   - `rabbitmq`: `rabbitmq-diagnostics -q ping` (`interval: 10s, retries: 10`)
2. **Microservice Health Checks & Memory Caps:**
   - Every Spring Boot container exposes `/actuator/health/readiness` internally and sets `healthcheck: curl -fsS http://localhost:<port>/actuator/health/readiness || exit 1`.
   - JVM container flags: `-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC` with Compose `mem_limit: 512m` (`768m` for `ai-cfo-service`), running as non-root UID `10001` in production multi-stage Dockerfiles.

---

## 3. Environment Variables & Local Secret Scoping (`AC-15`)

- `infra/docker/.env.example` documents placeholder variables ONLY (committed to Git).
- Developers copy to git-ignored `infra/docker/.env.local`. Each Compose service receives **strictly its own scoped variables**:

| Service | Scoped Environment Variables Injected |
|---|---|
| `api-gateway` | `REDIS_HOST`, `REDIS_PASSWORD`, `IDENTITY_JWKS_URI`, `CORS_ALLOWED_ORIGINS` |
| `identity-service` | `IDENTITY_DB_{URL,USER,PASS}`, `REDIS_*`, `RABBITMQ_*`, `JWT_SIGNING_PRIVATE_KEY_PEM`, `GOOGLE_OIDC_{CLIENT_ID,CLIENT_SECRET}`, `MAIL_HOST=mailpit`, `MAIL_PORT=1025` |
| `consent-service` | `CONSENT_DB_{URL,USER,PASS}`, `CONSENT_MIGRATOR_{USER,PASS}`, `RABBITMQ_*`, `LOCAL_KMS_MASTER_KEY`, `INDMONEY_GATE_ENABLED=false`, `INDMONEY_OAUTH_CLIENT_ID` *(only when approved)* |
| `expense-service` | `EXPENSE_DB_{URL,USER,PASS}`, `RABBITMQ_*`, `IDENTITY_JWKS_URI` *(ZERO external keys, ZERO Redis!)* |
| `analytics-service` | `ANALYTICS_DB_{URL,USER,PASS}`, `REDIS_*`, `RABBITMQ_*`, `IDENTITY_JWKS_URI`, `FX_PROVIDER_ENABLED=false` |
| `portfolio-service` | `PORTFOLIO_DB_{URL,USER,PASS}`, `REDIS_*`, `RABBITMQ_*`, `IDENTITY_JWKS_URI`, `INTERNAL_SERVICE_AUTH_TOKEN`, `INDMONEY_GATE_ENABLED=false` |
| `news-service` | `NEWS_DB_{URL,USER,PASS}`, `REDIS_*`, `RABBITMQ_*`, `IDENTITY_JWKS_URI`, `NEWS_GATE_ENABLED=false`, `MARKETAUX_API_KEY` *(optional dev evaluation only)* |
| `ai-cfo-service` | `AI_CFO_DB_{URL,USER,PASS}`, `REDIS_*`, `RABBITMQ_*`, `IDENTITY_JWKS_URI`, `GEMINI_API_KEY` *(optional local test key; never committed)*, `GEMINI_MODEL_ID` |
| `frontend` | `VITE_API_BASE_URL=http://localhost:8080`, `VITE_GOOGLE_CLIENT_ID` *(zero secrets!)* |

- **Local Prerequisite Note:** Local Docker Desktop daemon must be started prior to M1 scaffolding and Testcontainers execution (noted in M0 Final Report).

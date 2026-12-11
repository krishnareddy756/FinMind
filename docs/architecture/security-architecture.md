# FinMind — Security, Privacy and Consent Architecture

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Status | **M2 Auth (`ADR-007`, 10 Dec 2026) & M3 Consent/KMS/Audit (`ADR-008`, 11 Dec 2026) Approved — Launch Compliance & External Provider Gates Remain Pending/Blocked** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [DEC-11](../decisions/decision-register.md#dec-11), [ADR-007](architecture-decisions.md#adr-007), [ADR-008](architecture-decisions.md#adr-008) |
| BRD References | §12 (`A-SEC-01`–`A-SEC-26`), `IAM-01`–`07`, `BR-01`–`03`, `AC-01`, `AC-02`, `AC-07`, `AC-08`, `AC-15`, `AC-18` |

---

## 1. Security Posture and Defense-in-Depth Principles

Financial data is highly sensitive; security and privacy are mandatory release requirements, not optional hardening (BRD §12). Under a physical microservices architecture (`DEC-01`), security relies on **zero-trust internal verification** rather than perimeter trust alone:

1. **Central Authentication, Distributed Verification:** `identity-service` is the sole token issuer (`JWT/JWKS`); `api-gateway` and **every downstream microservice** independently verify token signatures, expiration, issuer, audience, and revocation status.
2. **No Trusted Client Identity Headers:** Unsigned headers (`X-User-Id`, `X-Roles`) are stripped at `api-gateway` and rejected with `401 Unauthorized` by every microservice (proven in [Spike 4](../validation/user-scoped-tools-spike.md)).
3. **Mandatory Object-Level Ownership (`BR-01`, `A-SEC-03`):** Every repository query and service method filters strictly by `userId` extracted from the verified JWT `sub` claim.
4. **Secret Blast-Radius Segregation:** User login credentials live only in `identity-service`; external provider OAuth tokens live encrypted under KMS only in `consent-service`; `GEMINI_API_KEY` lives only in `ai-cfo-service`.
5. **Zero Secrets in Client, Logs, or Source Control (`AC-15`):** Mandatory log/trace redaction and CI secret scanning apply across all repositories and services.

---

## 2. Authentication and Authorization Flow Diagram

```mermaid
sequenceDiagram
    autonumber
    actor User as End User (Browser)
    participant SPA as React Web App
    participant GW as api-gateway
    participant ID as identity-service
    participant GOOG as Google OAuth/OIDC
    participant REDIS as Redis (Revocation & Rate Limit)
    participant AI as ai-cfo-service
    participant EXP as expense-service

    rect rgb(235, 245, 255)
        Note over User,GOOG: Phase A: Authentication (Email/Password or Google OIDC)
        User->>SPA: Sign in (Credentials or "Continue with Google")
        SPA->>GW: HTTPS POST /api/v1/auth/login (or OAuth callback)
        GW->>REDIS: Check IP/account brute-force rate limit
        GW->>ID: Forward auth request (with X-Correlation-Id)
        opt Google OAuth / OIDC Flow (IAM-02)
            ID->>GOOG: Exchange authorization code + validate OIDC ID token
            GOOG-->>ID: Verified email & sub (link only after verified ownership — OQ-18)
        end
        ID->>ID: Verify password hash (Argon2id/BCrypt) & account status
        ID-->>SPA: Issue short-lived signed JWT (RS256/ES256) + rotating refresh token (OQ-03)
    end

    rect rgb(238, 250, 238)
        Note over SPA,EXP: Phase B: Authenticated Multi-Service Request & Zero-Trust Propagation
        SPA->>GW: HTTPS POST /api/v1/ai/conversations/{id}/messages<br/>Authorization: Bearer <JWT> (forged X-User-Id if sent is STRIPPED)
        GW->>GW: Strip untrusted headers; verify JWT via cached JWKS
        GW->>REDIS: Verify jti not revoked & check per-user AI rate limit
        GW->>AI: Forward REST request + Authorization: Bearer <JWT> + X-Correlation-Id
        AI->>AI: Independently validate JWT via cached JWKS -> SecurityContext(userId)
        AI->>EXP: Internal REST GET /internal/v1/expenses/period-summary<br/>Authorization: Bearer <JWT> + X-Correlation-Id
        EXP->>EXP: Independently validate JWT via cached JWKS -> sub = userId
        EXP->>EXP: Query expense_db WHERE user_id = :userId (A-SEC-03 / BR-01)
        EXP-->>AI: Scoped deterministic BigDecimal INR summary
        AI-->>GW: Validated response (no secrets, no other user's data)
        GW-->>SPA: HTTPS 200 OK + X-Correlation-Id
    end

    rect rgb(255, 243, 235)
        Note over SPA,REDIS: Phase C: Sign-Out & Session Revocation (IAM-03)
        SPA->>GW: POST /api/v1/auth/logout (or DELETE /api/v1/me/sessions/{id})
        GW->>ID: Forward logout/revoke with verified JWT
        ID->>ID: Revoke RefreshSession in identity_db
        ID->>REDIS: Write access-token jti to revocation denylist (TTL = remaining token lifetime)
        ID-->>SPA: 204 No Content (subsequent requests with old JWT rejected 401)
    end
```

---

## 3. Central Authentication and JWT/JWKS Propagation (`ADR-007`)

- **Approved Token Architecture (`ADR-007`, `OQ-03`, `OQ-17`–`19`, `OQ-23` — Approved 10 December 2026):**
  - **Access Token:** Short-lived (**`15 minutes`**), stateless asymmetric JWT (**`RS256`**, RSA 2048-bit with `kid` key rotation) signed by `identity-service` private key, carrying minimal claims: `iss` (default `https://api.finmind.app`), `sub` (canonical `userId` UUID), `aud` (`finmind-api`), `jti` (unique token ID), `sid` (session ID), `iat`, `exp`, `email_verified` (`true`), and `scope`. Held strictly in **React memory** (never `localStorage`/`sessionStorage`). **Zero PII financial amounts or provider tokens inside JWT claims.**
  - **Public Key Distribution (JWKS):** `identity-service` exposes `GET /.well-known/jwks.json` supporting seamless key rotation via `kid` header. `api-gateway` and all 7 domain services cache JWKS locally and refresh automatically on unknown `kid`.
  - **Refresh Token & Delivery Posture:** Rotating, opaque 256-bit refresh tokens (SHA-256 hashed in `refresh_sessions`), **`14-day` TTL**, with family-wide replay/reuse revocation (`401 REFRESH_TOKEN_REUSE_DETECTED`). Delivered via `HttpOnly; SameSite=Strict; Path=/api/v1/auth` cookie (`Secure=true` in production; configurable for local HTTP dev) with **Origin/Referer + `X-Requested-With` CSRF verification** on refresh and logout.
  - **Immediate Revocation (`IAM-03`):** On sign-out, session revocation, password reset, or account deletion, `identity-service` revokes `refresh_sessions` rows in `identity_db` and writes active access-token `jti` entries to Redis (`id:rev:<jti>`) with TTL matching remaining access-token lifetime.
  - **Email Verification Gate (`IAM-01`, `OQ-19`):** Login requires `email_verified = true` (returns `403 EMAIL_NOT_VERIFIED` only after valid password verification; invalid credentials always return uniform `401 INVALID_CREDENTIALS`). External provider connections (`consent-service`) also enforce `email_verified = true`.
  - **Password, Lockout & Recovery (`IAM-01`, `IAM-05`, `OQ-17`):** **Argon2id** (`19 MiB` memory, `2` iterations, parallelism `1`); length `12–128` chars with upper/lower/digit/special; `5` consecutive failures trigger a `15-minute` lockout (`403 ACCOUNT_LOCKED`); Redis IP auth rate limit `10 req/min`; single-use SHA-256 tokens (`24h` email verification, `1h` password reset; resend cooldown `60s`, max `3` per `15 min`); MFA out of MVP scope.
  - **Google OIDC (`OQ-18`):** Disabled by default in M2; silent account linking is permanently forbidden (`409 IDENTITY_LINK_VERIFICATION_REQUIRED`).
  - **Terms & Privacy (`OQ-23`):** Explicit `tosVersion` acceptance (`finmind.auth.current-tos-version`, default `v1.0`) required on registration and stored with UTC `tos_accepted_at`.

---

## 4. Authorization, IDOR Protection and Tenant Isolation

1. **Independent Downstream Verification:** Every microservice configures Spring Security `7.2` OAuth2 Resource Server (`spring-boot-starter-oauth2-resource-server`) validating JWT signature, `iss`, `aud`, and `exp`.
2. **Anti-Forged-Header Policy:** Microservices **never** read `X-User-Id` or query-param `userId` for authorization. Identity comes exclusively from `SecurityContextHolder` populated by the validated JWT (`Spike 4`).
3. **Repository-Level Scoping (`A-SEC-03`):** All entity lookups use composite predicates `(id, userId)` — never bare `findById(id)`.
4. **Non-Existence Masking (Anti-IDOR):** Attempting to access another user's transaction, holding, watchlist item, connection, conversation, or memory returns **`404 Not Found`** (never revealing whether the ID exists for another user — verified in Spike 4).
5. **Spring Security `7.2` Error-Dispatch Standard (Spike 4 Finding):** Every service uses explicit `ResponseEntity` / `@RestControllerAdvice` handling (and properly configured `DispatcherType.ERROR`) so `400`/`404` responses are never silently converted to `401 Unauthorized`.
6. **Mandatory Automated IDOR Test Gate (`AC-02`, `A-DOD-03`):** Every microservice CI suite must run automated cross-tenant negative tests (User A requesting User B's resources across every endpoint and every AI tool).

---

## 5. Consent Management, KMS Token Vault and Revocation (`ADR-008`)

- **Purpose-Specific Versioned Consent (`IAM-07`, `BR-03`, `A-SEC-13`–`14`):** Before connecting INDmoney (or any future provider), the UI presents provider name, data categories, purpose, and exact read-only scopes (`portfolio:read`, `market:read` — **never** `insights:write`). `consent-service` persists an immutable `ConsentRecord` with `consentVersion`, `grantedScopes`, `purpose`, and `grantedAt`.
- **KMS Envelope Encryption Boundary (`A-SEC-09`, `A-MCS-02`):**
  - Only `consent-service` possesses IAM permission to call **AWS KMS** (or a local pluggable KMS emulator in Docker dev).
  - Provider OAuth `access_token` and `refresh_token` are encrypted via **envelope encryption**: a unique AES-256-GCM Data Encryption Key (DEK) encrypts each token record, and KMS encrypts the DEK. Plaintext tokens never touch disk, logs, RabbitMQ, or `portfolio_db`.
  - When `portfolio-service` needs to call the provider MCP, it requests a short-lived scoped access token from `consent-service` over authenticated internal REST (carrying the user's JWT + service identity). `consent-service` verifies `ConsentRecord.status == ACTIVE`, refreshes the token via the provider if expired, audits the token issuance (`A-MCS-07`), and returns only the short-lived access token in memory.
- **Revocation & Disconnect (`PORT-08`, `MCP-07`, `AC-07`, `A-SEC-15`–`16`):**
  - Disconnecting marks `ConsentRecord` revoked in `consent_audit_db`, invokes the provider's RFC 7009 `/revoke` endpoint (e.g., `https://mcp.indmoney.com/revoke`), deletes the encrypted token record, and publishes `consent.revoked.v1` via RabbitMQ.
  - All future provider calls halt immediately; `portfolio-service` and `analytics-service` apply the documented post-disconnect snapshot retention/deletion policy (`OQ-38`, `A-SEC-16`).

---

## 6. Secrets Management, Audit Logging and API Hardening

### 6.1 Secrets Management (`A-SEC-08`, `A-SEC-11`, `AC-15`)
- **Production (AWS):** AWS Secrets Manager injected at ECS task startup into container memory (zero secrets baked into Docker images or source control), scoped per microservice task IAM role:
  - `ai-cfo-service` ONLY receives `GEMINI_API_KEY`.
  - `identity-service` ONLY receives JWT signing private key, Google OIDC client secret, and SMTP/SES credentials.
  - `consent-service` ONLY receives KMS CMK ARN and provider OAuth client secrets.
  - `news-service` ONLY receives news provider API key.
  - Each service receives ONLY its own PostgreSQL credentials.
- **Local Dev:** Git-ignored `.env.local` files + CI secret scanning (e.g., Gitleaks/TruffleHog).

### 6.2 Centralized Immutable Redacted Audit Trail (`A-MCS-07`, `EXP-02`, `IAM-06`)
- All 7 domain services emit structured `audit.event.v1` messages (actor `userId`, `action`, `resourceType`, `resourceId`, `outcome`, `correlationId`, `occurredAt`, `sourceService`, IP/agent metadata) via transactional outbox → RabbitMQ → `consent-service` (`consent_audit_db` append-only table).
- **Mandatory Redaction (`A-SEC-10`, `A-OBS-06`):** Audit payloads and application logs **never** contain passwords, JWTs, OAuth tokens, API keys, raw bank/broker payloads, or unnecessary monetary balances.

### 6.3 Edge Security, Rate Limiting and Pre-Launch Compliance Gate
- **Transport & Headers (`A-SEC-07`):** TLS 1.2+ everywhere external (ALB → browser, services → external APIs) and encrypted VPC internal traffic / RDS TLS in production.
- **Rate Limiting (`A-SEC-05`, `OQ-45`):** Redis-backed tiered rate limits at `api-gateway` (auth brute-force protection, API burst protection) plus per-user daily AI message/token budgets in `ai-cfo-service`.
- **Secure SDLC & Compliance (`A-NFR-05`, `A-SEC-26`, `OQ-53`):** Mandatory CI SAST, SCA dependency vulnerability scanning, container scanning, OWASP ASVS target alignment, pre-launch penetration test, and qualified **Indian legal/privacy/regulatory compliance review** (covering DPDP/privacy obligations, cross-border Gemini data processing `R-16`, financial advice boundary `OQ-46`, provider contracts, and news licensing `R-09`).

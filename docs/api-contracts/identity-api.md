# FinMind — Identity Service Public REST API Contract (`/api/v1/auth`, `/api/v1/me`)

| Field | Value |
|---|---|
| Owning Service | `identity-service` (`identity_db` + Redis `id:*`) |
| OpenAPI 3.1 Spec | [public-identity.v1.yaml](../../contracts/openapi/public-identity.v1.yaml) |
| Endpoint Count | **18** public `/api/v1/` endpoints + **1** JWKS discovery (`/.well-known/jwks.json`) |
| Data Model Ref | [identity-service-data-model.md](../data-models/identity-service-data-model.md) |
| BRD Requirements | `IAM-01`–`IAM-06`, `BR-01`, `BR-14`, `DEC-12`, `A-SEC-01`–`05`, `AC-01`, `AC-02`, `PAC-01`–`04` |
| Approved Decisions (10 Dec 2026) | `ADR-007`, `OQ-03` (`RS256` 15m / 14d `HttpOnly; SameSite=Strict; Path=/api/v1/auth` cookie + Origin/Referer & `X-Requested-With` CSRF), `OQ-17` (Argon2id `19 MiB/2/1`, 12–128 chars, 5-fail/15m lock, 24h verify / 1h reset), `OQ-18` (Google OIDC disabled in M2; no silent linking), `OQ-19` (verified email required for login `403 EMAIL_NOT_VERIFIED` & integrations), `OQ-23` (`tosVersion` `v1.0` required) |
| Unresolved OQs Preserved | `OQ-15` (prod email vendor), `OQ-20` (export format), `OQ-21` (deletion grace window), `OQ-47` (supported locales) |

---

## 1. Authentication, Token & Security Rules (`ADR-007`)

- **Public endpoints** (`/api/v1/auth/**` except `POST /auth/logout`, plus `GET /.well-known/jwks.json`) require no JWT; protected by strict Redis IP/account brute-force rate limiting (`10 req/min` per IP).
- **Protected endpoints** (`POST /api/v1/auth/logout`, `/api/v1/me/**`) require a valid asymmetric JWT (`RS256`/`ES256`, `Authorization: Bearer <token>`) not present in Redis `id:rev:<jti>`.
- **Authorization Rule:** Every `/api/v1/me/**` operation resolves `userId` strictly from the verified JWT `sub` claim (never from request body or headers — `BR-01`). Attempting to revoke another user's `sessionId` or read another user's `requestId` returns `404 RESOURCE_NOT_FOUND` (`AC-02`).
- **Cookie & CSRF Refresh Posture (`ADR-007` / `OQ-03`, Approved 10 Dec 2026):** Web clients receive rotating opaque 256-bit refresh tokens (14-day TTL) via `HttpOnly; SameSite=Strict; Path=/api/v1/auth` cookie (`Secure=true` in prod; configurable for local HTTP dev) with mandatory Origin/Referer + `X-Requested-With` CSRF checks on `/api/v1/auth/refresh` and `/api/v1/auth/logout`. Access JWTs (`RS256`, 15-min TTL) are kept in React memory only.
- **Email Verification & Google OIDC Gates (`OQ-18` / `OQ-19`, Approved 10 Dec 2026):** `POST /api/v1/auth/login` verifies password first and returns `403 EMAIL_NOT_VERIFIED` for unverified accounts (invalid passwords always return `401 INVALID_CREDENTIALS`). Google OIDC endpoints remain disabled by default in M2 (`503 FEATURE_DISABLED` / not active in UI).

---

## 2. Endpoint Specifications

### 2.1 Discovery

| Method & Path | `GET /.well-known/jwks.json` |
|---|---|
| **Purpose** | Publishes active RSA/EC public signing keys (`kid`, `kty`, `use`, `alg`) for `api-gateway` and downstream microservices. |
| **Auth / AuthZ** | Public · Read-only public keys only (zero private material). |
| **Parameters / Request** | None. |
| **Response (`200 OK`)** | `{ "keys": [ { "kty", "kid", "use": "sig", "alg", "n"/"x", "e"/"y" } ] }` with `Cache-Control: public, max-age=300`. |
| **Status / Errors** | `200`, `429 RATE_LIMIT_EXCEEDED`, `500`. |
| **Idempotency / Rate Limit** | Naturally idempotent · `120 req/min` per IP. |
| **Requirements** | `ADR-007`, `A-SEC-01`. |

### 2.2 Authentication & Recovery (`/api/v1/auth/**`)

#### 1. `POST /api/v1/auth/register`
- **Purpose:** Register a new account with email & password, atomically creating `users`, `user_profiles` (`INR` default), `auth_identities(LOCAL_PASSWORD)`, and emailing a single-use verification token (`IAM-01`, `Journey 9.1`).
- **Auth / AuthZ:** Public.
- **Request Schema (`RegisterRequest`):** `{ email (required, RFC 5322, max 320), password (required, writeOnly, min/complexity pending OQ-17), displayName (required, 1..120), locale (optional, default "en-IN"), timeZone (optional IANA TZ, default "Asia/Kolkata"), preferredCurrency (optional ISO 4217, default "INR"), tosVersion (required string, OQ-23) }`.
- **Response (`201 Created`):** `{ userId, email, emailVerified: false, accountStatus: "PENDING_VERIFICATION", profile: UserProfileDto, createdAt }`. *(Never echoes `password` or verification token.)*
- **Status & Errors:** `201`, `400 VALIDATION_ERROR`, `409 EMAIL_ALREADY_EXISTS`, `429 RATE_LIMIT_EXCEEDED`, `500`.
- **Validation:** Email lowercased/trimmed; password validated against configured policy (`OQ-17`); ISO-4217 currency regex `^[A-Z]{3}$`.
- **Idempotency / Rate Limit:** Optional `Idempotency-Key` (recommended) · `10 req/min` per IP.
- **Requirements:** `IAM-01`, `IAM-04`, `DEC-12`, `A-SEC-04`, `AC-01`, `OQ-17`, `OQ-23`.

#### 2. `POST /api/v1/auth/login`
- **Purpose:** Authenticate via email and password; issue short-lived JWT + rotating refresh session (`IAM-01`).
- **Auth / AuthZ:** Public.
- **Request Schema (`LoginRequest`):** `{ email (required), password (required, writeOnly) }`.
- **Response (`200 OK`):** `AuthTokenResponse` `{ accessToken, tokenType: "Bearer", expiresInSeconds, sessionId, user: { userId, email, emailVerified, accountStatus, profile } }` + `Set-Cookie` refresh token (`OQ-03`).
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401 INVALID_CREDENTIALS`, `403 ACCOUNT_LOCKED` (with `retryAfterSeconds`), `429 RATE_LIMIT_EXCEEDED`.
- **Validation:** Generic `INVALID_CREDENTIALS` error prevents account enumeration; tracks failed login counters in Redis `id:bf:<email_hash>` (`A-SEC-05`, `OQ-17`).
- **Idempotency / Rate Limit:** Non-idempotent (creates new `RefreshSession`) · `10 req/min` per IP + lockout threshold (`OQ-17`).
- **Requirements:** `IAM-01`, `A-SEC-01`, `A-SEC-04`, `A-SEC-05`, `AC-01`, `OQ-03`, `OQ-17`.

#### 3. `POST /api/v1/auth/refresh`
- **Purpose:** Rotate an active refresh token and issue a fresh short-lived access JWT; detects token reuse and revokes the entire `token_family_id` on replay (`ADR-007`).
- **Auth / AuthZ:** Public (presents `HttpOnly` refresh cookie or optional `{ refreshToken }` body pending `OQ-03`).
- **Request Schema (`RefreshRequest`):** Optional `{ refreshToken (string, writeOnly) }` if cookie not used.
- **Response (`200 OK`):** `AuthTokenResponse` + rotated `Set-Cookie`.
- **Status & Errors:** `200`, `401 UNAUTHORIZED`, `401 REFRESH_TOKEN_REUSE_DETECTED`, `429 RATE_LIMIT_EXCEEDED`.
- **Idempotency / Rate Limit:** Non-idempotent (single-use rotation) · `20 req/min` per IP.
- **Requirements:** `IAM-03`, `ADR-007`, `OQ-03`.

#### 4. `POST /api/v1/auth/logout`
- **Purpose:** Terminate current session, revoke `refresh_sessions` row, and write access token `jti` into Redis `id:rev:<jti>` (`IAM-03`).
- **Auth / AuthZ:** Authenticated JWT · User can only revoke own current session.
- **Request Schema:** Optional `{ sessionId (uuid) }` (defaults to JWT session).
- **Response (`204 No Content`):** Empty body + clears refresh cookie.
- **Status & Errors:** `204`, `401 UNAUTHORIZED`, `401 TOKEN_REVOKED`.
- **Idempotency / Rate Limit:** Idempotent (`204` if already revoked) · `30 req/min` per user.
- **Requirements:** `IAM-03`, `AC-01`, `PAC-01`.

#### 5. `POST /api/v1/auth/verify-email`
- **Purpose:** Consume single-use, time-limited email verification token and set `users.email_verified = TRUE` (`IAM-01`, `IAM-05`).
- **Auth / AuthZ:** Public.
- **Request Schema (`VerifyEmailRequest`):** `{ token (required, 32..256 chars, writeOnly) }`.
- **Response (`200 OK`):** `{ emailVerified: true, verifiedAt }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `422 TOKEN_EXPIRED_OR_CONSUMED`, `429 RATE_LIMIT_EXCEEDED`.
- **Idempotency / Rate Limit:** Single-use (second call returns `422 TOKEN_EXPIRED_OR_CONSUMED`) · `10 req/min` per IP.
- **Requirements:** `IAM-01`, `IAM-05`, `PAC-03`, `OQ-17`, `OQ-19`.

#### 6. `POST /api/v1/auth/verify-email/resend`
- **Purpose:** Re-issue a fresh single-use verification email (invalidating prior unused tokens; uniform `202` prevents email enumeration).
- **Auth / AuthZ:** Public (or Authenticated JWT).
- **Request Schema:** `{ email (required) }`.
- **Response (`202 Accepted`):** `{ status: "ACCEPTED", message: "If an unverified account exists, a verification email has been sent." }`.
- **Status & Errors:** `202`, `400 VALIDATION_ERROR`, `429 RATE_LIMIT_EXCEEDED` (enforced via Redis `id:vfy:<user_id>` cooldown).
- **Idempotency / Rate Limit:** Cooldown-throttled (`3 req/15min` per email/IP).
- **Requirements:** `IAM-05`, `PAC-03`, `OQ-15`.

#### 7. `POST /api/v1/auth/password-reset/request`
- **Purpose:** Initiate account recovery by sending a single-use, time-limited reset token (`IAM-05`).
- **Auth / AuthZ:** Public.
- **Request Schema:** `{ email (required) }`.
- **Response (`202 Accepted`):** Uniform non-enumerating acceptance payload.
- **Status & Errors:** `202`, `400 VALIDATION_ERROR`, `429 RATE_LIMIT_EXCEEDED`.
- **Idempotency / Rate Limit:** `5 req/15min` per IP.
- **Requirements:** `IAM-05`, `PAC-03`, `OQ-15`, `OQ-17`.

#### 8. `POST /api/v1/auth/password-reset/confirm`
- **Purpose:** Consume single-use recovery token, update Argon2id/BCrypt `password_hash`, and revoke all active `refresh_sessions` (`IAM-05`, `IAM-03`).
- **Auth / AuthZ:** Public.
- **Request Schema:** `{ token (required, writeOnly), newPassword (required, writeOnly) }`.
- **Response (`200 OK`):** `{ passwordUpdated: true, sessionsRevoked: true }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `422 TOKEN_EXPIRED_OR_CONSUMED`, `429 RATE_LIMIT_EXCEEDED`.
- **Idempotency / Rate Limit:** Single-use · `10 req/min` per IP.
- **Requirements:** `IAM-05`, `IAM-03`, `A-SEC-04`, `PAC-03`.

#### 9. `POST /api/v1/auth/oauth/google`
- **Purpose:** Sign in or register via verified Google OAuth 2.0 / OIDC authorization code + PKCE (`IAM-02`). Refuses silent merge with an unverified local password account (`OQ-18`).
- **Auth / AuthZ:** Public.
- **Request Schema:** `{ authorizationCode (required), codeVerifier (required, PKCE), redirectUri (required, allowlisted), tosVersion (optional, required for brand-new user `OQ-23`) }`.
- **Response (`200 OK` / `201 Created`):** `AuthTokenResponse` (with `isNewUser` boolean).
- **Status & Errors:** `200`, `201`, `400 VALIDATION_ERROR`, `401 INVALID_CREDENTIALS`, `409 IDENTITY_LINK_VERIFICATION_REQUIRED` (`OQ-18`), `429`, `503 SERVICE_UNAVAILABLE`.
- **Idempotency / Rate Limit:** Non-idempotent (OAuth code is single-use) · `10 req/min` per IP.
- **Requirements:** `IAM-02`, `A-SEC-02`, `AC-01`, `OQ-18`, `OQ-23`.

#### 10. `POST /api/v1/auth/oauth/google/link`
- **Purpose:** Link a verified Google OIDC identity to an already-authenticated user account after verifying email ownership (`IAM-02`, `OQ-18`).
- **Auth / AuthZ:** Authenticated JWT (`email_verified = true` required).
- **Request Schema:** `{ authorizationCode (required), codeVerifier (required), redirectUri (required) }`.
- **Response (`200 OK`):** `{ provider: "GOOGLE_OIDC", linked: true, linkedAt }`.
- **Status & Errors:** `200`, `400`, `401`, `403 EMAIL_NOT_VERIFIED`, `409 DUPLICATE_RESOURCE`, `429`.
- **Idempotency / Rate Limit:** Non-idempotent · `10 req/min` per user.
- **Requirements:** `IAM-02`, `OQ-18`.

### 2.3 Profile, Sessions & Data Rights (`/api/v1/me/**`)

#### 11. `GET /api/v1/me/profile`
- **Purpose:** Retrieve authenticated user's account metadata, linked auth providers, and editable preferences (`displayName`, `locale`, `timeZone`, `preferredCurrency` defaulting to `INR`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Response (`200 OK`):** `UserProfileResponse` `{ userId, email, emailVerified, accountStatus, displayName, locale, timeZone, preferredCurrency, linkedProviders[], version, createdAt, updatedAt }` + `ETag: W/"<version>"`.
- **Status & Errors:** `200`, `401 UNAUTHORIZED`, `401 TOKEN_REVOKED`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `IAM-04`, `DEC-12`, `BR-01`, `BR-14`, `PAC-02`.

#### 12. `PATCH /api/v1/me/profile`
- **Purpose:** Update user profile preferences (`displayName`, `locale`, `timeZone`, `preferredCurrency`) with optimistic locking (`IAM-04`, `DMD-005`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Headers / Request Schema:** Optional `If-Match` or body `expectedVersion`; `{ displayName?, locale?, timeZone?, preferredCurrency?, expectedVersion? }` (`additionalProperties: false`).
- **Response (`200 OK`):** Updated `UserProfileResponse` with incremented `version` and new `ETag`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 UNSUPPORTED_CURRENCY`, `401`, `409 OPTIMISTIC_LOCK_CONFLICT`, `429`.
- **Validation:** `timeZone` validated against IANA TZ database; `preferredCurrency` matches `^[A-Z]{3}$`; `locale` matches BCP-47 (`OQ-47`).
- **Idempotency / Rate Limit:** Idempotent for same version/payload · `30 req/min` per user.
- **Requirements:** `IAM-04`, `DEC-12`, `BR-14`, `PAC-02`, `DMD-005`.

#### 13. `GET /api/v1/me/sessions`
- **Purpose:** List user's active login sessions with device label (`userAgentSummary`), minimized `ipPrefix`, `createdAt`, `expiresAt`, and `isCurrent` flag (`IAM-03`, `PAC-01`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Response (`200 OK`):** `{ items: RefreshSessionDto[] }`. *(Never exposes `tokenHash`.)*
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `IAM-03`, `PAC-01`.

#### 14. `DELETE /api/v1/me/sessions/{sessionId}`
- **Purpose:** Revoke a specific active session (`IAM-03`, `PAC-01`) and denylist its `lastAccessJti` in Redis.
- **Auth / AuthZ:** Authenticated JWT · Ownership `(sessionId, sub)` enforced; another user's `sessionId` returns `404 RESOURCE_NOT_FOUND` (`AC-02`).
- **Path Parameters:** `sessionId` (`uuid`, required).
- **Response (`204 No Content`):** Empty body.
- **Status & Errors:** `204`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `30 req/min` per user.
- **Requirements:** `IAM-03`, `BR-01`, `AC-02`, `PAC-01`.

#### 15. `DELETE /api/v1/me/sessions`
- **Purpose:** Sign out all other active sessions for the authenticated user (keeping only current session unless `?includeCurrent=true` — `IAM-03`, `PAC-01`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Query Parameters:** `includeCurrent` (`boolean`, default `false`).
- **Response (`200 OK`):** `{ revokedCount: integer }`.
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `10 req/min` per user.
- **Requirements:** `IAM-03`, `PAC-01`.

#### 16. `POST /api/v1/me/export-requests`
- **Purpose:** Initiate an asynchronous cross-service `IAM-06` personal data export saga across all 7 PostgreSQL databases via RabbitMQ (`identity.user.export-requested.v1`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Headers / Request Schema:** **Required** `Idempotency-Key` (`uuid`); `{ exportFormat ("JSON_BUNDLE" | "CSV_ZIP", default pending OQ-20) }`.
- **Response (`202 Accepted`):** `DataRightsRequestResponse` `{ requestId, requestType: "EXPORT", status: "REQUESTED", exportFormat, serviceTasks[], requestedAt, completedAt: null, downloadUrl: null, expiresAt: null }`.
- **Status & Errors:** `202`, `400 VALIDATION_ERROR`, `401`, `409 IDEMPOTENCY_KEY_CONFLICT`, `429 RATE_LIMIT_EXCEEDED`.
- **Idempotency / Rate Limit:** **Mandatory `Idempotency-Key`** persisted in `data_rights_requests.idempotency_key` · `3 req/day` per user.
- **Requirements:** `IAM-06`, `PAC-04`, `OQ-20`.

#### 17. `GET /api/v1/me/export-requests/{requestId}`
- **Purpose:** Check export saga progress per microservice and retrieve short-lived signed download URL once `COMPLETED` (`IAM-06`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(requestId, sub)` enforced (`404` on foreign ID).
- **Path Parameters:** `requestId` (`uuid`, required).
- **Response (`200 OK`):** `DataRightsRequestResponse` (including per-service task status and temporary `downloadUrl` when `COMPLETED`).
- **Status & Errors:** `200`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `IAM-06`, `BR-01`, `PAC-04`, `OQ-20`.

#### 18. `POST /api/v1/me/deletion-requests`
- **Purpose:** Initiate auditable account deletion (`IAM-06`): atomically sets `users.account_status = 'DELETION_PENDING'`, revokes all active sessions + Redis `jti`, and emits `identity.user.deletion-requested.v1` across all 6 downstream services (including immediate OAuth token destruction in `consent-service`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`; requires explicit confirmation phrase/re-auth.
- **Headers / Request Schema:** **Required** `Idempotency-Key` (`uuid`); `{ confirmationText (required, must equal "DELETE MY ACCOUNT"), currentPassword (optional, required for LOCAL_PASSWORD users) }`.
- **Response (`202 Accepted`):** `DataRightsRequestResponse` `{ requestId, requestType: "DELETION", status: "IN_PROGRESS", gracePeriodEndsAt (nullable pending OQ-21), serviceTasks[], requestedAt }`.
- **Status & Errors:** `202`, `400 VALIDATION_ERROR`, `401 INVALID_CREDENTIALS`, `409 IDEMPOTENCY_KEY_CONFLICT`, `429`.
- **Idempotency / Rate Limit:** **Mandatory `Idempotency-Key`** · `3 req/day` per user.
- **Requirements:** `IAM-06`, `PAC-04`, `OQ-21`, `OQ-22`.

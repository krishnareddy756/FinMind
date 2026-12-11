package com.finmind.identity.application;

import com.finmind.common.web.ApiProblemDetail;
import com.finmind.common.web.FinMindApiException;
import com.finmind.identity.api.AuthDtos;
import com.finmind.identity.config.AuthPolicyProperties;
import com.finmind.identity.domain.AccountStatus;
import com.finmind.identity.domain.AuthIdentityEntity;
import com.finmind.identity.domain.AuthProviderType;
import com.finmind.identity.domain.RefreshSessionEntity;
import com.finmind.identity.domain.SessionRevocationReason;
import com.finmind.identity.domain.UserEntity;
import com.finmind.identity.domain.UserProfileEntity;
import com.finmind.identity.domain.VerificationTokenEntity;
import com.finmind.identity.domain.VerificationTokenType;
import com.finmind.identity.infrastructure.AuthEmailSender;
import com.finmind.identity.infrastructure.OpaqueTokenCodec;
import com.finmind.identity.repository.AuthIdentityRepository;
import com.finmind.identity.repository.RefreshSessionRepository;
import com.finmind.identity.repository.UserProfileRepository;
import com.finmind.identity.repository.UserRepository;
import com.finmind.identity.repository.VerificationTokenRepository;
import com.finmind.identity.security.IdentityRedisGuard;
import com.finmind.identity.security.JwtTokenService;
import com.finmind.identity.security.PasswordPolicyService;
import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final UserProfileRepository userProfileRepository;
    private final AuthIdentityRepository authIdentityRepository;
    private final RefreshSessionRepository refreshSessionRepository;
    private final VerificationTokenRepository verificationTokenRepository;
    private final PasswordPolicyService passwordPolicyService;
    private final OpaqueTokenCodec opaqueTokenCodec;
    private final AuthEmailSender emailSender;
    private final JwtTokenService jwtTokenService;
    private final IdentityRedisGuard redisGuard;
    private final AuthPolicyProperties properties;
    private final Clock clock;

    @Autowired
    public AuthService(
            UserRepository userRepository,
            UserProfileRepository userProfileRepository,
            AuthIdentityRepository authIdentityRepository,
            RefreshSessionRepository refreshSessionRepository,
            VerificationTokenRepository verificationTokenRepository,
            PasswordPolicyService passwordPolicyService,
            OpaqueTokenCodec opaqueTokenCodec,
            AuthEmailSender emailSender,
            JwtTokenService jwtTokenService,
            IdentityRedisGuard redisGuard,
            AuthPolicyProperties properties) {
        this(
                userRepository,
                userProfileRepository,
                authIdentityRepository,
                refreshSessionRepository,
                verificationTokenRepository,
                passwordPolicyService,
                opaqueTokenCodec,
                emailSender,
                jwtTokenService,
                redisGuard,
                properties,
                Clock.systemUTC());
    }

    AuthService(
            UserRepository userRepository,
            UserProfileRepository userProfileRepository,
            AuthIdentityRepository authIdentityRepository,
            RefreshSessionRepository refreshSessionRepository,
            VerificationTokenRepository verificationTokenRepository,
            PasswordPolicyService passwordPolicyService,
            OpaqueTokenCodec opaqueTokenCodec,
            AuthEmailSender emailSender,
            JwtTokenService jwtTokenService,
            IdentityRedisGuard redisGuard,
            AuthPolicyProperties properties,
            Clock clock) {
        this.userRepository = userRepository;
        this.userProfileRepository = userProfileRepository;
        this.authIdentityRepository = authIdentityRepository;
        this.refreshSessionRepository = refreshSessionRepository;
        this.verificationTokenRepository = verificationTokenRepository;
        this.passwordPolicyService = passwordPolicyService;
        this.opaqueTokenCodec = opaqueTokenCodec;
        this.emailSender = emailSender;
        this.jwtTokenService = jwtTokenService;
        this.redisGuard = redisGuard;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public AuthDtos.RegisterResponse register(AuthDtos.RegisterRequest request, String clientIp) {
        redisGuard.enforceAuthIpRateLimit(clientIp);

        String normalizedEmail = normalizeEmail(request.email());
        validateTosVersion(request.tosVersion());
        passwordPolicyService.validateOrThrow(request.password(), "password");

        String timeZone = (request.timeZone() == null || request.timeZone().isBlank())
                ? "Asia/Kolkata"
                : request.timeZone().trim();
        validateTimeZone(timeZone);

        String locale = (request.locale() == null || request.locale().isBlank())
                ? "en-IN"
                : request.locale().trim();
        String currency = (request.preferredCurrency() == null || request.preferredCurrency().isBlank())
                ? "INR"
                : request.preferredCurrency().trim().toUpperCase(Locale.ROOT);

        if (userRepository.existsActiveByEmailIgnoreCase(normalizedEmail)) {
            throw new FinMindApiException(
                    HttpStatus.CONFLICT,
                    "EMAIL_ALREADY_EXISTS",
                    "An account with this email address already exists.",
                    false);
        }

        Instant now = clock.instant();
        UUID userId = UuidCreator.getTimeOrderedEpoch();
        String passwordHash = passwordPolicyService.hash(request.password());

        UserEntity user = new UserEntity(
                userId, normalizedEmail, AccountStatus.PENDING_VERIFICATION, request.tosVersion().trim(), now, now);
        userRepository.save(user);

        UserProfileEntity profile = new UserProfileEntity(
                userId, request.displayName().trim(), locale, timeZone, currency, now);
        userProfileRepository.save(profile);

        AuthIdentityEntity authIdentity = AuthIdentityEntity.localPassword(
                UuidCreator.getTimeOrderedEpoch(), userId, normalizedEmail, passwordHash, now);
        authIdentityRepository.save(authIdentity);

        String rawToken = opaqueTokenCodec.generateOpaqueToken();
        Instant tokenExpiry = now.plus(properties.getVerificationTokenTtl());
        VerificationTokenEntity verificationToken = new VerificationTokenEntity(
                UuidCreator.getTimeOrderedEpoch(),
                userId,
                VerificationTokenType.EMAIL_VERIFICATION,
                opaqueTokenCodec.sha256Hex(rawToken),
                tokenExpiry,
                now);
        verificationTokenRepository.save(verificationToken);

        emailSender.sendVerificationEmail(normalizedEmail, profile.getDisplayName(), rawToken, tokenExpiry);
        log.info("Registered new user account (userId={}, status={})", userId, user.getAccountStatus());

        return new AuthDtos.RegisterResponse(
                user.getId(),
                user.getEmail(),
                user.isEmailVerified(),
                user.getAccountStatus(),
                toProfileDto(profile),
                user.getCreatedAt());
    }

    @Transactional(noRollbackFor = FinMindApiException.class)
    public AuthDtos.VerifyEmailResponse verifyEmail(AuthDtos.VerifyEmailRequest request, String clientIp) {
        redisGuard.enforceAuthIpRateLimit(clientIp);
        Instant now = clock.instant();
        String tokenHash = opaqueTokenCodec.sha256Hex(request.token().trim());

        VerificationTokenEntity tokenEntity = verificationTokenRepository
                .findByTokenHashAndTokenType(tokenHash, VerificationTokenType.EMAIL_VERIFICATION)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "TOKEN_EXPIRED_OR_CONSUMED",
                        "Verification token is invalid, expired, or has already been used.",
                        false));

        if (tokenEntity.isConsumed() || tokenEntity.isExpired(now)) {
            throw new FinMindApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "TOKEN_EXPIRED_OR_CONSUMED",
                    "Verification token is invalid, expired, or has already been used.",
                    false);
        }

        tokenEntity.consume(now);
        verificationTokenRepository.save(tokenEntity);

        UserEntity user = userRepository
                .findById(tokenEntity.getUserId())
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "TOKEN_EXPIRED_OR_CONSUMED",
                        "Verification token is invalid, expired, or has already been used.",
                        false));
        user.markEmailVerified(now);
        userRepository.save(user);

        authIdentityRepository
                .findByUserIdAndProvider(user.getId(), AuthProviderType.LOCAL_PASSWORD)
                .ifPresent(id -> {
                    id.markVerifiedOwnership(now);
                    authIdentityRepository.save(id);
                });

        log.info("Verified user email address (userId={})", user.getId());
        return new AuthDtos.VerifyEmailResponse(true, now);
    }

    @Transactional
    public AuthDtos.AcceptedMessageResponse resendVerification(
            AuthDtos.EmailOnlyRequest request, String clientIp) {
        redisGuard.enforceAuthIpRateLimit(clientIp);
        String normalizedEmail = normalizeEmail(request.email());

        Optional<UserEntity> maybeUser = userRepository.findActiveByEmailIgnoreCase(normalizedEmail);
        if (maybeUser.isPresent()) {
            UserEntity user = maybeUser.get();
            if (!user.isEmailVerified()) {
                redisGuard.enforceResendVerificationLimits(user.getId());
                Instant now = clock.instant();

                // Invalidate all prior unconsumed verification tokens
                List<VerificationTokenEntity> prior = verificationTokenRepository
                        .findAllByUserIdAndTokenTypeAndConsumedAtIsNull(
                                user.getId(), VerificationTokenType.EMAIL_VERIFICATION);
                for (VerificationTokenEntity old : prior) {
                    old.consume(now);
                }
                verificationTokenRepository.saveAll(prior);

                String rawToken = opaqueTokenCodec.generateOpaqueToken();
                Instant expiresAt = now.plus(properties.getVerificationTokenTtl());
                verificationTokenRepository.save(new VerificationTokenEntity(
                        UuidCreator.getTimeOrderedEpoch(),
                        user.getId(),
                        VerificationTokenType.EMAIL_VERIFICATION,
                        opaqueTokenCodec.sha256Hex(rawToken),
                        expiresAt,
                        now));

                String displayName = userProfileRepository
                        .findById(user.getId())
                        .map(UserProfileEntity::getDisplayName)
                        .orElse("FinMind User");
                emailSender.sendVerificationEmail(normalizedEmail, displayName, rawToken, expiresAt);
            }
        }

        // Uniform 202 response prevents email enumeration
        return new AuthDtos.AcceptedMessageResponse(
                "ACCEPTED", "If an unverified account exists, a verification email has been sent.");
    }

    @Transactional(noRollbackFor = FinMindApiException.class)
    public LoginOutcome login(
            AuthDtos.LoginRequest request, String clientIp, String userAgentSummary) {
        redisGuard.enforceAuthIpRateLimit(clientIp);
        Instant now = clock.instant();
        String normalizedEmail = normalizeEmail(request.email());

        Optional<UserEntity> maybeUser = userRepository.findActiveByEmailIgnoreCase(normalizedEmail);
        if (maybeUser.isEmpty()) {
            passwordPolicyService.consumeConstantTimeForUnknownAccount(request.password());
            throw invalidCredentials();
        }

        UserEntity user = maybeUser.get();
        if (user.getAccountStatus() == AccountStatus.DELETION_PENDING
                || user.getAccountStatus() == AccountStatus.DELETED) {
            passwordPolicyService.consumeConstantTimeForUnknownAccount(request.password());
            throw invalidCredentials();
        }

        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            int retrySeconds = (int) Math.max(1L, Duration.between(now, user.getLockedUntil()).toSeconds());
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCOUNT_LOCKED",
                    "Account is temporarily locked due to repeated failed login attempts. Retry after "
                            + retrySeconds
                            + " seconds.",
                    true,
                    retrySeconds,
                    List.of(),
                    List.of());
        }

        AuthIdentityEntity identity = authIdentityRepository
                .findByUserIdAndProvider(user.getId(), AuthProviderType.LOCAL_PASSWORD)
                .orElseThrow(() -> {
                    passwordPolicyService.consumeConstantTimeForUnknownAccount(request.password());
                    return invalidCredentials();
                });

        if (!passwordPolicyService.matches(request.password(), identity.getPasswordHash())) {
            int nextAttempts = user.getFailedLoginAttempts() + 1;
            Instant lockUntil = nextAttempts >= properties.getMaxFailedLoginAttempts()
                    ? now.plus(properties.getLockoutDuration())
                    : null;
            user.recordFailedLogin(nextAttempts, lockUntil, now);
            userRepository.save(user);

            if (lockUntil != null) {
                int retrySeconds = (int) properties.getLockoutDuration().toSeconds();
                log.warn("Account locked after {} failed login attempts (userId={})", nextAttempts, user.getId());
                throw new FinMindApiException(
                        HttpStatus.FORBIDDEN,
                        "ACCOUNT_LOCKED",
                        "Account is temporarily locked due to repeated failed login attempts. Retry after "
                                + retrySeconds
                                + " seconds.",
                        true,
                        retrySeconds,
                        List.of(),
                        List.of());
            }
            throw invalidCredentials();
        }

        // Valid credentials: reset failed attempt counters before checking email verification (Gate 3)
        if (user.getFailedLoginAttempts() > 0 || user.getLockedUntil() != null) {
            user.resetFailedLogins(now);
            userRepository.save(user);
        }

        if (!user.isEmailVerified()) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "EMAIL_NOT_VERIFIED",
                    "Email verification is required before signing in. Please verify your email address.",
                    false);
        }

        identity.recordLogin(now);
        authIdentityRepository.save(identity);

        UUID sessionId = UuidCreator.getTimeOrderedEpoch();
        UUID tokenFamilyId = UuidCreator.getTimeOrderedEpoch();
        JwtTokenService.IssuedAccessToken accessToken = jwtTokenService.issueAccessToken(user, sessionId, now);
        String rawRefreshToken = opaqueTokenCodec.generateOpaqueToken();

        RefreshSessionEntity session = new RefreshSessionEntity(
                sessionId,
                user.getId(),
                tokenFamilyId,
                opaqueTokenCodec.sha256Hex(rawRefreshToken),
                accessToken.jti(),
                truncate(userAgentSummary, 160),
                minimizeIp(clientIp),
                now.plus(properties.getRefreshTokenTtl()),
                now);
        refreshSessionRepository.save(session);

        UserProfileEntity profile = userProfileRepository
                .findById(user.getId())
                .orElseThrow(() -> new IllegalStateException("Missing profile for user " + user.getId()));

        AuthDtos.AuthTokenResponse body = new AuthDtos.AuthTokenResponse(
                accessToken.tokenValue(),
                "Bearer",
                accessToken.expiresInSeconds(),
                sessionId,
                new AuthDtos.AuthUserSummary(
                        user.getId(),
                        user.getEmail(),
                        user.isEmailVerified(),
                        user.getAccountStatus(),
                        toProfileDto(profile)));

        log.info("Authenticated user login (userId={}, sessionId={})", user.getId(), sessionId);
        return new LoginOutcome(body, rawRefreshToken);
    }

    @Transactional(noRollbackFor = FinMindApiException.class)
    public LoginOutcome refresh(
            String rawRefreshToken, String clientIp, String userAgentSummary) {
        redisGuard.enforceAuthIpRateLimit(clientIp);
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new FinMindApiException(
                    HttpStatus.UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "Missing refresh token.",
                    false);
        }

        Instant now = clock.instant();
        String tokenHash = opaqueTokenCodec.sha256Hex(rawRefreshToken.trim());

        RefreshSessionEntity existing = refreshSessionRepository
                .findByTokenHash(tokenHash)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.UNAUTHORIZED,
                        "UNAUTHORIZED",
                        "Invalid refresh token.",
                        false));

        // M2 Gate 1: Family-wide replay/reuse detection
        if (existing.isRevoked()) {
            List<RefreshSessionEntity> familyActive =
                    refreshSessionRepository.findAllByTokenFamilyIdAndRevokedAtIsNull(existing.getTokenFamilyId());
            for (RefreshSessionEntity sibling : familyActive) {
                sibling.revoke(SessionRevocationReason.TOKEN_REUSE_DETECTED, now);
                redisGuard.revokeAccessTokenJti(sibling.getLastAccessJti(), now);
            }
            refreshSessionRepository.saveAll(familyActive);
            redisGuard.revokeAccessTokenJti(existing.getLastAccessJti(), now);
            log.warn(
                    "Refresh token reuse detected! Revoked entire token family (userId={}, familyId={}, revokedCount={})",
                    existing.getUserId(),
                    existing.getTokenFamilyId(),
                    familyActive.size());
            throw new FinMindApiException(
                    HttpStatus.UNAUTHORIZED,
                    "REFRESH_TOKEN_REUSE_DETECTED",
                    "Refresh token reuse detected. All sessions in this login family have been revoked.",
                    false);
        }

        if (!existing.getExpiresAt().isAfter(now)) {
            existing.revoke(SessionRevocationReason.USER_LOGOUT, now);
            refreshSessionRepository.save(existing);
            throw new FinMindApiException(
                    HttpStatus.UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "Refresh token has expired. Please sign in again.",
                    false);
        }

        UserEntity user = userRepository
                .findById(existing.getUserId())
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "User account not found.", false));

        if (!user.isEmailVerified()
                || user.getAccountStatus() == AccountStatus.LOCKED
                || user.getAccountStatus() == AccountStatus.DELETION_PENDING
                || user.getAccountStatus() == AccountStatus.DELETED) {
            existing.revoke(SessionRevocationReason.REVOKE_ALL, now);
            refreshSessionRepository.save(existing);
            throw new FinMindApiException(
                    HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Account is not eligible for token refresh.", false);
        }

        // Rotate: revoke consumed refresh session and mint replacement in same family
        existing.revoke(SessionRevocationReason.USER_LOGOUT, now);
        refreshSessionRepository.save(existing);

        UUID newSessionId = UuidCreator.getTimeOrderedEpoch();
        JwtTokenService.IssuedAccessToken accessToken = jwtTokenService.issueAccessToken(user, newSessionId, now);
        String nextRawRefreshToken = opaqueTokenCodec.generateOpaqueToken();

        RefreshSessionEntity replacement = new RefreshSessionEntity(
                newSessionId,
                user.getId(),
                existing.getTokenFamilyId(),
                opaqueTokenCodec.sha256Hex(nextRawRefreshToken),
                accessToken.jti(),
                truncate(userAgentSummary != null ? userAgentSummary : existing.getUserAgentSummary(), 160),
                minimizeIp(clientIp),
                now.plus(properties.getRefreshTokenTtl()),
                now);
        refreshSessionRepository.save(replacement);

        UserProfileEntity profile = userProfileRepository
                .findById(user.getId())
                .orElseThrow(() -> new IllegalStateException("Missing profile for user " + user.getId()));

        AuthDtos.AuthTokenResponse body = new AuthDtos.AuthTokenResponse(
                accessToken.tokenValue(),
                "Bearer",
                accessToken.expiresInSeconds(),
                newSessionId,
                new AuthDtos.AuthUserSummary(
                        user.getId(),
                        user.getEmail(),
                        user.isEmailVerified(),
                        user.getAccountStatus(),
                        toProfileDto(profile)));

        return new LoginOutcome(body, nextRawRefreshToken);
    }

    @Transactional
    public void logout(UUID userId, String accessJti, Instant accessExpiresAt, UUID sessionId) {
        Instant now = clock.instant();
        redisGuard.revokeAccessTokenJti(accessJti, accessExpiresAt, now);

        if (sessionId != null) {
            refreshSessionRepository.findByIdAndUserId(sessionId, userId).ifPresent(session -> {
                session.revoke(SessionRevocationReason.USER_LOGOUT, now);
                redisGuard.revokeAccessTokenJti(session.getLastAccessJti(), now);
                refreshSessionRepository.save(session);
            });
        }
        log.info("Logged out session (userId={}, sessionId={})", userId, sessionId);
    }

    @Transactional
    public AuthDtos.AcceptedMessageResponse requestPasswordReset(
            AuthDtos.EmailOnlyRequest request, String clientIp) {
        redisGuard.enforceAuthIpRateLimit(clientIp);
        String normalizedEmail = normalizeEmail(request.email());

        userRepository.findActiveByEmailIgnoreCase(normalizedEmail).ifPresent(user -> {
            Instant now = clock.instant();
            List<VerificationTokenEntity> prior = verificationTokenRepository
                    .findAllByUserIdAndTokenTypeAndConsumedAtIsNull(
                            user.getId(), VerificationTokenType.PASSWORD_RESET);
            for (VerificationTokenEntity old : prior) {
                old.consume(now);
            }
            verificationTokenRepository.saveAll(prior);

            String rawToken = opaqueTokenCodec.generateOpaqueToken();
            Instant expiresAt = now.plus(properties.getPasswordResetTokenTtl());
            verificationTokenRepository.save(new VerificationTokenEntity(
                    UuidCreator.getTimeOrderedEpoch(),
                    user.getId(),
                    VerificationTokenType.PASSWORD_RESET,
                    opaqueTokenCodec.sha256Hex(rawToken),
                    expiresAt,
                    now));

            String displayName = userProfileRepository
                    .findById(user.getId())
                    .map(UserProfileEntity::getDisplayName)
                    .orElse("FinMind User");
            emailSender.sendPasswordResetEmail(normalizedEmail, displayName, rawToken, expiresAt);
        });

        return new AuthDtos.AcceptedMessageResponse(
                "ACCEPTED", "If an account exists for that email, password reset instructions have been sent.");
    }

    @Transactional(noRollbackFor = FinMindApiException.class)
    public AuthDtos.PasswordResetConfirmResponse confirmPasswordReset(
            AuthDtos.PasswordResetConfirmRequest request, String clientIp) {
        redisGuard.enforceAuthIpRateLimit(clientIp);
        passwordPolicyService.validateOrThrow(request.newPassword(), "newPassword");

        Instant now = clock.instant();
        String tokenHash = opaqueTokenCodec.sha256Hex(request.token().trim());

        VerificationTokenEntity tokenEntity = verificationTokenRepository
                .findByTokenHashAndTokenType(tokenHash, VerificationTokenType.PASSWORD_RESET)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "TOKEN_EXPIRED_OR_CONSUMED",
                        "Password reset token is invalid, expired, or has already been used.",
                        false));

        if (tokenEntity.isConsumed() || tokenEntity.isExpired(now)) {
            throw new FinMindApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "TOKEN_EXPIRED_OR_CONSUMED",
                    "Password reset token is invalid, expired, or has already been used.",
                    false);
        }

        tokenEntity.consume(now);
        verificationTokenRepository.save(tokenEntity);

        UUID userId = tokenEntity.getUserId();
        String newHash = passwordPolicyService.hash(request.newPassword());

        AuthIdentityEntity identity = authIdentityRepository
                .findByUserIdAndProvider(userId, AuthProviderType.LOCAL_PASSWORD)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "TOKEN_EXPIRED_OR_CONSUMED",
                        "Password reset is not available for this account.",
                        false));
        identity.updatePasswordHash(newHash, now);
        authIdentityRepository.save(identity);

        userRepository.findById(userId).ifPresent(user -> {
            user.resetFailedLogins(now);
            userRepository.save(user);
        });

        // Revoke all active refresh sessions & denylist all active access JTIs
        List<RefreshSessionEntity> activeSessions =
                refreshSessionRepository.findAllByUserIdAndRevokedAtIsNullOrderByExpiresAtDesc(userId);
        for (RefreshSessionEntity session : activeSessions) {
            session.revoke(SessionRevocationReason.PASSWORD_RESET, now);
            redisGuard.revokeAccessTokenJti(session.getLastAccessJti(), now);
        }
        refreshSessionRepository.saveAll(activeSessions);

        log.info("Completed password reset and revoked {} active sessions (userId={})", activeSessions.size(), userId);
        return new AuthDtos.PasswordResetConfirmResponse(true, true);
    }

    private void validateTosVersion(String tosVersion) {
        if (tosVersion == null || !properties.getCurrentTosVersion().equals(tosVersion.trim())) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Terms of Service and Privacy Policy acceptance must match the current version ("
                            + properties.getCurrentTosVersion()
                            + ").",
                    false,
                    null,
                    List.of(new ApiProblemDetail.FieldErrorDetail(
                            "tosVersion",
                            "UNSUPPORTED_TOS_VERSION",
                            "Accepted terms version must equal " + properties.getCurrentTosVersion())),
                    List.of());
        }
    }

    private void validateTimeZone(String timeZone) {
        try {
            ZoneId.of(timeZone);
        } catch (Exception ex) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Invalid IANA time zone identifier.",
                    false,
                    null,
                    List.of(new ApiProblemDetail.FieldErrorDetail(
                            "timeZone", "INVALID_TIME_ZONE", "Must be a valid IANA time zone (e.g. Asia/Kolkata)")),
                    List.of());
        }
    }

    private static FinMindApiException invalidCredentials() {
        return new FinMindApiException(
                HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password.", false);
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    private static String minimizeIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        String trimmed = ip.trim();
        int lastDot = trimmed.lastIndexOf('.');
        if (lastDot > 0) {
            return trimmed.substring(0, lastDot) + ".0/24";
        }
        return truncate(trimmed, 64);
    }

    static AuthDtos.UserProfileDto toProfileDto(UserProfileEntity profile) {
        return new AuthDtos.UserProfileDto(
                profile.getUserId(),
                profile.getDisplayName(),
                profile.getLocale(),
                profile.getTimeZone(),
                profile.getPreferredCurrency(),
                profile.getVersion());
    }

    public record LoginOutcome(AuthDtos.AuthTokenResponse responseBody, String rawRefreshToken) {}
}

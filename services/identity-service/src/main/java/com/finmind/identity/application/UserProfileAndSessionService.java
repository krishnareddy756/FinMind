package com.finmind.identity.application;

import com.finmind.common.web.ApiProblemDetail;
import com.finmind.common.web.FinMindApiException;
import com.finmind.identity.api.AuthDtos;
import com.finmind.identity.domain.RefreshSessionEntity;
import com.finmind.identity.domain.SessionRevocationReason;
import com.finmind.identity.domain.UserEntity;
import com.finmind.identity.domain.UserProfileEntity;
import com.finmind.identity.repository.AuthIdentityRepository;
import com.finmind.identity.repository.RefreshSessionRepository;
import com.finmind.identity.repository.UserProfileRepository;
import com.finmind.identity.repository.UserRepository;
import com.finmind.identity.security.IdentityRedisGuard;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserProfileAndSessionService {

    private final UserRepository userRepository;
    private final UserProfileRepository userProfileRepository;
    private final AuthIdentityRepository authIdentityRepository;
    private final RefreshSessionRepository refreshSessionRepository;
    private final IdentityRedisGuard redisGuard;

    public UserProfileAndSessionService(
            UserRepository userRepository,
            UserProfileRepository userProfileRepository,
            AuthIdentityRepository authIdentityRepository,
            RefreshSessionRepository refreshSessionRepository,
            IdentityRedisGuard redisGuard) {
        this.userRepository = userRepository;
        this.userProfileRepository = userProfileRepository;
        this.authIdentityRepository = authIdentityRepository;
        this.refreshSessionRepository = refreshSessionRepository;
        this.redisGuard = redisGuard;
    }

    @Transactional(readOnly = true)
    public AuthDtos.UserProfileResponse getProfile(UUID userId) {
        UserEntity user = userRepository
                .findById(userId)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "User account not found.", false));
        UserProfileEntity profile = userProfileRepository
                .findById(userId)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "User profile not found.", false));
        List<String> providers = authIdentityRepository.findAllByUserId(userId).stream()
                .map(id -> id.getProvider().name())
                .sorted()
                .toList();

        return toResponse(user, profile, providers);
    }

    @Transactional
    public AuthDtos.UserProfileResponse updateProfile(
            UUID userId, AuthDtos.UpdateProfileRequest request, Long ifMatchVersion) {
        UserEntity user = userRepository
                .findById(userId)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "User account not found.", false));
        UserProfileEntity profile = userProfileRepository
                .findById(userId)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "User profile not found.", false));

        Long expected = ifMatchVersion != null ? ifMatchVersion : request.expectedVersion();
        if (expected != null && profile.getVersion() != expected) {
            throw new FinMindApiException(
                    HttpStatus.CONFLICT,
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Profile was modified concurrently. Refresh and retry.",
                    true);
        }

        if (request.timeZone() != null) {
            try {
                ZoneId.of(request.timeZone().trim());
            } catch (Exception ex) {
                throw new FinMindApiException(
                        HttpStatus.BAD_REQUEST,
                        "VALIDATION_ERROR",
                        "Invalid IANA time zone identifier.",
                        false,
                        null,
                        List.of(new ApiProblemDetail.FieldErrorDetail(
                                "timeZone", "INVALID_TIME_ZONE", "Invalid IANA time zone")),
                        List.of());
            }
        }

        profile.updatePreferences(
                request.displayName() != null ? request.displayName().trim() : null,
                request.locale() != null ? request.locale().trim() : null,
                request.timeZone() != null ? request.timeZone().trim() : null,
                request.preferredCurrency() != null
                        ? request.preferredCurrency().trim().toUpperCase(Locale.ROOT)
                        : null,
                Instant.now());
        userProfileRepository.saveAndFlush(profile);

        List<String> providers = authIdentityRepository.findAllByUserId(userId).stream()
                .map(id -> id.getProvider().name())
                .sorted()
                .toList();
        return toResponse(user, profile, providers);
    }

    @Transactional(readOnly = true)
    public AuthDtos.SessionListResponse listActiveSessions(UUID userId, UUID currentSessionId) {
        Instant now = Instant.now();
        List<AuthDtos.RefreshSessionDto> items = refreshSessionRepository
                .findAllByUserIdAndRevokedAtIsNullOrderByExpiresAtDesc(userId)
                .stream()
                .filter(s -> s.getExpiresAt().isAfter(now))
                .map(s -> new AuthDtos.RefreshSessionDto(
                        s.getId(),
                        s.getUserAgentSummary(),
                        s.getIpPrefix(),
                        s.getCreatedAt(),
                        s.getExpiresAt(),
                        s.getId().equals(currentSessionId)))
                .toList();
        return new AuthDtos.SessionListResponse(items);
    }

    @Transactional
    public void revokeSession(UUID userId, UUID sessionId) {
        // Anti-IDOR (AC-02 / BR-01): composite (sessionId, userId) lookup; foreign session returns 404
        RefreshSessionEntity session = refreshSessionRepository
                .findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Session not found.", false));

        Instant now = Instant.now();
        if (!session.isRevoked()) {
            session.revoke(SessionRevocationReason.USER_LOGOUT, now);
            refreshSessionRepository.save(session);
        }
        redisGuard.revokeAccessTokenJti(session.getLastAccessJti(), now);
    }

    @Transactional
    public AuthDtos.RevokeSessionsResponse revokeSessions(
            UUID userId, UUID currentSessionId, String currentJti, boolean includeCurrent) {
        Instant now = Instant.now();
        List<RefreshSessionEntity> active =
                refreshSessionRepository.findAllByUserIdAndRevokedAtIsNullOrderByExpiresAtDesc(userId);
        int count = 0;
        for (RefreshSessionEntity session : active) {
            if (!includeCurrent && session.getId().equals(currentSessionId)) {
                continue;
            }
            session.revoke(SessionRevocationReason.REVOKE_ALL, now);
            redisGuard.revokeAccessTokenJti(session.getLastAccessJti(), now);
            count++;
        }
        refreshSessionRepository.saveAll(active);
        if (includeCurrent && currentJti != null) {
            redisGuard.revokeAccessTokenJti(currentJti, null, now);
        }
        return new AuthDtos.RevokeSessionsResponse(count);
    }

    private static AuthDtos.UserProfileResponse toResponse(
            UserEntity user, UserProfileEntity profile, List<String> providers) {
        return new AuthDtos.UserProfileResponse(
                user.getId(),
                user.getEmail(),
                user.isEmailVerified(),
                user.getAccountStatus(),
                profile.getDisplayName(),
                profile.getLocale(),
                profile.getTimeZone(),
                profile.getPreferredCurrency(),
                providers,
                profile.getVersion(),
                profile.getCreatedAt(),
                profile.getUpdatedAt());
    }
}

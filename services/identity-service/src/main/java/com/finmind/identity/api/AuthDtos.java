package com.finmind.identity.api;

import com.finmind.identity.domain.AccountStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(min = 12, max = 128) String password,
            @NotBlank @Size(min = 1, max = 120) String displayName,
            @Size(max = 16) String locale,
            @Size(max = 64) String timeZone,
            @Pattern(regexp = "^[A-Z]{3}$", message = "preferredCurrency must be a 3-letter ISO 4217 code")
                    String preferredCurrency,
            @NotBlank @Size(max = 32) String tosVersion) {}

    public record UserProfileDto(
            UUID userId,
            String displayName,
            String locale,
            String timeZone,
            String preferredCurrency,
            long version) {}

    public record RegisterResponse(
            UUID userId,
            String email,
            boolean emailVerified,
            AccountStatus accountStatus,
            UserProfileDto profile,
            Instant createdAt) {}

    public record LoginRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(max = 128) String password) {}

    public record AuthUserSummary(
            UUID userId,
            String email,
            boolean emailVerified,
            AccountStatus accountStatus,
            UserProfileDto profile) {}

    public record AuthTokenResponse(
            String accessToken,
            String tokenType,
            long expiresInSeconds,
            UUID sessionId,
            AuthUserSummary user) {}

    public record LogoutRequest(UUID sessionId) {}

    public record VerifyEmailRequest(@NotBlank @Size(min = 32, max = 256) String token) {}

    public record VerifyEmailResponse(boolean emailVerified, Instant verifiedAt) {}

    public record EmailOnlyRequest(@NotBlank @Email @Size(max = 320) String email) {}

    public record AcceptedMessageResponse(String status, String message) {}

    public record PasswordResetConfirmRequest(
            @NotBlank @Size(min = 32, max = 256) String token,
            @NotBlank @Size(min = 12, max = 128) String newPassword) {}

    public record PasswordResetConfirmResponse(boolean passwordUpdated, boolean sessionsRevoked) {}

    public record UserProfileResponse(
            UUID userId,
            String email,
            boolean emailVerified,
            AccountStatus accountStatus,
            String displayName,
            String locale,
            String timeZone,
            String preferredCurrency,
            List<String> linkedProviders,
            long version,
            Instant createdAt,
            Instant updatedAt) {}

    public record UpdateProfileRequest(
            @Size(min = 1, max = 120) String displayName,
            @Size(min = 2, max = 16) String locale,
            @Size(min = 1, max = 64) String timeZone,
            @Pattern(regexp = "^[A-Z]{3}$", message = "preferredCurrency must be a 3-letter ISO 4217 code")
                    String preferredCurrency,
            Long expectedVersion) {}

    public record RefreshSessionDto(
            UUID sessionId,
            String userAgentSummary,
            String ipPrefix,
            Instant createdAt,
            Instant expiresAt,
            boolean isCurrent) {}

    public record SessionListResponse(List<RefreshSessionDto> items) {}

    public record RevokeSessionsResponse(int revokedCount) {}
}

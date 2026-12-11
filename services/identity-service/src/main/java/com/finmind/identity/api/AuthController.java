package com.finmind.identity.api;

import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.security.JwtUserContextExtractor;
import com.finmind.common.web.FinMindApiException;
import com.finmind.identity.application.AuthService;
import com.finmind.identity.config.AuthPolicyProperties;
import com.finmind.identity.security.CsrfOriginGuard;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final CsrfOriginGuard csrfOriginGuard;
    private final AuthPolicyProperties properties;

    public AuthController(
            AuthService authService, CsrfOriginGuard csrfOriginGuard, AuthPolicyProperties properties) {
        this.authService = authService;
        this.csrfOriginGuard = csrfOriginGuard;
        this.properties = properties;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthDtos.RegisterResponse> register(
            @Valid @RequestBody AuthDtos.RegisterRequest request, HttpServletRequest httpRequest) {
        AuthDtos.RegisterResponse response = authService.register(request, resolveClientIp(httpRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/verify-email")
    public ResponseEntity<AuthDtos.VerifyEmailResponse> verifyEmail(
            @Valid @RequestBody AuthDtos.VerifyEmailRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(authService.verifyEmail(request, resolveClientIp(httpRequest)));
    }

    @PostMapping("/verify-email/resend")
    public ResponseEntity<AuthDtos.AcceptedMessageResponse> resendVerification(
            @Valid @RequestBody AuthDtos.EmailOnlyRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(authService.resendVerification(request, resolveClientIp(httpRequest)));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthDtos.AuthTokenResponse> login(
            @Valid @RequestBody AuthDtos.LoginRequest request, HttpServletRequest httpRequest) {
        AuthService.LoginOutcome outcome = authService.login(
                request, resolveClientIp(httpRequest), httpRequest.getHeader(HttpHeaders.USER_AGENT));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, buildRefreshCookie(outcome.rawRefreshToken()).toString())
                .body(outcome.responseBody());
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthDtos.AuthTokenResponse> refresh(HttpServletRequest httpRequest) {
        csrfOriginGuard.verifyCsrf(httpRequest);
        String rawRefreshToken = extractRefreshCookie(httpRequest);
        try {
            AuthService.LoginOutcome outcome = authService.refresh(
                    rawRefreshToken, resolveClientIp(httpRequest), httpRequest.getHeader(HttpHeaders.USER_AGENT));
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, buildRefreshCookie(outcome.rawRefreshToken()).toString())
                    .body(outcome.responseBody());
        } catch (FinMindApiException ex) {
            if ("REFRESH_TOKEN_REUSE_DETECTED".equals(ex.getErrorCode())) {
                // Ensure caller's compromised cookie is cleared even on replay error
                throw ex;
            }
            throw ex;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody(required = false) AuthDtos.LogoutRequest request,
            HttpServletRequest httpRequest) {
        csrfOriginGuard.verifyCsrf(httpRequest);
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        UUID sessionId = request != null && request.sessionId() != null
                ? request.sessionId()
                : parseUuidClaim(jwt.getClaimAsString("sid"));
        authService.logout(user.userId(), jwt.getId(), jwt.getExpiresAt(), sessionId);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, clearRefreshCookie().toString())
                .build();
    }

    @PostMapping("/password-reset/request")
    public ResponseEntity<AuthDtos.AcceptedMessageResponse> requestPasswordReset(
            @Valid @RequestBody AuthDtos.EmailOnlyRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(authService.requestPasswordReset(request, resolveClientIp(httpRequest)));
    }

    @PostMapping("/password-reset/confirm")
    public ResponseEntity<AuthDtos.PasswordResetConfirmResponse> confirmPasswordReset(
            @Valid @RequestBody AuthDtos.PasswordResetConfirmRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(authService.confirmPasswordReset(request, resolveClientIp(httpRequest)));
    }

    /**
     * Approved M2 Gate 4 (OQ-18, 10 Dec 2026): Google OIDC remains disabled throughout M2.
     */
    @PostMapping({"/oauth/google", "/oauth/google/link"})
    public ResponseEntity<Void> googleOidcDisabled() {
        throw new FinMindApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "FEATURE_DISABLED",
                "Google OAuth/OIDC sign-in and linking are disabled in this deployment.",
                false);
    }

    private ResponseCookie buildRefreshCookie(String rawToken) {
        AuthPolicyProperties.CookieProperties cfg = properties.getCookie();
        return ResponseCookie.from(cfg.getName(), rawToken)
                .httpOnly(true)
                .secure(cfg.isSecure())
                .sameSite(cfg.getSameSite())
                .path(cfg.getPath())
                .maxAge(properties.getRefreshTokenTtl())
                .build();
    }

    private ResponseCookie clearRefreshCookie() {
        AuthPolicyProperties.CookieProperties cfg = properties.getCookie();
        return ResponseCookie.from(cfg.getName(), "")
                .httpOnly(true)
                .secure(cfg.isSecure())
                .sameSite(cfg.getSameSite())
                .path(cfg.getPath())
                .maxAge(0)
                .build();
    }

    private String extractRefreshCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String cookieName = properties.getCookie().getName();
        return Arrays.stream(cookies)
                .filter(c -> cookieName.equals(c.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }

    private static String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private static UUID parseUuidClaim(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}

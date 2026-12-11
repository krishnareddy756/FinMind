package com.finmind.identity.api;

import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.security.JwtUserContextExtractor;
import com.finmind.identity.application.UserProfileAndSessionService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final UserProfileAndSessionService service;

    public MeController(UserProfileAndSessionService service) {
        this.service = service;
    }

    @GetMapping("/profile")
    public ResponseEntity<AuthDtos.UserProfileResponse> getProfile(@AuthenticationPrincipal Jwt jwt) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        AuthDtos.UserProfileResponse profile = service.getProfile(user.userId());
        return ResponseEntity.ok().eTag("\"" + profile.version() + "\"").body(profile);
    }

    @PatchMapping("/profile")
    public ResponseEntity<AuthDtos.UserProfileResponse> updateProfile(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody AuthDtos.UpdateProfileRequest request) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        Long parsedIfMatch = parseETagVersion(ifMatch);
        AuthDtos.UserProfileResponse updated = service.updateProfile(user.userId(), request, parsedIfMatch);
        return ResponseEntity.ok().eTag("\"" + updated.version() + "\"").body(updated);
    }

    @GetMapping("/sessions")
    public ResponseEntity<AuthDtos.SessionListResponse> listSessions(@AuthenticationPrincipal Jwt jwt) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        return ResponseEntity.ok(service.listActiveSessions(user.userId(), parseSid(jwt)));
    }

    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<Void> revokeSession(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        service.revokeSession(user.userId(), sessionId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/sessions")
    public ResponseEntity<AuthDtos.RevokeSessionsResponse> revokeAllSessions(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(name = "includeCurrent", defaultValue = "false") boolean includeCurrent) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        return ResponseEntity.ok(service.revokeSessions(user.userId(), parseSid(jwt), jwt.getId(), includeCurrent));
    }

    private static UUID parseSid(Jwt jwt) {
        String raw = jwt.getClaimAsString("sid");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static Long parseETagVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return null;
        }
        String cleaned = ifMatch.trim().replace("W/", "").replace("\"", "");
        try {
            return Long.parseLong(cleaned);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}

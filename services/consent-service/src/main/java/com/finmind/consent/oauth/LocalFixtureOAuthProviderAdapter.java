package com.finmind.consent.oauth;

import com.finmind.common.web.FinMindApiException;
import com.finmind.consent.domain.ProviderCode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Safe local fixture OAuth adapter used exclusively for automated verification when INDmoney live integration
 * remains disabled (DEC-14 / OQ-06). Never performs network calls to live external financial providers.
 */
@Component
public class LocalFixtureOAuthProviderAdapter implements OAuthProviderAdapter {

    private final Clock clock;

    public LocalFixtureOAuthProviderAdapter(Clock clock) {
        this.clock = clock;
    }

    @Override
    public String buildAuthorizationUrl(
            ProviderCode providerCode,
            String redirectUri,
            String state,
            String codeChallengeS256,
            List<String> readOnlyScopes) {
        String scopeParam = String.join(" ", readOnlyScopes);
        return "https://oauth-fixture.finmind.local/" + providerCode.pathSlug() + "/authorize"
                + "?response_type=code"
                + "&redirect_uri=" + enc(redirectUri)
                + "&scope=" + enc(scopeParam)
                + "&state=" + enc(state)
                + "&code_challenge=" + enc(codeChallengeS256)
                + "&code_challenge_method=S256";
    }

    @Override
    public TokenExchangeResult exchangeAuthorizationCode(
            ProviderCode providerCode, String authorizationCode, String codeVerifier, String redirectUri) {
        if (authorizationCode == null || authorizationCode.isBlank()) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "OAuth authorization code is required.", false);
        }
        if ("fixture_write_scope_code".equals(authorizationCode)) {
            return new TokenExchangeResult(
                    "fixture-acct-write-attempt",
                    "fixture-access-token-rejected",
                    "fixture-refresh-token-rejected",
                    clock.instant().plus(Duration.ofMinutes(30)),
                    clock.instant().plus(Duration.ofDays(7)),
                    List.of("portfolio:read", "insights:write"));
        }
        if ("fixture_invalid_code".equals(authorizationCode)) {
            throw new FinMindApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "OAUTH_CODE_REJECTED",
                    "Authorization code was rejected by provider.",
                    false);
        }
        Instant now = clock.instant();
        return new TokenExchangeResult(
                "fixture-acct-" + providerCode.pathSlug(),
                "fixture-access-" + authorizationCode,
                "fixture-refresh-" + authorizationCode,
                now.plus(Duration.ofMinutes(30)),
                now.plus(Duration.ofDays(7)),
                List.of("portfolio:read", "market:read"));
    }

    @Override
    public boolean revokeProviderToken(ProviderCode providerCode, String tokenHint) {
        return true;
    }

    private static String enc(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}

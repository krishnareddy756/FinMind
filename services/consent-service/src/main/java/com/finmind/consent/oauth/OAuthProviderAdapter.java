package com.finmind.consent.oauth;

import com.finmind.consent.domain.ProviderCode;
import java.time.Instant;
import java.util.List;

/**
 * Provider-neutral OAuth 2.1 PKCE adapter boundary (ADR-011 / DEC-14).
 * Live INDmoney endpoints remain unimplemented and gated until commercial ToS and OAuth registration are approved.
 */
public interface OAuthProviderAdapter {

    String buildAuthorizationUrl(
            ProviderCode providerCode,
            String redirectUri,
            String state,
            String codeChallengeS256,
            List<String> readOnlyScopes);

    TokenExchangeResult exchangeAuthorizationCode(
            ProviderCode providerCode, String authorizationCode, String codeVerifier, String redirectUri);

    boolean revokeProviderToken(ProviderCode providerCode, String tokenHint);

    record TokenExchangeResult(
            String providerAccountRef,
            String accessToken,
            String refreshToken,
            Instant accessTokenExpiresAt,
            Instant refreshTokenExpiresAt,
            List<String> grantedScopes) {}
}

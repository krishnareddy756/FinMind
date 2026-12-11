package com.finmind.identity.security;

import com.finmind.identity.config.AuthPolicyProperties;
import com.finmind.identity.domain.UserEntity;
import com.github.f4b6a3.uuid.UuidCreator;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Issues short-lived RS256 access JWTs per ADR-007 / M2 Gate 1 (15 min TTL, minimal claims).
 */
@Service
public class JwtTokenService {

    private final RsaSigningKeyManager keyManager;
    private final AuthPolicyProperties properties;

    public JwtTokenService(RsaSigningKeyManager keyManager, AuthPolicyProperties properties) {
        this.keyManager = keyManager;
        this.properties = properties;
    }

    public IssuedAccessToken issueAccessToken(UserEntity user, UUID sessionId, Instant now) {
        UUID jti = UuidCreator.getTimeOrderedEpoch();
        Instant expiresAt = now.plus(properties.getAccessTokenTtl());
        RSAKey signingKey = keyManager.getActiveSigningKey();

        try {
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(signingKey.getKeyID())
                    .type(JOSEObjectType.JWT)
                    .build();

            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(properties.getIssuer())
                    .subject(user.getId().toString())
                    .audience(List.of(properties.getAudience()))
                    .jwtID(jti.toString())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(expiresAt))
                    .claim("sid", sessionId.toString())
                    .claim("email_verified", user.isEmailVerified())
                    .claim("scope", "user")
                    .build();

            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner(signingKey));
            return new IssuedAccessToken(
                    jwt.serialize(), jti, expiresAt, properties.getAccessTokenTtl().toSeconds());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign RS256 access JWT", ex);
        }
    }

    public record IssuedAccessToken(String tokenValue, UUID jti, Instant expiresAt, long expiresInSeconds) {}
}

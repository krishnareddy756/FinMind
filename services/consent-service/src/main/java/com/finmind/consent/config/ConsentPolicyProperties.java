package com.finmind.consent.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "finmind")
public class ConsentPolicyProperties {

    private final Auth auth = new Auth();
    private final Consent consent = new Consent();
    private final Kms kms = new Kms();
    private final InternalAuth internalAuth = new InternalAuth();
    private final Gates gates = new Gates();

    public Auth getAuth() {
        return auth;
    }

    public Consent getConsent() {
        return consent;
    }

    public Kms getKms() {
        return kms;
    }

    public InternalAuth getInternalAuth() {
        return internalAuth;
    }

    public Gates getGates() {
        return gates;
    }

    public static class Auth {
        private String issuer = "https://api.finmind.app";
        private String audience = "finmind-api";
        private String jwksUri = "http://localhost:8081/.well-known/jwks.json";

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public String getAudience() {
            return audience;
        }

        public void setAudience(String audience) {
            this.audience = audience;
        }

        public String getJwksUri() {
            return jwksUri;
        }

        public void setJwksUri(String jwksUri) {
            this.jwksUri = jwksUri;
        }
    }

    public static class Consent {
        private String currentConsentVersion = "v1.0";
        private Duration oauthStateTtl = Duration.ofMinutes(10);
        private List<String> allowedRedirectUris =
                new ArrayList<>(List.of("http://localhost:5173/settings/connections/callback"));

        public String getCurrentConsentVersion() {
            return currentConsentVersion;
        }

        public void setCurrentConsentVersion(String currentConsentVersion) {
            this.currentConsentVersion = currentConsentVersion;
        }

        public Duration getOauthStateTtl() {
            return oauthStateTtl;
        }

        public void setOauthStateTtl(Duration oauthStateTtl) {
            this.oauthStateTtl = oauthStateTtl;
        }

        public List<String> getAllowedRedirectUris() {
            return allowedRedirectUris;
        }

        public void setAllowedRedirectUris(List<String> allowedRedirectUris) {
            this.allowedRedirectUris = allowedRedirectUris;
        }
    }

    public static class Kms {
        private String provider = "local";
        private String keyId = "local-dev-kek-v1";
        private String awsRegion = "ap-south-1";

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }

        public String getKeyId() {
            return keyId;
        }

        public void setKeyId(String keyId) {
            this.keyId = keyId;
        }

        public String getAwsRegion() {
            return awsRegion;
        }

        public void setAwsRegion(String awsRegion) {
            this.awsRegion = awsRegion;
        }
    }

    public static class InternalAuth {
        private String portfolioServiceSecret = "";
        private long maxClockSkewSeconds = 60L;

        public String getPortfolioServiceSecret() {
            return portfolioServiceSecret;
        }

        public void setPortfolioServiceSecret(String portfolioServiceSecret) {
            this.portfolioServiceSecret = portfolioServiceSecret;
        }

        public long getMaxClockSkewSeconds() {
            return maxClockSkewSeconds;
        }

        public void setMaxClockSkewSeconds(long maxClockSkewSeconds) {
            this.maxClockSkewSeconds = maxClockSkewSeconds;
        }
    }

    public static class Gates {
        private boolean indmoneyEnabled = false;
        private boolean dataRightsExecutionEnabled = false;

        public boolean isIndmoneyEnabled() {
            return indmoneyEnabled;
        }

        public void setIndmoneyEnabled(boolean indmoneyEnabled) {
            this.indmoneyEnabled = indmoneyEnabled;
        }

        public boolean isDataRightsExecutionEnabled() {
            return dataRightsExecutionEnabled;
        }

        public void setDataRightsExecutionEnabled(boolean dataRightsExecutionEnabled) {
            this.dataRightsExecutionEnabled = dataRightsExecutionEnabled;
        }
    }
}

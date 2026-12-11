package com.finmind.identity.config;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "finmind.auth")
public class AuthPolicyProperties {

    private String issuer = "https://api.finmind.app";
    private String audience = "finmind-api";
    private Duration accessTokenTtl = Duration.ofMinutes(15);
    private Duration refreshTokenTtl = Duration.ofDays(14);
    private Duration verificationTokenTtl = Duration.ofHours(24);
    private Duration passwordResetTokenTtl = Duration.ofHours(1);
    private Duration resendCooldown = Duration.ofSeconds(60);
    private Duration resendWindow = Duration.ofMinutes(15);
    private int resendMaxPerWindow = 3;
    private int maxFailedLoginAttempts = 5;
    private Duration lockoutDuration = Duration.ofMinutes(15);
    private int authRateLimitPerMinute = 10;
    private String currentTosVersion = "v1.0";
    private boolean googleOidcEnabled = false;
    private String allowedOrigins = "http://localhost:5173";
    private CookieProperties cookie = new CookieProperties();
    private JwtKeyProperties jwt = new JwtKeyProperties();

    public List<String> allowedOriginList() {
        return Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .toList();
    }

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

    public Duration getAccessTokenTtl() {
        return accessTokenTtl;
    }

    public void setAccessTokenTtl(Duration accessTokenTtl) {
        this.accessTokenTtl = accessTokenTtl;
    }

    public Duration getRefreshTokenTtl() {
        return refreshTokenTtl;
    }

    public void setRefreshTokenTtl(Duration refreshTokenTtl) {
        this.refreshTokenTtl = refreshTokenTtl;
    }

    public Duration getVerificationTokenTtl() {
        return verificationTokenTtl;
    }

    public void setVerificationTokenTtl(Duration verificationTokenTtl) {
        this.verificationTokenTtl = verificationTokenTtl;
    }

    public Duration getPasswordResetTokenTtl() {
        return passwordResetTokenTtl;
    }

    public void setPasswordResetTokenTtl(Duration passwordResetTokenTtl) {
        this.passwordResetTokenTtl = passwordResetTokenTtl;
    }

    public Duration getResendCooldown() {
        return resendCooldown;
    }

    public void setResendCooldown(Duration resendCooldown) {
        this.resendCooldown = resendCooldown;
    }

    public Duration getResendWindow() {
        return resendWindow;
    }

    public void setResendWindow(Duration resendWindow) {
        this.resendWindow = resendWindow;
    }

    public int getResendMaxPerWindow() {
        return resendMaxPerWindow;
    }

    public void setResendMaxPerWindow(int resendMaxPerWindow) {
        this.resendMaxPerWindow = resendMaxPerWindow;
    }

    public int getMaxFailedLoginAttempts() {
        return maxFailedLoginAttempts;
    }

    public void setMaxFailedLoginAttempts(int maxFailedLoginAttempts) {
        this.maxFailedLoginAttempts = maxFailedLoginAttempts;
    }

    public Duration getLockoutDuration() {
        return lockoutDuration;
    }

    public void setLockoutDuration(Duration lockoutDuration) {
        this.lockoutDuration = lockoutDuration;
    }

    public int getAuthRateLimitPerMinute() {
        return authRateLimitPerMinute;
    }

    public void setAuthRateLimitPerMinute(int authRateLimitPerMinute) {
        this.authRateLimitPerMinute = authRateLimitPerMinute;
    }

    public String getCurrentTosVersion() {
        return currentTosVersion;
    }

    public void setCurrentTosVersion(String currentTosVersion) {
        this.currentTosVersion = currentTosVersion;
    }

    public boolean isGoogleOidcEnabled() {
        return googleOidcEnabled;
    }

    public void setGoogleOidcEnabled(boolean googleOidcEnabled) {
        this.googleOidcEnabled = googleOidcEnabled;
    }

    public String getAllowedOrigins() {
        return allowedOrigins;
    }

    public void setAllowedOrigins(String allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    public CookieProperties getCookie() {
        return cookie;
    }

    public void setCookie(CookieProperties cookie) {
        this.cookie = cookie;
    }

    public JwtKeyProperties getJwt() {
        return jwt;
    }

    public void setJwt(JwtKeyProperties jwt) {
        this.jwt = jwt;
    }

    public static class CookieProperties {
        private String name = "finmind_refresh_token";
        private String path = "/api/v1/auth";
        private String sameSite = "Strict";
        private boolean secure = true;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public String getSameSite() {
            return sameSite;
        }

        public void setSameSite(String sameSite) {
            this.sameSite = sameSite;
        }

        public boolean isSecure() {
            return secure;
        }

        public void setSecure(boolean secure) {
            this.secure = secure;
        }
    }

    public static class JwtKeyProperties {
        private String keyId = "finmind-rs256-v1";
        private String privateKeyPem = "";
        private String previousPublicKeysJwks = "";

        public String getKeyId() {
            return keyId;
        }

        public void setKeyId(String keyId) {
            this.keyId = keyId;
        }

        public String getPrivateKeyPem() {
            return privateKeyPem;
        }

        public void setPrivateKeyPem(String privateKeyPem) {
            this.privateKeyPem = privateKeyPem;
        }

        public String getPreviousPublicKeysJwks() {
            return previousPublicKeysJwks;
        }

        public void setPreviousPublicKeysJwks(String previousPublicKeysJwks) {
            this.previousPublicKeysJwks = previousPublicKeysJwks;
        }
    }
}

package com.finmind.analytics.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "finmind.analytics")
public class AnalyticsPolicyProperties {

    private final Auth auth = new Auth();
    private final Clients clients = new Clients();
    private final Cache cache = new Cache();
    private final Gates gates = new Gates();

    public Auth getAuth() {
        return auth;
    }

    public Clients getClients() {
        return clients;
    }

    public Cache getCache() {
        return cache;
    }

    public Gates getGates() {
        return gates;
    }

    public static class Auth {
        private String jwksUri = "http://localhost:8081/.well-known/jwks.json";
        private String issuer = "https://api.finmind.app";
        private String audience = "finmind-api";

        public String getJwksUri() {
            return jwksUri;
        }

        public void setJwksUri(String jwksUri) {
            this.jwksUri = jwksUri;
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
    }

    public static class Clients {
        private String expenseBaseUrl = "http://localhost:8083";
        private int connectTimeoutMs = 1500;
        private int readTimeoutMs = 3000;

        public String getExpenseBaseUrl() {
            return expenseBaseUrl;
        }

        public void setExpenseBaseUrl(String expenseBaseUrl) {
            this.expenseBaseUrl = expenseBaseUrl;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }
    }

    public static class Cache {
        private long dashboardTtlSeconds = 120L;
        private long fxTtlSeconds = 300L;

        public long getDashboardTtlSeconds() {
            return dashboardTtlSeconds;
        }

        public void setDashboardTtlSeconds(long dashboardTtlSeconds) {
            this.dashboardTtlSeconds = dashboardTtlSeconds;
        }

        public long getFxTtlSeconds() {
            return fxTtlSeconds;
        }

        public void setFxTtlSeconds(long fxTtlSeconds) {
            this.fxTtlSeconds = fxTtlSeconds;
        }
    }

    public static class Gates {
        private boolean fxProviderEnabled = false;
        private boolean savingsFormulaApproved = false;
        private boolean dataRightsExecutionEnabled = false;

        public boolean isFxProviderEnabled() {
            return fxProviderEnabled;
        }

        public void setFxProviderEnabled(boolean fxProviderEnabled) {
            this.fxProviderEnabled = fxProviderEnabled;
        }

        public boolean isSavingsFormulaApproved() {
            return savingsFormulaApproved;
        }

        public void setSavingsFormulaApproved(boolean savingsFormulaApproved) {
            this.savingsFormulaApproved = savingsFormulaApproved;
        }

        public boolean isDataRightsExecutionEnabled() {
            return dataRightsExecutionEnabled;
        }

        public void setDataRightsExecutionEnabled(boolean dataRightsExecutionEnabled) {
            this.dataRightsExecutionEnabled = dataRightsExecutionEnabled;
        }
    }
}

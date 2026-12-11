package com.finmind.expense.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "finmind")
public class ExpensePolicyProperties {

    private final Auth auth = new Auth();
    private final Expense expense = new Expense();
    private final Gates gates = new Gates();

    public Auth getAuth() {
        return auth;
    }

    public Expense getExpense() {
        return expense;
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

    public static class Expense {
        private String defaultCurrency = "INR";
        private final ImportPolicy importPolicy = new ImportPolicy();

        public String getDefaultCurrency() {
            return defaultCurrency;
        }

        public void setDefaultCurrency(String defaultCurrency) {
            this.defaultCurrency = defaultCurrency;
        }

        public ImportPolicy getImportPolicy() {
            return importPolicy;
        }
    }

    public static class ImportPolicy {
        private long maxFileSizeBytes = 10_485_760L;
        private int maxRows = 10_000;
        private int sampleRowsLimit = 5;

        public long getMaxFileSizeBytes() {
            return maxFileSizeBytes;
        }

        public void setMaxFileSizeBytes(long maxFileSizeBytes) {
            this.maxFileSizeBytes = maxFileSizeBytes;
        }

        public int getMaxRows() {
            return maxRows;
        }

        public void setMaxRows(int maxRows) {
            this.maxRows = maxRows;
        }

        public int getSampleRowsLimit() {
            return sampleRowsLimit;
        }

        public void setSampleRowsLimit(int sampleRowsLimit) {
            this.sampleRowsLimit = sampleRowsLimit;
        }
    }

    public static class Gates {
        private boolean dataRightsExecutionEnabled = false;

        public boolean isDataRightsExecutionEnabled() {
            return dataRightsExecutionEnabled;
        }

        public void setDataRightsExecutionEnabled(boolean dataRightsExecutionEnabled) {
            this.dataRightsExecutionEnabled = dataRightsExecutionEnabled;
        }
    }
}

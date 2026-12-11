package com.finmind.consent.domain;

public enum ConsentEventAction {
    GRANTED,
    SCOPE_RENEWED,
    EXPIRED,
    REVOKED_BY_USER,
    REVOKED_BY_PROVIDER,
    REVOKED_ACCOUNT_DELETION
}

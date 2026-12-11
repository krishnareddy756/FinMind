package com.finmind.identity.domain;

public enum SessionRevocationReason {
    USER_LOGOUT,
    REVOKE_ALL,
    PASSWORD_RESET,
    TOKEN_REUSE_DETECTED,
    ACCOUNT_DELETION
}

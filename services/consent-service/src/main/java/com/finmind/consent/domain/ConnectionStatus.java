package com.finmind.consent.domain;

public enum ConnectionStatus {
    PENDING_AUTH,
    CONNECTED,
    REFRESH_REQUIRED,
    REVOKED,
    ERROR
}

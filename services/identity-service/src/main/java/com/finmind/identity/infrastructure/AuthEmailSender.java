package com.finmind.identity.infrastructure;

import java.time.Instant;

/**
 * Transactional email delivery abstraction (Mailpit in local dev; OQ-15 prod vendor later).
 * Implementations must never log raw verification or reset tokens (A-SEC-10).
 */
public interface AuthEmailSender {

    void sendVerificationEmail(String recipientEmail, String displayName, String rawToken, Instant expiresAt);

    void sendPasswordResetEmail(String recipientEmail, String displayName, String rawToken, Instant expiresAt);
}

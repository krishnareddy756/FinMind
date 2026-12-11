package com.finmind.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
public class UserEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "email", nullable = false, length = 320)
    private String email;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_status", nullable = false, length = 32)
    private AccountStatus accountStatus;

    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "tos_version", length = 32)
    private String tosVersion;

    @Column(name = "tos_accepted_at")
    private Instant tosAcceptedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected UserEntity() {}

    public UserEntity(
            UUID id,
            String normalizedEmail,
            AccountStatus accountStatus,
            String tosVersion,
            Instant tosAcceptedAt,
            Instant now) {
        this.id = id;
        this.email = normalizedEmail;
        this.emailVerified = false;
        this.accountStatus = accountStatus;
        this.failedLoginAttempts = 0;
        this.tosVersion = tosVersion;
        this.tosAcceptedAt = tosAcceptedAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public AccountStatus getAccountStatus() {
        return accountStatus;
    }

    public int getFailedLoginAttempts() {
        return failedLoginAttempts;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public String getTosVersion() {
        return tosVersion;
    }

    public Instant getTosAcceptedAt() {
        return tosAcceptedAt;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void markEmailVerified(Instant now) {
        this.emailVerified = true;
        if (this.accountStatus == AccountStatus.PENDING_VERIFICATION) {
            this.accountStatus = AccountStatus.ACTIVE;
        }
        this.updatedAt = now;
    }

    public void recordFailedLogin(int newAttemptCount, Instant lockUntil, Instant now) {
        this.failedLoginAttempts = newAttemptCount;
        if (lockUntil != null) {
            this.lockedUntil = lockUntil;
            this.accountStatus = AccountStatus.LOCKED;
        }
        this.updatedAt = now;
    }

    public void resetFailedLogins(Instant now) {
        this.failedLoginAttempts = 0;
        this.lockedUntil = null;
        if (this.accountStatus == AccountStatus.LOCKED) {
            this.accountStatus = this.emailVerified ? AccountStatus.ACTIVE : AccountStatus.PENDING_VERIFICATION;
        }
        this.updatedAt = now;
    }
}

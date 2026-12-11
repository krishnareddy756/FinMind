package com.finmind.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "user_profiles")
public class UserProfileEntity {

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "display_name", nullable = false, length = 120)
    private String displayName;

    @Column(name = "locale", nullable = false, length = 16)
    private String locale;

    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "preferred_currency", nullable = false, length = 3, columnDefinition = "CHAR(3)")
    private String preferredCurrency;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserProfileEntity() {}

    public UserProfileEntity(
            UUID userId,
            String displayName,
            String locale,
            String timeZone,
            String preferredCurrency,
            Instant now) {
        this.userId = userId;
        this.displayName = displayName;
        this.locale = locale;
        this.timeZone = timeZone;
        this.preferredCurrency = preferredCurrency;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getLocale() {
        return locale;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public String getPreferredCurrency() {
        return preferredCurrency;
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

    public void updatePreferences(
            String displayName, String locale, String timeZone, String preferredCurrency, Instant now) {
        if (displayName != null) {
            this.displayName = displayName;
        }
        if (locale != null) {
            this.locale = locale;
        }
        if (timeZone != null) {
            this.timeZone = timeZone;
        }
        if (preferredCurrency != null) {
            this.preferredCurrency = preferredCurrency;
        }
        this.updatedAt = now;
    }
}

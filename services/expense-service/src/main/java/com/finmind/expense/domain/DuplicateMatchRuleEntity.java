package com.finmind.expense.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "duplicate_match_rules")
public class DuplicateMatchRuleEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "match_date", nullable = false)
    private boolean matchDate;

    @Column(name = "date_tolerance_days", nullable = false)
    private int dateToleranceDays;

    @Column(name = "match_amount", nullable = false)
    private boolean matchAmount;

    @Column(name = "match_merchant_normalized", nullable = false)
    private boolean matchMerchantNormalized;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DuplicateMatchRuleEntity() {}

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public boolean isMatchDate() {
        return matchDate;
    }

    public int getDateToleranceDays() {
        return dateToleranceDays;
    }

    public boolean isMatchAmount() {
        return matchAmount;
    }

    public boolean isMatchMerchantNormalized() {
        return matchMerchantNormalized;
    }

    public boolean isActive() {
        return active;
    }

    public String describeRule() {
        StringBuilder sb = new StringBuilder("Platform duplicate rule: exact match on ");
        sb.append("currency");
        if (matchDate) {
            sb.append(", date (tolerance ").append(dateToleranceDays).append("d)");
        }
        if (matchAmount) {
            sb.append(", exact amount");
        }
        if (matchMerchantNormalized) {
            sb.append(", normalized merchant");
        }
        sb.append(" (candidates require explicit SKIP_DUPLICATE or KEEP_BOTH resolution).");
        return sb.toString();
    }
}

package com.finmind.spike.isolation.expense;

import com.finmind.spike.isolation.shared.ExpenseContracts.TransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "spike_transactions")
public class ExpenseTransactionEntity {

    @Id
    private String id;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(name = "period_ym", nullable = false, length = 7)
    private String period;

    @Enumerated(EnumType.STRING)
    @Column(name = "tx_type", nullable = false)
    private TransactionType type;

    @Column(name = "category", nullable = false)
    private String category;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "merchant")
    private String merchant;

    protected ExpenseTransactionEntity() {}

    public ExpenseTransactionEntity(String id, String userId, String period, TransactionType type,
                                    String category, BigDecimal amount, String currency, String merchant) {
        this.id = id;
        this.userId = userId;
        this.period = period;
        this.type = type;
        this.category = category;
        this.amount = amount;
        this.currency = currency;
        this.merchant = merchant;
    }

    public String getId() { return id; }
    public String getUserId() { return userId; }
    public String getPeriod() { return period; }
    public TransactionType getType() { return type; }
    public String getCategory() { return category; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getMerchant() { return merchant; }
}

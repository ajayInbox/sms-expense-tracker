package com.finance.mvp.expense;

import com.finance.mvp.expense.ExpenseEnums.ExpenseDirection;
import com.finance.mvp.expense.ExpenseEnums.ExpenseSource;
import com.finance.mvp.expense.ExpenseEnums.ExpenseStatus;
import com.finance.mvp.expense.ExpenseEnums.ParseConfidence;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "expenses")
public class ExpenseEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "sms_fingerprint", length = 64)
    private String smsFingerprint;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ExpenseStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ExpenseSource source;

    @Column(name = "amount_paise", nullable = false)
    private long amountPaise;

    @Column(nullable = false, length = 3)
    private String currency = "INR";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ExpenseDirection direction = ExpenseDirection.DEBIT;

    @Column(nullable = false, length = 160)
    private String merchant;

    @Column(name = "payment_instrument", length = 80)
    private String paymentInstrument;

    @Column(name = "account_last4", length = 4)
    private String accountLast4;

    @Column(name = "category_id", nullable = false, length = 64)
    private String categoryId;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "parser_rule_key", length = 80)
    private String parserRuleKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "parse_confidence", nullable = false, length = 16)
    private ParseConfidence parseConfidence = ParseConfidence.HIGH;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(nullable = false)
    private boolean deleted = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getSmsFingerprint() { return smsFingerprint; }
    public void setSmsFingerprint(String smsFingerprint) { this.smsFingerprint = smsFingerprint; }
    public ExpenseStatus getStatus() { return status; }
    public void setStatus(ExpenseStatus status) { this.status = status; }
    public ExpenseSource getSource() { return source; }
    public void setSource(ExpenseSource source) { this.source = source; }
    public long getAmountPaise() { return amountPaise; }
    public void setAmountPaise(long amountPaise) { this.amountPaise = amountPaise; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public ExpenseDirection getDirection() { return direction; }
    public void setDirection(ExpenseDirection direction) { this.direction = direction; }
    public String getMerchant() { return merchant; }
    public void setMerchant(String merchant) { this.merchant = merchant; }
    public String getPaymentInstrument() { return paymentInstrument; }
    public void setPaymentInstrument(String paymentInstrument) { this.paymentInstrument = paymentInstrument; }
    public String getAccountLast4() { return accountLast4; }
    public void setAccountLast4(String accountLast4) { this.accountLast4 = accountLast4; }
    public String getCategoryId() { return categoryId; }
    public void setCategoryId(String categoryId) { this.categoryId = categoryId; }
    public Instant getOccurredAt() { return occurredAt; }
    public void setOccurredAt(Instant occurredAt) { this.occurredAt = occurredAt; }
    public String getParserRuleKey() { return parserRuleKey; }
    public void setParserRuleKey(String parserRuleKey) { this.parserRuleKey = parserRuleKey; }
    public ParseConfidence getParseConfidence() { return parseConfidence; }
    public void setParseConfidence(ParseConfidence parseConfidence) { this.parseConfidence = parseConfidence; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}

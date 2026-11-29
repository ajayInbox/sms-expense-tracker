package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.RuleSource;
import com.finance.mvp.rules.RuleEnums.RuleTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "parser_rules")
public class ParserRuleEntity {

    @Id
    @Column(name = "rule_key", length = 80)
    private String ruleKey;

    @Column(name = "bank_name", nullable = false, length = 60)
    private String bankName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RuleTier tier;

    @Column(name = "sender_pattern", nullable = false, columnDefinition = "TEXT")
    private String senderPattern;

    @Column(name = "body_pattern", nullable = false, columnDefinition = "TEXT")
    private String bodyPattern;

    @Column(name = "direction_default", nullable = false, length = 10)
    private String directionDefault = "DEBIT";

    @Enumerated(EnumType.STRING)
    @Column(name = "instrument_type", nullable = false, length = 24)
    private InstrumentType instrumentType;

    @Column(nullable = false)
    private int priority = 50;

    @Column(nullable = false)
    private long version;

    @Column(name = "is_active", nullable = false)
    private boolean isActive = true;

    @Column(name = "sample_masked_sms", columnDefinition = "TEXT")
    private String sampleMaskedSms;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_source", nullable = false, length = 16)
    private RuleSource ruleSource = RuleSource.ADMIN;

    @Column(name = "source_report_id")
    private UUID sourceReportId;

    @Column(name = "verify_failure_count", nullable = false)
    private int verifyFailureCount = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public String getRuleKey() { return ruleKey; }
    public void setRuleKey(String ruleKey) { this.ruleKey = ruleKey; }
    public String getBankName() { return bankName; }
    public void setBankName(String bankName) { this.bankName = bankName; }
    public RuleTier getTier() { return tier; }
    public void setTier(RuleTier tier) { this.tier = tier; }
    public String getSenderPattern() { return senderPattern; }
    public void setSenderPattern(String senderPattern) { this.senderPattern = senderPattern; }
    public String getBodyPattern() { return bodyPattern; }
    public void setBodyPattern(String bodyPattern) { this.bodyPattern = bodyPattern; }
    public String getDirectionDefault() { return directionDefault; }
    public void setDirectionDefault(String directionDefault) { this.directionDefault = directionDefault; }
    public InstrumentType getInstrumentType() { return instrumentType; }
    public void setInstrumentType(InstrumentType instrumentType) { this.instrumentType = instrumentType; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
    public boolean isActive() { return isActive; }
    public void setActive(boolean active) { isActive = active; }
    public String getSampleMaskedSms() { return sampleMaskedSms; }
    public void setSampleMaskedSms(String sampleMaskedSms) { this.sampleMaskedSms = sampleMaskedSms; }
    public RuleSource getRuleSource() { return ruleSource; }
    public void setRuleSource(RuleSource ruleSource) { this.ruleSource = ruleSource; }
    public UUID getSourceReportId() { return sourceReportId; }
    public void setSourceReportId(UUID sourceReportId) { this.sourceReportId = sourceReportId; }
    public int getVerifyFailureCount() { return verifyFailureCount; }
    public void setVerifyFailureCount(int verifyFailureCount) { this.verifyFailureCount = verifyFailureCount; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}

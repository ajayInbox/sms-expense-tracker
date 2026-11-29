package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleDtos.AiCandidatePreview;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "unparsed_sms_reports")
public class UnparsedSmsReportEntity {

    @Id
    private UUID id;

    @Column(name = "template_hash", nullable = false, unique = true, length = 64)
    private String templateHash;

    @Column(name = "sender_header", nullable = false, length = 64)
    private String senderHeader;

    @Column(name = "masked_body", nullable = false, columnDefinition = "TEXT")
    private String maskedBody;

    @Column(name = "failure_reason", nullable = false, length = 64)
    private String failureReason;

    @Column(name = "client_rules_version", nullable = false)
    private long clientRulesVersion;

    @Column(name = "occurrence_count", nullable = false)
    private int occurrenceCount = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ReportStatus status = ReportStatus.OPEN;

    @Column(name = "resolved_rule_key", length = 80)
    private String resolvedRuleKey;

    @Column(name = "first_reported_by")
    private UUID firstReportedBy;

    @Column(name = "first_reported_at", nullable = false)
    private Instant firstReportedAt;

    @Column(name = "last_reported_at", nullable = false)
    private Instant lastReportedAt;

    @Column(name = "ai_attempts", nullable = false)
    private int aiAttempts = 0;

    @Column(name = "ai_last_error", columnDefinition = "TEXT")
    private String aiLastError;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "ai_candidate_json", columnDefinition = "jsonb")
    private AiCandidatePreview aiCandidateJson;

    @Column(name = "client_verify_failures", nullable = false)
    private int clientVerifyFailures = 0;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getTemplateHash() { return templateHash; }
    public void setTemplateHash(String templateHash) { this.templateHash = templateHash; }
    public String getSenderHeader() { return senderHeader; }
    public void setSenderHeader(String senderHeader) { this.senderHeader = senderHeader; }
    public String getMaskedBody() { return maskedBody; }
    public void setMaskedBody(String maskedBody) { this.maskedBody = maskedBody; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    public long getClientRulesVersion() { return clientRulesVersion; }
    public void setClientRulesVersion(long clientRulesVersion) { this.clientRulesVersion = clientRulesVersion; }
    public int getOccurrenceCount() { return occurrenceCount; }
    public void setOccurrenceCount(int occurrenceCount) { this.occurrenceCount = occurrenceCount; }
    public ReportStatus getStatus() { return status; }
    public void setStatus(ReportStatus status) { this.status = status; }
    public String getResolvedRuleKey() { return resolvedRuleKey; }
    public void setResolvedRuleKey(String resolvedRuleKey) { this.resolvedRuleKey = resolvedRuleKey; }
    public UUID getFirstReportedBy() { return firstReportedBy; }
    public void setFirstReportedBy(UUID firstReportedBy) { this.firstReportedBy = firstReportedBy; }
    public Instant getFirstReportedAt() { return firstReportedAt; }
    public void setFirstReportedAt(Instant firstReportedAt) { this.firstReportedAt = firstReportedAt; }
    public Instant getLastReportedAt() { return lastReportedAt; }
    public void setLastReportedAt(Instant lastReportedAt) { this.lastReportedAt = lastReportedAt; }
    public int getAiAttempts() { return aiAttempts; }
    public void setAiAttempts(int aiAttempts) { this.aiAttempts = aiAttempts; }
    public String getAiLastError() { return aiLastError; }
    public void setAiLastError(String aiLastError) { this.aiLastError = aiLastError; }
    public AiCandidatePreview getAiCandidateJson() { return aiCandidateJson; }
    public void setAiCandidateJson(AiCandidatePreview aiCandidateJson) { this.aiCandidateJson = aiCandidateJson; }
    public int getClientVerifyFailures() { return clientVerifyFailures; }
    public void setClientVerifyFailures(int clientVerifyFailures) { this.clientVerifyFailures = clientVerifyFailures; }
}

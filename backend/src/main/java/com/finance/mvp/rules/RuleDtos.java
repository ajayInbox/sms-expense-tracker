package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import com.finance.mvp.rules.RuleEnums.RuleSource;
import com.finance.mvp.rules.RuleEnums.RuleTier;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class RuleDtos {

    private RuleDtos() {
    }

    public record ParserRuleDto(
        String ruleKey,
        String bankName,
        RuleTier tier,
        String senderPattern,
        String bodyPattern,
        String directionDefault,
        InstrumentType instrumentType,
        int priority,
        long version,
        boolean isActive,
        RuleSource ruleSource,
        UUID sourceReportId
    ) {
        public static ParserRuleDto from(ParserRuleEntity entity) {
            return new ParserRuleDto(
                entity.getRuleKey(),
                entity.getBankName(),
                entity.getTier(),
                entity.getSenderPattern(),
                entity.getBodyPattern(),
                entity.getDirectionDefault(),
                entity.getInstrumentType(),
                entity.getPriority(),
                entity.getVersion(),
                entity.isActive(),
                entity.getRuleSource(),
                entity.getSourceReportId()
            );
        }
    }

    public record RulesSyncResponse(
        long latestVersion,
        List<ParserRuleDto> rules
    ) {
    }

    public record SubmitUnparsedReportRequest(
        @NotBlank @Size(max = 64) String senderHeader,
        @NotBlank @Size(max = 600) String maskedBody,
        @NotBlank @Size(max = 64) String failureReason,
        long clientRulesVersion
    ) {
    }

    public record SubmitUnparsedReportResponse(
        UUID reportId,
        ReportStatus status,
        int occurrenceCount
    ) {
    }

    public record VerifyFailedRequest(
        @Size(max = 80) String ruleKey,
        long clientRulesVersion,
        @NotBlank @Size(max = 64) String failureReason
    ) {
    }

    public record VerifyFailedResponse(
        UUID reportId,
        ReportStatus status,
        int clientVerifyFailures,
        String deactivatedRuleKey
    ) {
    }

    public record AiCandidatePreview(
        String ruleKey,
        String bankName,
        RuleTier tier,
        String senderPattern,
        String bodyPattern,
        String directionDefault,
        InstrumentType instrumentType,
        int priority,
        String rationale,
        boolean validRe2,
        boolean sampleMatched,
        boolean syntheticVariantsPassed,
        String extractedAmount,
        String extractedMerchant,
        String extractedLast4,
        int negativeMatchCount,
        int positiveRegressionCount,
        String validationError
    ) {
    }

    public record UnparsedReportDto(
        UUID id,
        String templateHash,
        String senderHeader,
        String maskedBody,
        String failureReason,
        long clientRulesVersion,
        int occurrenceCount,
        ReportStatus status,
        String resolvedRuleKey,
        Instant firstReportedAt,
        Instant lastReportedAt,
        int aiAttempts,
        String aiLastError,
        AiCandidatePreview aiCandidate,
        int clientVerifyFailures
    ) {
        public static UnparsedReportDto from(UnparsedSmsReportEntity entity) {
            return new UnparsedReportDto(
                entity.getId(),
                entity.getTemplateHash(),
                entity.getSenderHeader(),
                entity.getMaskedBody(),
                entity.getFailureReason(),
                entity.getClientRulesVersion(),
                entity.getOccurrenceCount(),
                entity.getStatus(),
                entity.getResolvedRuleKey(),
                entity.getFirstReportedAt(),
                entity.getLastReportedAt(),
                entity.getAiAttempts(),
                entity.getAiLastError(),
                entity.getAiCandidateJson(),
                entity.getClientVerifyFailures()
            );
        }
    }

    public record TestRuleRequest(
        String senderHeader,
        @NotBlank String senderPattern,
        @NotBlank String bodyPattern,
        @NotBlank String sampleMaskedSms
    ) {
    }

    public record TestRuleResponse(
        boolean validRe2,
        boolean sampleMatched,
        String extractedAmount,
        String extractedMerchant,
        String extractedLast4,
        int negativeMatchCount,
        List<String> matchedNegativeSamples
    ) {
    }

    public record AdminUpsertRuleRequest(
        @NotBlank @Size(max = 80) String ruleKey,
        @NotBlank @Size(max = 60) String bankName,
        @NotNull RuleTier tier,
        @NotBlank String senderPattern,
        @NotBlank String bodyPattern,
        @Pattern(regexp = "^(?i)(DEBIT|CREDIT)$", message = "must be DEBIT or CREDIT") String directionDefault,
        @NotNull InstrumentType instrumentType,
        Integer priority,
        Boolean isActive,
        String sampleSender,
        String sampleMaskedSms,
        UUID resolveReportId
    ) {
    }

    public record UpdateReportStatusRequest(
        @NotNull ReportStatus status
    ) {
    }
}

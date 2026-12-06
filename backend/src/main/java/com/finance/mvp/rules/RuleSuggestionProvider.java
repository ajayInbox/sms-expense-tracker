package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.RuleTier;

import java.util.List;
import java.util.Optional;

public interface RuleSuggestionProvider {

    Optional<CandidateRuleDto> suggestRule(RuleSuggestionContext context);

    record RuleSuggestionContext(
        String senderHeader,
        String maskedBody,
        String failureReason,
        List<ExistingRuleSummary> existingRules,
        String previousCandidateError
    ) {
        public RuleSuggestionContext(
            String senderHeader,
            String maskedBody,
            String failureReason,
            List<ExistingRuleSummary> existingRules
        ) {
            this(senderHeader, maskedBody, failureReason, existingRules, null);
        }

        public RuleSuggestionContext withPreviousCandidateError(String error) {
            return new RuleSuggestionContext(senderHeader, maskedBody, failureReason, existingRules, error);
        }
    }

    record ExistingRuleSummary(
        String ruleKey,
        String bankName,
        RuleTier tier,
        String senderPattern,
        String bodyPattern,
        InstrumentType instrumentType,
        int priority
    ) {
    }

    record CandidateRuleDto(
        String ruleKey,
        String bankName,
        RuleTier tier,
        String senderPattern,
        String bodyPattern,
        String directionDefault,
        InstrumentType instrumentType,
        Integer priority,
        String rationale
    ) {
    }

    class InvalidAiCandidateException extends IllegalStateException {
        public InvalidAiCandidateException(String message) {
            super(message);
        }

        public InvalidAiCandidateException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

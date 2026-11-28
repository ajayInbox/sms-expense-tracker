package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.RuleTier;

import java.util.Optional;

public interface RuleSuggestionProvider {

    Optional<CandidateRuleDto> suggestRule(String senderHeader, String maskedBody);

    record CandidateRuleDto(
        String ruleKey,
        String bankName,
        RuleTier tier,
        String senderPattern,
        String bodyPattern,
        InstrumentType instrumentType
    ) {
    }
}

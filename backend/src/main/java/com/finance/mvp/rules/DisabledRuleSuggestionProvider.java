package com.finance.mvp.rules;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "false", matchIfMissing = true)
public class DisabledRuleSuggestionProvider implements RuleSuggestionProvider {

    @Override
    public Optional<CandidateRuleDto> suggestRule(String senderHeader, String maskedBody) {
        return Optional.empty();
    }
}

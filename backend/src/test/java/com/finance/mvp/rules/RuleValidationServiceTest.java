package com.finance.mvp.rules;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.RuleTier;
import com.finance.mvp.rules.RuleSuggestionProvider.CandidateRuleDto;
import com.finance.mvp.rules.RuleValidationService.AutoPublishValidationResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RuleValidationServiceTest {

    private RuleValidationService validationService;

    @BeforeEach
    void setUp() throws IOException {
        validationService = new RuleValidationService(new ObjectMapper());
        validationService.loadCorpora();
    }

    @Test
    void buildSyntheticVariantsUnmasksPlaceholders() {
        String masked = "Sent Rs.8,888.88 from Kotak Bank A/c XX0000 to merchant@upi on 11-Jan-25 Ref 999999999999";
        List<String> variants = validationService.buildSyntheticVariants(masked);

        assertThat(variants).hasSize(3);
        assertThat(variants.get(0))
            .contains("Rs.1,499.50")
            .contains("XX4821")
            .contains("swiggy.pay-1@okicici")
            .contains("29-Nov-26")
            .contains("431298765432");
        assertThat(variants.get(1))
            .contains("Rs.250")
            .contains("XX9012")
            .contains("zomato@hdfcbank")
            .contains("04-Mar-26");
    }

    @Test
    void rejectsOverfittedAiRegexHardcodingMaskedLiterals() {
        String masked = "Sent Rs.8,888.88 from Kotak Bank A/c XX0000 to merchant@upi on 11-Jan-25 Ref 999999999999";
        CandidateRuleDto overfitted = new CandidateRuleDto(
            "kotak_overfit",
            "KOTAK",
            RuleTier.UPI,
            "(?i).*KOTAK.*",
            "(?i)sent\\s+rs\\.(?P<amount>8,888\\.88)\\s+from\\s+kotak\\s+bank\\s+a/c\\s+xx0000\\s+to\\s+(?P<merchant>merchant@upi)",
            "DEBIT",
            InstrumentType.UPI,
            40,
            "Overfitted"
        );

        AutoPublishValidationResult res = validationService.validateForAutoPublish(overfitted, "JD-KOTAKB-S", masked, List.of());
        assertThat(res.valid()).isFalse();
        assertThat(res.errorMessage()).contains("Overfitting detected");
        assertThat(res.preview().syntheticVariantsPassed()).isFalse();
    }

    @Test
    void rejectsBroadSenderPatternAndGenericTier() {
        String masked = "Rs.888.88 debited from Kotak A/c XX0000 to merchant@upi on 11-01-25";
        String bodyPattern = "(?i)(?:rs\\.?|inr)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+debited\\s+from\\s+kotak\\s+a/c\\s+(?:x+|\\*+)(?P<last4>\\d{4})\\s+to\\s+(?P<merchant>[a-z0-9._@-]+)";

        CandidateRuleDto genericRule = new CandidateRuleDto(
            "kotak_gen", "KOTAK", RuleTier.GENERIC, "(?i).*KOTAK.*", bodyPattern, "DEBIT", InstrumentType.UPI, 40, "Generic"
        );
        AutoPublishValidationResult genericRes = validationService.validateForAutoPublish(genericRule, "JD-KOTAKB-S", masked, List.of());
        assertThat(genericRes.valid()).isFalse();
        assertThat(genericRes.errorMessage()).contains("GENERIC");

        CandidateRuleDto wildcardSender = new CandidateRuleDto(
            "kotak_wild", "KOTAK", RuleTier.UPI, ".*", bodyPattern, "DEBIT", InstrumentType.UPI, 40, "Wildcard"
        );
        AutoPublishValidationResult wildcardRes = validationService.validateForAutoPublish(wildcardSender, "JD-KOTAKB-S", masked, List.of());
        assertThat(wildcardRes.valid()).isFalse();
        assertThat(wildcardRes.errorMessage()).contains("overly broad");
    }

    @Test
    void rejectsNegativeCorpusMatchAndPositiveCorpusRegression() {
        String masked = "Rs.888.88 debited from A/c XX0000 at Swiggy on 11-01-25";
        // Matches negative corpus ("Rs.450.00 on HDFC Bank Card XX4821 failed..."? No, let's match OTP/failed via loose pattern)
        CandidateRuleDto looseNegMatch = new CandidateRuleDto(
            "hdfc_loose",
            "HDFC",
            RuleTier.BANK_TEMPLATE,
            "(?i).*HDFC.*",
            "(?i)(?:rs\\.?|inr)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?).*?(?:on|at)\\s+(?P<merchant>[a-z0-9._-]+)",
            "DEBIT",
            InstrumentType.BANK_ACCOUNT,
            40,
            "Too loose"
        );
        AutoPublishValidationResult negRes = validationService.validateForAutoPublish(looseNegMatch, "AD-HDFCBK", masked, List.of());
        assertThat(negRes.valid()).isFalse();
        assertThat(negRes.preview().negativeMatchCount()).isGreaterThan(0);

        // Steals HDFC UPI positive sample with wrong merchant extraction when baseline rules are present
        ParserRuleEntity hdfcBaseline = new ParserRuleEntity();
        hdfcBaseline.setRuleKey("hdfc_upi_debit_v1");
        hdfcBaseline.setBankName("HDFC");
        hdfcBaseline.setTier(RuleTier.UPI);
        hdfcBaseline.setSenderPattern("(?i).*HDFC.*");
        hdfcBaseline.setBodyPattern("(?i)(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+debited\\s+from\\s+a/c\\s+(?:x+|\\*+)(?P<last4>\\d{4}).*?(?:to\\s+vpa|to)\\s+(?P<merchant>[a-z0-9._@-]+(?:\\s+[a-z0-9._&-]+){0,3})");
        hdfcBaseline.setPriority(10);
        hdfcBaseline.setActive(true);

        String hdfcSample = "Rs.888.88 debited from A/c XX0000 on 11-01-25 to VPA merchant@upi";
        CandidateRuleDto stealsHdfc = new CandidateRuleDto(
            "steal_hdfc",
            "HDFC",
            RuleTier.UPI,
            "(?i).*HDFC.*",
            "(?i)(?:rs\\.?|inr)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+debited\\s+from\\s+a/c\\s+(?:x+|\\*+)(?P<last4>\\d{4})\\s+on\\s+(?P<merchant>[0-9]{2}-[0-9]{2}-[0-9]{2})",
            "DEBIT",
            InstrumentType.UPI,
            5,
            "Captures date as merchant"
        );
        // Priority is forced to 40, so let's test regression against a baseline rule at priority 50
        hdfcBaseline.setPriority(50);
        AutoPublishValidationResult posRes = validationService.validateForAutoPublish(stealsHdfc, "JD-HDFCBK-S", hdfcSample, List.of(hdfcBaseline));
        assertThat(posRes.valid()).isFalse();
        assertThat(posRes.preview().positiveRegressionCount()).isGreaterThan(0);
    }

    @Test
    void acceptsValidSpecificAiRule() {
        String masked = "Money transferred Rs.888.88 from Kotak A/c XX0000 to merchant@upi Ref 999999999999";
        String bodyPattern = "(?i)money\\s+transferred\\s+(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+from\\s+kotak\\s+a/c\\s+(?:x+|\\*+)(?P<last4>\\d{4})\\s+to\\s+(?P<merchant>[a-z0-9._@-]+)";
        CandidateRuleDto validRule = new CandidateRuleDto(
            "kotak_upi_transfer_v1",
            "KOTAK",
            RuleTier.UPI,
            "(?i).*KOTAK.*",
            bodyPattern,
            "DEBIT",
            InstrumentType.UPI,
            10,
            "Kotak transfer rule"
        );

        AutoPublishValidationResult res = validationService.validateForAutoPublish(validRule, "JD-KOTAKB-S", masked, List.of());
        assertThat(res.valid()).isTrue();
        assertThat(res.preview().ruleKey()).isEqualTo("ai_kotak_upi_transfer_v1");
        assertThat(res.preview().priority()).isEqualTo(RuleValidationService.AI_RULE_DEFAULT_PRIORITY);
        assertThat(res.preview().syntheticVariantsPassed()).isTrue();
        assertThat(res.preview().negativeMatchCount()).isZero();
        assertThat(res.preview().positiveRegressionCount()).isZero();
    }
}

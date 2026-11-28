package com.finance.mvp.rules;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.re2j.Matcher;
import com.google.re2j.Pattern;
import com.google.re2j.PatternSyntaxException;
import com.finance.mvp.common.ApiException;
import com.finance.mvp.rules.RuleDtos.TestRuleRequest;
import com.finance.mvp.rules.RuleDtos.TestRuleResponse;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Service
public class RuleValidationService {

    private final ObjectMapper objectMapper;
    private List<NegativeSample> negativeCorpus = List.of();

    public RuleValidationService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void loadNegativeCorpus() throws IOException {
        ClassPathResource resource = new ClassPathResource("negative_sms_corpus.json");
        try (InputStream is = resource.getInputStream()) {
            this.negativeCorpus = objectMapper.readValue(is, new TypeReference<>() {});
        }
    }

    public TestRuleResponse dryRun(TestRuleRequest request) {
        Pattern senderPattern = compileRe2("senderPattern", request.senderPattern());
        Pattern bodyPattern = compileBodyPatternWithAmountGroup(request.bodyPattern());

        boolean senderMatches = request.senderHeader() == null || request.senderHeader().isBlank()
            || senderPattern.matcher(request.senderHeader()).find();

        Matcher bodyMatcher = bodyPattern.matcher(request.sampleMaskedSms());
        boolean bodyMatches = bodyMatcher.find();

        String amount = bodyMatches ? safeGroup(bodyMatcher, "amount") : null;
        String merchant = bodyMatches ? safeGroup(bodyMatcher, "merchant") : null;
        String last4 = bodyMatches ? safeGroup(bodyMatcher, "last4") : null;

        List<String> matchedNegatives = findNegativeMatches(senderPattern, bodyPattern);
        return new TestRuleResponse(
            true,
            senderMatches && bodyMatches && isPositiveAmount(amount),
            amount,
            merchant,
            last4,
            matchedNegatives.size(),
            matchedNegatives
        );
    }

    public void validateForPublish(
        String senderPatternStr,
        String bodyPatternStr,
        String sampleSender,
        String sampleMaskedSms,
        boolean isActive
    ) {
        Pattern senderPattern = compileRe2("senderPattern", senderPatternStr);
        Pattern bodyPattern = compileBodyPatternWithAmountGroup(bodyPatternStr);

        if (!isActive) {
            return;
        }

        if (sampleMaskedSms == null || sampleMaskedSms.isBlank()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "SAMPLE_MASKED_SMS_REQUIRED",
                "sampleMaskedSms is required when publishing an active rule"
            );
        }

        if (sampleSender != null && !sampleSender.isBlank() && !senderPattern.matcher(sampleSender).find()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "SAMPLE_SENDER_MISMATCH",
                "senderPattern did not match sampleSender: " + sampleSender
            );
        }

        Matcher matcher = bodyPattern.matcher(sampleMaskedSms);
        if (!matcher.find()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "SAMPLE_BODY_MISMATCH",
                "bodyPattern did not match sampleMaskedSms"
            );
        }

        String rawAmount = safeGroup(matcher, "amount");
        if (!isPositiveAmount(rawAmount)) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "SAMPLE_AMOUNT_INVALID",
                "Extracted amount group did not parse to a positive number"
            );
        }

        List<String> negativeMatches = findNegativeMatches(senderPattern, bodyPattern);
        if (!negativeMatches.isEmpty()) {
            throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "NEGATIVE_CORPUS_MATCH",
                "Rule matched " + negativeMatches.size() + " negative regression sample(s), e.g.: " + negativeMatches.get(0)
            );
        }
    }

    public List<NegativeSample> getNegativeCorpus() {
        return negativeCorpus;
    }

    private List<String> findNegativeMatches(Pattern senderPattern, Pattern bodyPattern) {
        List<String> matched = new ArrayList<>();
        for (NegativeSample sample : negativeCorpus) {
            if (senderPattern.matcher(sample.sender()).find() && bodyPattern.matcher(sample.body()).find()) {
                matched.add(sample.sender() + ": " + sample.body());
            }
        }
        return matched;
    }

    private Pattern compileRe2(String fieldName, String pattern) {
        try {
            return Pattern.compile(pattern);
        } catch (PatternSyntaxException ex) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_REGEX_PATTERN",
                fieldName + " is not valid RE2 syntax: " + ex.getDescription()
            );
        }
    }

    private Pattern compileBodyPatternWithAmountGroup(String bodyPattern) {
        if (!bodyPattern.contains("(?P<amount>")) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_REGEX_PATTERN",
                "bodyPattern must contain named capture group (?P<amount>...)"
            );
        }
        return compileRe2("bodyPattern", bodyPattern);
    }

    private String safeGroup(Matcher matcher, String groupName) {
        try {
            return matcher.group(groupName);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private boolean isPositiveAmount(String rawAmount) {
        if (rawAmount == null || rawAmount.isBlank()) {
            return false;
        }
        try {
            String cleaned = rawAmount.replace(",", "").trim();
            BigDecimal value = new BigDecimal(cleaned);
            return value.compareTo(BigDecimal.ZERO) > 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    public record NegativeSample(String sender, String body) {
    }
}

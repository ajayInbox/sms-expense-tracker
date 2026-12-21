package com.finance.mvp.rules;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.mvp.common.ApiException;
import com.finance.mvp.rules.RuleDtos.AiCandidatePreview;
import com.finance.mvp.rules.RuleDtos.TestRuleRequest;
import com.finance.mvp.rules.RuleDtos.TestRuleResponse;
import com.finance.mvp.rules.RuleEnums.RuleTier;
import com.finance.mvp.rules.RuleSuggestionProvider.CandidateRuleDto;
import com.google.re2j.Matcher;
import com.google.re2j.Pattern;
import com.google.re2j.PatternSyntaxException;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class RuleValidationService {

    public static final int AI_RULE_DEFAULT_PRIORITY = 40;
    private static final int MAX_DISTINCT_AI_SENDER_MATCHES = 3;
    private static final long MAX_AMOUNT_PAISE = 10_000_000_00L;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private static final java.util.regex.Pattern MASKED_AMOUNT_REGEX =
        java.util.regex.Pattern.compile("(?<![0-9,])(?:8+(?:,8+)+(?:\\.[80]{1,2})?|8{2,}(?:\\.[80]{1,2})?|8\\.[80]{1,2})(?![0-9])");
    private static final java.util.regex.Pattern SINGLE_DIGIT_MASKED_AMOUNT_REGEX =
        java.util.regex.Pattern.compile("(?i)((?:rs\\.?|inr|₹)[\\s:-]*)8(?![0-9.,])");
    private static final java.util.regex.Pattern MASKED_LAST4_REGEX =
        java.util.regex.Pattern.compile("(?i)\\b((?:x{1,4}|\\*{1,4}|ending(?:\\s+with)?\\s+|card(?:\\s+no\\.?)?\\s+|a/c(?:\\s+no\\.?)?\\s+|ac(?:\\s+no\\.?)?\\s+|acct(?:\\s+no\\.?)?\\s+)?)0000\\b");
    private static final java.util.regex.Pattern MASKED_REF_REGEX =
        java.util.regex.Pattern.compile("(?<![0-9])9{7,}(?![0-9])");

    private static final Set<String> MERCHANT_STOPWORDS = Set.of(
        "on", "ref", "utr", "via", "avl", "bal", "info", "to", "at", "for", "from", "upi", "by", "date"
    );
    private static final java.util.regex.Pattern MERCHANT_DATE_TAIL = java.util.regex.Pattern.compile(
        "\\s+(?:on\\s+)?(?:\\d{1,2}[-/]\\w{2,4}(?:[-/]\\d{2,4})?|\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|\\d{1,2})\\s*$",
        java.util.regex.Pattern.CASE_INSENSITIVE
    );
    private static final java.util.regex.Pattern MERCHANT_REF_TAIL = java.util.regex.Pattern.compile(
        "\\s+(?:upi|ref|utr|avl|bal)\\b.*$",
        java.util.regex.Pattern.CASE_INSENSITIVE
    );
    private static final java.util.regex.Pattern MERCHANT_PUNCT_EDGES = java.util.regex.Pattern.compile(
        "^[\\s.,;:\\-_/|*()]+|[\\s.,;:\\-_/|*()]+$"
    );
    private static final java.util.regex.Pattern MERCHANT_VPA_REGEX = java.util.regex.Pattern.compile(
        "\\b[a-zA-Z0-9._-]+@[a-zA-Z0-9.-]+\\b"
    );

    private final ObjectMapper objectMapper;
    private List<NegativeSample> negativeCorpus = List.of();
    private List<PositiveSample> positiveCorpus = List.of();

    public RuleValidationService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void loadCorpora() throws IOException {
        ClassPathResource negResource = new ClassPathResource("negative_sms_corpus.json");
        try (InputStream is = negResource.getInputStream()) {
            this.negativeCorpus = objectMapper.readValue(is, new TypeReference<>() {});
        }
        ClassPathResource posResource = new ClassPathResource("positive_sms_corpus.json");
        try (InputStream is = posResource.getInputStream()) {
            this.positiveCorpus = objectMapper.readValue(is, new TypeReference<>() {});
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

    public AutoPublishValidationResult validateForAutoPublish(
        CandidateRuleDto candidate,
        String sampleSender,
        String sampleMaskedSms,
        List<ParserRuleEntity> existingActiveRules
    ) {
        String normalizedRuleKey = normalizeAiRuleKey(candidate.ruleKey());
        String directionDefault = (candidate.directionDefault() != null && !candidate.directionDefault().isBlank())
            ? candidate.directionDefault().trim().toUpperCase(Locale.ROOT)
            : "DEBIT";
        if (!"DEBIT".equals(directionDefault) && !"CREDIT".equals(directionDefault)) {
            return invalidResult(candidate, normalizedRuleKey, "DEBIT", false, false, false,
                null, null, null, 0, 0,
                "directionDefault must be 'DEBIT' or 'CREDIT', got: " + directionDefault);
        }
        RuleTier tier = candidate.tier();

        if (candidate.senderPattern() == null || candidate.senderPattern().isBlank()
            || candidate.bodyPattern() == null || candidate.bodyPattern().isBlank()) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, false, false, false,
                null, null, null, 0, 0, "senderPattern and bodyPattern must not be blank");
        }

        Pattern senderPattern;
        Pattern bodyPattern;
        try {
            senderPattern = compileRe2("senderPattern", candidate.senderPattern());
            bodyPattern = compileBodyPatternWithAmountGroup(candidate.bodyPattern());
        } catch (ApiException ex) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, false, false, false,
                null, null, null, 0, 0, ex.getMessage());
        }

        Matcher sampleMatcher = bodyPattern.matcher(sampleMaskedSms);
        boolean sampleBodyMatches = sampleMatcher.find();
        String extractedAmount = sampleBodyMatches ? safeGroup(sampleMatcher, "amount") : null;
        String extractedMerchant = sampleBodyMatches ? safeGroup(sampleMatcher, "merchant") : null;
        String extractedLast4 = sampleBodyMatches ? safeGroup(sampleMatcher, "last4") : null;
        boolean senderMatched = sampleSender == null || sampleSender.isBlank()
            || senderPattern.matcher(sampleSender).find();
        boolean sampleMatched = senderMatched && sampleBodyMatches && isPositiveAmount(extractedAmount);

        List<String> negativeMatches = findNegativeMatches(senderPattern, bodyPattern);

        if (tier == null || tier == RuleTier.GENERIC) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, sampleMatched, false,
                extractedAmount, extractedMerchant, extractedLast4, negativeMatches.size(), 0,
                "AI rules cannot use GENERIC tier");
        }

        String broadSenderError = checkSenderPatternSpecificity(candidate.senderPattern(), senderPattern);
        if (broadSenderError != null) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, sampleMatched, false,
                extractedAmount, extractedMerchant, extractedLast4, negativeMatches.size(), 0,
                broadSenderError);
        }

        if (!senderMatched) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, false, false,
                extractedAmount, extractedMerchant, extractedLast4, negativeMatches.size(), 0,
                "senderPattern did not match sampleSender: " + sampleSender);
        }

        if (!candidate.bodyPattern().contains("(?P<merchant>")) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, sampleMatched, false,
                extractedAmount, extractedMerchant, extractedLast4, negativeMatches.size(), 0,
                "bodyPattern must contain named capture group (?P<merchant>...)");
        }

        if (!sampleBodyMatches || !isPositiveAmount(extractedAmount)) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, false, false,
                extractedAmount, extractedMerchant, extractedLast4, negativeMatches.size(), 0,
                "bodyPattern did not match sampleMaskedSms with a valid positive amount");
        }

        String normalizedSampleMerchant = normalizeMerchant(extractedMerchant);
        if ("Unknown Merchant".equals(normalizedSampleMerchant)) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, sampleMatched, false,
                extractedAmount, extractedMerchant, extractedLast4, negativeMatches.size(), 0,
                "Extracted merchant collapsed to 'Unknown Merchant' on sampleMaskedSms");
        }

        String syntheticError = checkSyntheticVariants(bodyPattern, sampleMaskedSms);
        boolean syntheticPassed = syntheticError == null;
        if (!syntheticPassed) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, sampleMatched, false,
                extractedAmount, extractedMerchant, extractedLast4, negativeMatches.size(), 0,
                syntheticError);
        }

        if (!negativeMatches.isEmpty()) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, sampleMatched, true,
                extractedAmount, extractedMerchant, extractedLast4, negativeMatches.size(), 0,
                "Rule matched " + negativeMatches.size() + " negative regression sample(s), e.g.: " + negativeMatches.get(0));
        }

        List<String> positiveRegressions = findPositiveRegressions(
            normalizedRuleKey,
            tier,
            senderPattern,
            bodyPattern,
            existingActiveRules
        );
        if (!positiveRegressions.isEmpty()) {
            return invalidResult(candidate, normalizedRuleKey, directionDefault, true, sampleMatched, true,
                extractedAmount, extractedMerchant, extractedLast4, 0, positiveRegressions.size(),
                "Rule regressed " + positiveRegressions.size() + " positive corpus sample(s): " + positiveRegressions.get(0));
        }

        AiCandidatePreview preview = new AiCandidatePreview(
            normalizedRuleKey,
            candidate.bankName(),
            tier,
            candidate.senderPattern(),
            candidate.bodyPattern(),
            directionDefault,
            candidate.instrumentType(),
            AI_RULE_DEFAULT_PRIORITY,
            candidate.rationale(),
            true,
            true,
            true,
            extractedAmount,
            extractedMerchant,
            extractedLast4,
            0,
            0,
            null
        );
        return new AutoPublishValidationResult(true, preview, null);
    }

    public List<String> buildSyntheticVariants(String maskedBody) {
        List<String> variants = new ArrayList<>(3);
        List<VariantTokens> tokenSets = List.of(
            new VariantTokens("1,499.50", "4821", "431298765432", "swiggy.pay-1@okicici", "29-Nov-2026", "29-Nov-26", "29/11/2026", "29-11-2026", "29/11/26", "29-11-26"),
            new VariantTokens("250", "9012", "784512369012", "zomato@hdfcbank", "04-Mar-2026", "04-Mar-26", "04/03/2026", "04-03-2026", "04/03/26", "04-03-26"),
            new VariantTokens("12,340.75", "7354", "112233445566", "chai_stall@paytm", "18-Aug-2026", "18-Aug-26", "18/08/2026", "18-08-2026", "18/08/26", "18-08-26")
        );

        for (VariantTokens tokens : tokenSets) {
            String variant = maskedBody;
            variant = MASKED_AMOUNT_REGEX.matcher(variant).replaceAll(java.util.regex.Matcher.quoteReplacement(tokens.amount()));
            variant = SINGLE_DIGIT_MASKED_AMOUNT_REGEX.matcher(variant).replaceAll("$1" + java.util.regex.Matcher.quoteReplacement(tokens.amount()));
            variant = MASKED_LAST4_REGEX.matcher(variant).replaceAll("$1" + tokens.last4());
            variant = MASKED_REF_REGEX.matcher(variant).replaceAll(tokens.ref());
            variant = variant.replace("merchant@upi", tokens.vpa());
            variant = variant.replace("11-Jan-2025", tokens.dateMmmYyyy());
            variant = variant.replace("11-Jan-25", tokens.dateMmmYy());
            variant = variant.replace("11/01/2025", tokens.dateSlashYyyy());
            variant = variant.replace("11-01-2025", tokens.dateDashYyyy());
            variant = variant.replace("11/01/25", tokens.dateSlashYy());
            variant = variant.replace("11-01-25", tokens.dateDashYy());
            variants.add(variant);
        }
        return variants;
    }

    public static String normalizeAiRuleKey(String rawKey) {
        String base = (rawKey == null ? "rule" : rawKey.trim().toLowerCase(Locale.ROOT))
            .replaceAll("[^a-z0-9_]+", "_")
            .replaceAll("^_+|_+$", "");
        if (base.isEmpty()) {
            base = "rule";
        }
        if (!base.startsWith("ai_")) {
            base = "ai_" + base;
        }
        return base.length() > 80 ? base.substring(0, 80) : base;
    }

    public List<NegativeSample> getNegativeCorpus() {
        return negativeCorpus;
    }

    public List<PositiveSample> getPositiveCorpus() {
        return positiveCorpus;
    }

    private String checkSyntheticVariants(Pattern bodyPattern, String maskedBody) {
        List<String> variants = buildSyntheticVariants(maskedBody);
        for (int i = 0; i < variants.size(); i++) {
            String variant = variants.get(i);
            Matcher matcher = bodyPattern.matcher(variant);
            if (!matcher.find()) {
                return "Overfitting detected: bodyPattern failed to match synthetic unmask variant #" + (i + 1) + ": " + variant;
            }
            String amount = safeGroup(matcher, "amount");
            if (parseToPaise(amount) == null) {
                return "Synthetic variant #" + (i + 1) + " extracted invalid amount: " + amount;
            }
            String merchant = safeGroup(matcher, "merchant");
            if (merchant == null || merchant.isBlank() || "Unknown Merchant".equals(normalizeMerchant(merchant))) {
                return "Synthetic variant #" + (i + 1) + " failed to extract valid merchant (got '" + merchant + "')";
            }
        }
        return null;
    }

    private String checkSenderPatternSpecificity(String rawSenderPattern, Pattern compiledSender) {
        String stripped = rawSenderPattern.trim()
            .replace("(?i)", "")
            .replace("^", "")
            .replace("$", "")
            .trim();
        if (stripped.equals(".*") || stripped.equals(".+") || compiledSender.matcher("").matches()) {
            return "senderPattern is overly broad (matches wildcard or empty sender): " + rawSenderPattern;
        }

        Set<String> matchedBanks = new HashSet<>();
        for (PositiveSample sample : positiveCorpus) {
            if (compiledSender.matcher(sample.sender()).find()) {
                matchedBanks.add(normalizeBankSenderToken(sample.sender()));
            }
        }
        for (NegativeSample sample : negativeCorpus) {
            if (compiledSender.matcher(sample.sender()).find()) {
                matchedBanks.add(normalizeBankSenderToken(sample.sender()));
            }
        }
        if (matchedBanks.size() > MAX_DISTINCT_AI_SENDER_MATCHES) {
            return "senderPattern is overly broad: matched " + matchedBanks.size()
                + " distinct bank senders " + matchedBanks + " (max " + MAX_DISTINCT_AI_SENDER_MATCHES + ")";
        }
        return null;
    }

    private static String normalizeBankSenderToken(String sender) {
        String upper = sender.trim().toUpperCase(Locale.ROOT);
        upper = upper.replaceFirst("^[A-Z]{2}-", "");
        upper = upper.replaceFirst("-[STP]$", "");
        return upper;
    }

    private List<String> findPositiveRegressions(
        String candidateKey,
        RuleTier candidateTier,
        Pattern candidateSender,
        Pattern candidateBody,
        List<ParserRuleEntity> existingActiveRules
    ) {
        if (existingActiveRules == null || existingActiveRules.isEmpty()) {
            return List.of();
        }
        List<CompiledSimRule> simRules = new ArrayList<>();
        for (ParserRuleEntity rule : existingActiveRules) {
            if (!rule.isActive() || rule.getRuleKey().equals(candidateKey)) {
                continue;
            }
            try {
                simRules.add(new CompiledSimRule(
                    rule.getRuleKey(),
                    rule.getTier(),
                    rule.getPriority(),
                    rule.getDirectionDefault(),
                    Pattern.compile(rule.getSenderPattern()),
                    Pattern.compile(rule.getBodyPattern())
                ));
            } catch (PatternSyntaxException ignored) {
                // Skip invalid existing rows if any
            }
        }
        simRules.add(new CompiledSimRule(candidateKey, candidateTier, AI_RULE_DEFAULT_PRIORITY, "DEBIT", candidateSender, candidateBody));
        simRules.sort(Comparator.comparingInt((CompiledSimRule r) -> tierOrder(r.tier())).thenComparingInt(CompiledSimRule::priority));

        List<String> regressions = new ArrayList<>();
        for (PositiveSample sample : positiveCorpus) {
            SimParseOutcome outcome = simulateParse(sample.sender(), sample.body(), simRules);
            if (outcome == null) {
                regressions.add("No rule matched " + sample.sender());
                continue;
            }
            if (outcome.amountPaise() != sample.expectedPaise()) {
                regressions.add("Amount mismatch on " + sample.sender() + " via " + outcome.ruleKey()
                    + ": expected " + sample.expectedPaise() + " got " + outcome.amountPaise());
                continue;
            }
            if (!outcome.merchant().toLowerCase(Locale.ROOT).contains(sample.expectedMerchantContains().toLowerCase(Locale.ROOT))) {
                regressions.add("Merchant mismatch on " + sample.sender() + " via " + outcome.ruleKey()
                    + ": expected '" + sample.expectedMerchantContains() + "' got '" + outcome.merchant() + "'");
                continue;
            }
            if (sample.expectedLast4() != null && !sample.expectedLast4().isBlank()
                && !sample.expectedLast4().equals(outcome.last4())) {
                regressions.add("Last4 mismatch on " + sample.sender() + " via " + outcome.ruleKey()
                    + ": expected '" + sample.expectedLast4() + "' got '" + outcome.last4() + "'");
                continue;
            }
            if (!"DEBIT".equalsIgnoreCase(outcome.direction())) {
                regressions.add("Direction mismatch on " + sample.sender() + " via " + outcome.ruleKey()
                    + ": expected DEBIT got " + outcome.direction());
            }
        }
        return regressions;
    }

    private SimParseOutcome simulateParse(String sender, String body, List<CompiledSimRule> rules) {
        for (CompiledSimRule rule : rules) {
            if (!rule.senderPattern().matcher(sender).find()) {
                continue;
            }
            Matcher matcher = rule.bodyPattern().matcher(body);
            if (!matcher.find()) {
                continue;
            }
            Long paise = parseToPaise(safeGroup(matcher, "amount"));
            if (paise == null) {
                continue;
            }
            String merchant = normalizeMerchant(safeGroup(matcher, "merchant"));
            String last4 = safeGroup(matcher, "last4");
            return new SimParseOutcome(rule.ruleKey(), paise, merchant, last4, rule.directionDefault());
        }
        return null;
    }

    private static int tierOrder(RuleTier tier) {
        return switch (tier) {
            case UPI -> 1;
            case BANK_TEMPLATE -> 2;
            case GENERIC -> 3;
        };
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
        return parseToPaise(rawAmount) != null;
    }

    static Long parseToPaise(String rawAmount) {
        if (rawAmount == null || rawAmount.isBlank()) {
            return null;
        }
        try {
            String cleaned = rawAmount.replace(",", "").trim();
            if (cleaned.isEmpty()) {
                return null;
            }
            BigDecimal value = new BigDecimal(cleaned);
            long paise = value.multiply(HUNDRED).setScale(0, RoundingMode.HALF_UP).longValueExact();
            if (paise <= 0L || paise > MAX_AMOUNT_PAISE) {
                return null;
            }
            return paise;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    static String normalizeMerchant(String rawMerchant) {
        if (rawMerchant == null || rawMerchant.isBlank()) {
            return "Unknown Merchant";
        }
        String cleaned = MERCHANT_DATE_TAIL.matcher(rawMerchant).replaceAll("");
        cleaned = MERCHANT_REF_TAIL.matcher(cleaned).replaceAll("");
        cleaned = MERCHANT_PUNCT_EDGES.matcher(cleaned).replaceAll("");
        cleaned = cleaned.replaceAll("\\s+", " ").trim();

        List<String> tokens = new ArrayList<>(Arrays.asList(cleaned.split(" ")));
        while (!tokens.isEmpty() && MERCHANT_STOPWORDS.contains(trimTrailingStopPunct(tokens.get(tokens.size() - 1)).toLowerCase(Locale.ROOT))) {
            tokens.remove(tokens.size() - 1);
        }
        while (!tokens.isEmpty() && MERCHANT_STOPWORDS.contains(trimTrailingStopPunct(tokens.get(0)).toLowerCase(Locale.ROOT))) {
            tokens.remove(0);
        }
        cleaned = MERCHANT_PUNCT_EDGES.matcher(String.join(" ", tokens)).replaceAll("").trim();
        if (cleaned.isEmpty()) {
            return "Unknown Merchant";
        }

        java.util.regex.Matcher vpaMatcher = MERCHANT_VPA_REGEX.matcher(cleaned);
        if (vpaMatcher.find()) {
            String withoutVpa = MERCHANT_PUNCT_EDGES.matcher(vpaMatcher.replaceAll("")).replaceAll("")
                .replaceAll("\\s+", " ").trim();
            if (withoutVpa.length() >= 2) {
                cleaned = withoutVpa;
            } else {
                return cleaned.toLowerCase(Locale.ROOT);
            }
        }

        String[] words = cleaned.split(" ");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.isBlank()) continue;
            if (sb.length() > 0) sb.append(' ');
            String lower = w.toLowerCase(Locale.ROOT);
            sb.append(Character.toUpperCase(lower.charAt(0))).append(lower.substring(1));
        }
        return sb.length() == 0 ? "Unknown Merchant" : sb.toString();
    }

    private static String trimTrailingStopPunct(String token) {
        return token.replaceAll("[.:;,-]+$", "");
    }

    private AutoPublishValidationResult invalidResult(
        CandidateRuleDto candidate,
        String normalizedRuleKey,
        String directionDefault,
        boolean validRe2,
        boolean sampleMatched,
        boolean syntheticVariantsPassed,
        String extractedAmount,
        String extractedMerchant,
        String extractedLast4,
        int negativeMatchCount,
        int positiveRegressionCount,
        String error
    ) {
        AiCandidatePreview preview = new AiCandidatePreview(
            normalizedRuleKey,
            candidate.bankName(),
            candidate.tier(),
            candidate.senderPattern(),
            candidate.bodyPattern(),
            directionDefault,
            candidate.instrumentType(),
            AI_RULE_DEFAULT_PRIORITY,
            candidate.rationale(),
            validRe2,
            sampleMatched,
            syntheticVariantsPassed,
            extractedAmount,
            extractedMerchant,
            extractedLast4,
            negativeMatchCount,
            positiveRegressionCount,
            error
        );
        return new AutoPublishValidationResult(false, preview, error);
    }

    public record NegativeSample(String sender, String body) {
    }

    public record PositiveSample(
        String sender,
        String body,
        long expectedPaise,
        String expectedMerchantContains,
        String expectedLast4,
        String expectedConfidence
    ) {
    }

    public record AutoPublishValidationResult(
        boolean valid,
        AiCandidatePreview preview,
        String errorMessage
    ) {
    }

    private record VariantTokens(
        String amount,
        String last4,
        String ref,
        String vpa,
        String dateMmmYyyy,
        String dateMmmYy,
        String dateSlashYyyy,
        String dateDashYyyy,
        String dateSlashYy,
        String dateDashYy
    ) {
    }

    private record CompiledSimRule(
        String ruleKey,
        RuleTier tier,
        int priority,
        String directionDefault,
        Pattern senderPattern,
        Pattern bodyPattern
    ) {
    }

    private record SimParseOutcome(String ruleKey, long amountPaise, String merchant, String last4, String direction) {
    }
}

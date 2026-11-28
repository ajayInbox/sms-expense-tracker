package com.finance.mvp.rules;

import com.finance.mvp.auth.AuthenticatedUser;
import com.finance.mvp.common.ApiException;
import com.finance.mvp.rules.RuleDtos.AdminUpsertRuleRequest;
import com.finance.mvp.rules.RuleDtos.ParserRuleDto;
import com.finance.mvp.rules.RuleDtos.RulesSyncResponse;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportRequest;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportResponse;
import com.finance.mvp.rules.RuleDtos.TestRuleRequest;
import com.finance.mvp.rules.RuleDtos.TestRuleResponse;
import com.finance.mvp.rules.RuleDtos.UnparsedReportDto;
import com.finance.mvp.rules.RuleDtos.UpdateReportStatusRequest;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class RuleService {

    private static final int DAILY_REPORT_LIMIT = 20;
    private static final Pattern LONG_DIGIT_SEQUENCE = Pattern.compile("\\d{10,}");
    private static final Pattern OTP_KEYWORD_PATTERN = Pattern.compile(
        "(?i)\\b(otp|one time password|verification code|cvv|mpin)\\b"
    );

    private static final String UPSERT_UNPARSED_SQL = """
        INSERT INTO unparsed_sms_reports (
            id, template_hash, sender_header, masked_body, failure_reason,
            client_rules_version, occurrence_count, status, first_reported_by,
            first_reported_at, last_reported_at
        ) VALUES (?, ?, ?, ?, ?, ?, 1, 'OPEN', ?, NOW(), NOW())
        ON CONFLICT (template_hash) DO UPDATE SET
            occurrence_count = unparsed_sms_reports.occurrence_count + 1,
            client_rules_version = GREATEST(unparsed_sms_reports.client_rules_version, EXCLUDED.client_rules_version),
            last_reported_at = NOW()
        RETURNING id, status, occurrence_count
        """;

    private static final String UPSERT_RULE_SQL = """
        INSERT INTO parser_rules (
            rule_key, bank_name, tier, sender_pattern, body_pattern,
            direction_default, instrument_type, priority, version, is_active,
            sample_masked_sms, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, nextval('parser_rule_version_seq'), ?, ?, NOW(), NOW())
        ON CONFLICT (rule_key) DO UPDATE SET
            bank_name = EXCLUDED.bank_name,
            tier = EXCLUDED.tier,
            sender_pattern = EXCLUDED.sender_pattern,
            body_pattern = EXCLUDED.body_pattern,
            direction_default = EXCLUDED.direction_default,
            instrument_type = EXCLUDED.instrument_type,
            priority = EXCLUDED.priority,
            version = nextval('parser_rule_version_seq'),
            is_active = EXCLUDED.is_active,
            sample_masked_sms = EXCLUDED.sample_masked_sms,
            updated_at = NOW()
        RETURNING version
        """;

    private final ParserRuleRepository parserRuleRepository;
    private final UnparsedSmsReportRepository unparsedReportRepository;
    private final RuleValidationService ruleValidationService;
    private final JdbcTemplate jdbcTemplate;
    private final ConcurrentHashMap<UUID, DailyReportCounter> dailyCounters = new ConcurrentHashMap<>();

    public RuleService(
        ParserRuleRepository parserRuleRepository,
        UnparsedSmsReportRepository unparsedReportRepository,
        RuleValidationService ruleValidationService,
        JdbcTemplate jdbcTemplate
    ) {
        this.parserRuleRepository = parserRuleRepository;
        this.unparsedReportRepository = unparsedReportRepository;
        this.ruleValidationService = ruleValidationService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public RulesSyncResponse getRulesSince(long sinceVersion) {
        long latestVersion = parserRuleRepository.findMaxVersion();
        List<ParserRuleDto> rules = parserRuleRepository.findByVersionGreaterThanOrderByVersionAsc(sinceVersion)
            .stream()
            .map(ParserRuleDto::from)
            .toList();
        return new RulesSyncResponse(latestVersion, rules);
    }

    @Transactional
    public SubmitUnparsedReportResponse submitUnparsedReport(
        AuthenticatedUser user,
        SubmitUnparsedReportRequest request
    ) {
        validateMaskedBodySafe(request.maskedBody());
        enforceDailyQuota(user.userId());

        String normalizedSender = request.senderHeader().trim().toUpperCase(Locale.ROOT);
        String normalizedBody = request.maskedBody().trim().replaceAll("\\s+", " ");
        String templateHash = sha256Hex(normalizedSender + "|" + normalizedBody);

        return jdbcTemplate.queryForObject(
            UPSERT_UNPARSED_SQL,
            (rs, rowNum) -> new SubmitUnparsedReportResponse(
                UUID.fromString(rs.getString("id")),
                ReportStatus.valueOf(rs.getString("status")),
                rs.getInt("occurrence_count")
            ),
            UUID.randomUUID(),
            templateHash,
            normalizedSender,
            normalizedBody,
            request.failureReason().trim(),
            request.clientRulesVersion(),
            user.userId()
        );
    }

    @Transactional(readOnly = true)
    public List<UnparsedReportDto> listUnparsedReports(ReportStatus status) {
        ReportStatus effectiveStatus = status != null ? status : ReportStatus.OPEN;
        return unparsedReportRepository.findByStatusOrderByOccurrenceCountDescLastReportedAtDesc(effectiveStatus)
            .stream()
            .map(UnparsedReportDto::from)
            .toList();
    }

    public TestRuleResponse testRule(TestRuleRequest request) {
        return ruleValidationService.dryRun(request);
    }

    @Transactional
    public ParserRuleDto upsertRule(AdminUpsertRuleRequest request) {
        boolean isActive = request.isActive() == null || request.isActive();
        String directionDefault = (request.directionDefault() != null && !request.directionDefault().isBlank())
            ? request.directionDefault().trim().toUpperCase(Locale.ROOT)
            : "DEBIT";
        int priority = request.priority() != null ? request.priority() : 50;
        String sampleSender = (request.sampleSender() != null && !request.sampleSender().isBlank())
            ? request.sampleSender().trim()
            : request.bankName().trim();

        ruleValidationService.validateForPublish(
            request.senderPattern(),
            request.bodyPattern(),
            sampleSender,
            request.sampleMaskedSms(),
            isActive
        );

        Long assignedVersion = jdbcTemplate.queryForObject(
            UPSERT_RULE_SQL,
            Long.class,
            request.ruleKey().trim(),
            request.bankName().trim(),
            request.tier().name(),
            request.senderPattern(),
            request.bodyPattern(),
            directionDefault,
            request.instrumentType().name(),
            priority,
            isActive,
            request.sampleMaskedSms()
        );

        if (request.resolveReportId() != null) {
            int updated = jdbcTemplate.update(
                "UPDATE unparsed_sms_reports SET status = 'RULE_CREATED', resolved_rule_key = ? WHERE id = ?",
                request.ruleKey().trim(),
                request.resolveReportId()
            );
            if (updated == 0) {
                throw new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Unparsed report not found");
            }
        }

        ParserRuleEntity entity = parserRuleRepository.findById(request.ruleKey().trim())
            .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "RULE_SAVE_FAILED", "Failed to load saved rule"));
        if (assignedVersion != null) {
            entity.setVersion(assignedVersion);
        }
        return ParserRuleDto.from(entity);
    }

    @Transactional
    public UnparsedReportDto updateReportStatus(UUID reportId, UpdateReportStatusRequest request) {
        UnparsedSmsReportEntity entity = unparsedReportRepository.findById(reportId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Unparsed report not found"));
        entity.setStatus(request.status());
        return UnparsedReportDto.from(unparsedReportRepository.save(entity));
    }

    private void validateMaskedBodySafe(String maskedBody) {
        if (OTP_KEYWORD_PATTERN.matcher(maskedBody).find()) {
            throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "OTP_CONTENT_NOT_ALLOWED",
                "Masked SMS contains OTP or security keywords and cannot be reported"
            );
        }
        Matcher digitsMatcher = LONG_DIGIT_SEQUENCE.matcher(maskedBody);
        while (digitsMatcher.find()) {
            String digits = digitsMatcher.group();
            boolean allNines = digits.chars().allMatch(ch -> ch == '9');
            if (!allNines) {
                throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "UNMASKED_PII_DETECTED",
                    "Masked SMS contains unmasked 10+ digit sequence; mask reference/phone numbers before submitting"
                );
            }
        }
    }

    private void enforceDailyQuota(UUID userId) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        DailyReportCounter updated = dailyCounters.compute(userId, (key, existing) -> {
            if (existing == null || !existing.date().equals(today)) {
                return new DailyReportCounter(today, 1);
            }
            return new DailyReportCounter(today, existing.count() + 1);
        });
        if (updated.count() > DAILY_REPORT_LIMIT) {
            throw new ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                "RATE_LIMIT_EXCEEDED",
                "Daily unparsed SMS report limit (20/day) exceeded"
            );
        }
    }

    private static String sha256Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record DailyReportCounter(LocalDate date, int count) {
    }
}

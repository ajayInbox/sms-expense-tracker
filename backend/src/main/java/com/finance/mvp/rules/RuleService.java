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
import com.finance.mvp.rules.RuleDtos.VerifyFailedRequest;
import com.finance.mvp.rules.RuleDtos.VerifyFailedResponse;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import com.finance.mvp.rules.RuleEnums.RuleSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class RuleService {

    private static final Logger log = LoggerFactory.getLogger(RuleService.class);
    private static final int DAILY_REPORT_LIMIT = 20;
    private static final int MAX_AI_LAST_ERROR_LENGTH = 2000;
    private static final Pattern LONG_DIGIT_SEQUENCE = Pattern.compile("\\d(?:[\\s.-]?\\d){9,}");
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
        "\\b[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}\\b"
    );
    private static final Pattern OTP_KEYWORD_PATTERN = Pattern.compile(
        "(?i)\\b(otp|one[\\s-]+time\\s+password|verification\\s+code|auth\\s+code|login\\s+code|passcode|password|cvv|mpin|pin|2fa|secret\\s+code|do\\s+not\\s+share)\\b"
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
            status = CASE
                WHEN unparsed_sms_reports.status IN ('RULE_CREATED', 'IGNORED_NOISE')
                     AND (
                         unparsed_sms_reports.resolved_rule_key IS NULL
                         OR EXISTS (
                             SELECT 1 FROM parser_rules pr
                             WHERE pr.rule_key = unparsed_sms_reports.resolved_rule_key
                               AND (pr.is_active = FALSE OR EXCLUDED.client_rules_version > pr.version)
                         )
                     )
                THEN 'NEEDS_ADMIN_REVIEW'
                ELSE unparsed_sms_reports.status
            END,
            last_reported_at = NOW()
        RETURNING id, status, occurrence_count, ai_attempts
        """;

    private static final String UPSERT_RULE_SQL = """
        INSERT INTO parser_rules (
            rule_key, bank_name, tier, sender_pattern, body_pattern,
            direction_default, instrument_type, priority, version, is_active,
            sample_masked_sms, rule_source, source_report_id, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, nextval('parser_rule_version_seq'), ?, ?, 'ADMIN', ?, NOW(), NOW())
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
            rule_source = 'ADMIN',
            source_report_id = COALESCE(EXCLUDED.source_report_id, parser_rules.source_report_id),
            updated_at = NOW()
        RETURNING version
        """;

    private final ParserRuleRepository parserRuleRepository;
    private final UnparsedSmsReportRepository unparsedReportRepository;
    private final RuleValidationService ruleValidationService;
    private final JdbcTemplate jdbcTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final AiProperties aiProperties;

    public RuleService(
        ParserRuleRepository parserRuleRepository,
        UnparsedSmsReportRepository unparsedReportRepository,
        RuleValidationService ruleValidationService,
        JdbcTemplate jdbcTemplate,
        ApplicationEventPublisher eventPublisher,
        AiProperties aiProperties
    ) {
        this.parserRuleRepository = parserRuleRepository;
        this.unparsedReportRepository = unparsedReportRepository;
        this.ruleValidationService = ruleValidationService;
        this.jdbcTemplate = jdbcTemplate;
        this.eventPublisher = eventPublisher;
        this.aiProperties = aiProperties;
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

        UpsertReportRow row = jdbcTemplate.queryForObject(
            UPSERT_UNPARSED_SQL,
            (rs, rowNum) -> new UpsertReportRow(
                UUID.fromString(rs.getString("id")),
                ReportStatus.valueOf(rs.getString("status")),
                rs.getInt("occurrence_count"),
                rs.getInt("ai_attempts")
            ),
            UUID.randomUUID(),
            templateHash,
            normalizedSender,
            normalizedBody,
            request.failureReason().trim(),
            request.clientRulesVersion(),
            user.userId()
        );

        if (row != null && row.status() == ReportStatus.OPEN && row.aiAttempts() == 0 && aiProperties.isEnabled()) {
            log.info(
                "Submitted unparsed report {}: sender={}, occurrenceCount={}, scheduling async AI generation",
                row.id(),
                normalizedSender,
                row.occurrenceCount()
            );
            eventPublisher.publishEvent(new UnparsedReportCreatedEvent(row.id()));
        } else if (row != null) {
            log.info(
                "Submitted unparsed report {} without triggering AI: sender={}, status={}, occurrenceCount={}, aiAttempts={}, aiEnabled={}",
                row.id(),
                normalizedSender,
                row.status(),
                row.occurrenceCount(),
                row.aiAttempts(),
                aiProperties.isEnabled()
            );
        }

        return new SubmitUnparsedReportResponse(row.id(), row.status(), row.occurrenceCount());
    }

    @Transactional
    public UnparsedReportDto retryAiGeneration(UUID reportId) {
        UnparsedSmsReportEntity report = unparsedReportRepository.findById(reportId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Unparsed report not found"));
        if (!aiProperties.isEnabled()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "AI_DISABLED", "AI rule generation is disabled");
        }
        report.setStatus(ReportStatus.OPEN);
        report.setAiLastError(null);
        UnparsedSmsReportEntity saved = unparsedReportRepository.save(report);
        log.info("Admin requested AI retry for report {} (sender={})", reportId, saved.getSenderHeader());
        eventPublisher.publishEvent(new UnparsedReportCreatedEvent(saved.getId()));
        return UnparsedReportDto.from(saved);
    }

    @Transactional
    public VerifyFailedResponse reportVerifyFailed(AuthenticatedUser user, UUID reportId, VerifyFailedRequest request) {
        UnparsedSmsReportEntity report = unparsedReportRepository.findById(reportId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Unparsed report not found"));

        String resolvedRuleKey = report.getResolvedRuleKey();
        if (resolvedRuleKey == null || resolvedRuleKey.isBlank()) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "REPORT_HAS_NO_ACTIVE_AI_RULE",
                "Verification failure can only be reported for reports resolved by an AI rule"
            );
        }

        if (report.getStatus() != ReportStatus.AI_RULE_ACTIVE && report.getStatus() != ReportStatus.NEEDS_ADMIN_REVIEW) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "REPORT_STATUS_NOT_VERIFIABLE",
                "Verification failure cannot be reported when status is " + report.getStatus()
            );
        }

        String requestedRuleKey = request.ruleKey() != null ? request.ruleKey().trim() : "";
        if (!requestedRuleKey.isEmpty() && !requestedRuleKey.equals(resolvedRuleKey)) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "RULE_KEY_MISMATCH",
                "Provided ruleKey does not match the report's resolved AI rule"
            );
        }

        ParserRuleEntity rule = parserRuleRepository.findById(resolvedRuleKey)
            .orElseThrow(() -> new ApiException(
                HttpStatus.CONFLICT,
                "RESOLVED_RULE_NOT_FOUND",
                "Resolved rule for this report no longer exists"
            ));
        if (rule.getRuleSource() != RuleSource.AI) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "RULE_NOT_AI_GENERATED",
                "Only AI-generated rules support automatic verify-failed deactivation"
            );
        }

        int insertedVote = jdbcTemplate.update(
            """
            INSERT INTO unparsed_report_verify_failures (
                report_id, user_id, rule_key, failure_reason, client_rules_version
            ) VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (report_id, user_id) DO NOTHING
            """,
            reportId,
            user.userId(),
            resolvedRuleKey,
            request.failureReason().trim(),
            request.clientRulesVersion()
        );
        if (insertedVote == 0) {
            return new VerifyFailedResponse(
                report.getId(),
                report.getStatus(),
                report.getClientVerifyFailures(),
                null
            );
        }

        String failureNote = "Client verify failed (rules v" + request.clientRulesVersion() + "): " + request.failureReason().trim();
        Integer nextFailuresObj = jdbcTemplate.queryForObject(
            """
            UPDATE unparsed_sms_reports
            SET client_verify_failures = client_verify_failures + 1,
                status = 'NEEDS_ADMIN_REVIEW',
                ai_last_error = CASE
                    WHEN ai_last_error IS NULL OR btrim(ai_last_error) = '' THEN LEFT(?, ?)
                    WHEN strpos(ai_last_error, ?) > 0 THEN LEFT(ai_last_error, ?)
                    ELSE LEFT(ai_last_error || ' | ' || ?, ?)
                END
            WHERE id = ?
            RETURNING client_verify_failures
            """,
            Integer.class,
            failureNote,
            MAX_AI_LAST_ERROR_LENGTH,
            failureNote,
            MAX_AI_LAST_ERROR_LENGTH,
            failureNote,
            MAX_AI_LAST_ERROR_LENGTH,
            reportId
        );
        int nextFailures = nextFailuresObj != null ? nextFailuresObj : report.getClientVerifyFailures() + 1;

        int threshold = Math.max(1, aiProperties.getVerifyFailureDisableThreshold());
        String deactivatedRuleKey = jdbcTemplate.query(
            """
            UPDATE parser_rules
            SET verify_failure_count = verify_failure_count + 1,
                is_active = CASE
                    WHEN is_active = TRUE AND (verify_failure_count + 1) >= ? THEN FALSE
                    ELSE is_active
                END,
                version = CASE
                    WHEN is_active = TRUE AND (verify_failure_count + 1) >= ? THEN nextval('parser_rule_version_seq')
                    ELSE version
                END,
                updated_at = NOW()
            WHERE rule_key = ? AND rule_source = 'AI'
            RETURNING rule_key, is_active, (verify_failure_count >= ?) AS crossed_threshold
            """,
            rs -> {
                if (rs.next()) {
                    boolean activeAfter = rs.getBoolean("is_active");
                    boolean crossed = rs.getBoolean("crossed_threshold");
                    if (!activeAfter && crossed && rule.isActive()) {
                        return rs.getString("rule_key");
                    }
                }
                return null;
            },
            threshold,
            threshold,
            resolvedRuleKey,
            threshold
        );

        return new VerifyFailedResponse(
            report.getId(),
            ReportStatus.NEEDS_ADMIN_REVIEW,
            nextFailures,
            deactivatedRuleKey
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

        // Serialize rule version sequence assignment across concurrent writers so commits stay monotonic
        jdbcTemplate.execute("SELECT pg_advisory_xact_lock(7348291042)");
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
            request.sampleMaskedSms(),
            request.resolveReportId()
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
        Matcher emailMatcher = EMAIL_PATTERN.matcher(maskedBody);
        while (emailMatcher.find()) {
            String email = emailMatcher.group();
            if (!"user@example.com".equalsIgnoreCase(email)) {
                throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "UNMASKED_PII_DETECTED",
                    "Masked SMS contains an unmasked email address; mask it to user@example.com before submitting"
                );
            }
        }
        Matcher digitsMatcher = LONG_DIGIT_SEQUENCE.matcher(maskedBody);
        while (digitsMatcher.find()) {
            String digits = digitsMatcher.group().replaceAll("[\\s.-]", "");
            boolean allNines = digits.chars().allMatch(ch -> ch == '9');
            boolean maskedIndianPhone = digitsMatcher.start() > 0
                && maskedBody.charAt(digitsMatcher.start() - 1) == '+'
                && digits.startsWith("91")
                && digits.length() >= 12
                && digits.substring(2).chars().allMatch(ch -> ch == '9');
            if (!allNines && !maskedIndianPhone) {
                throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "UNMASKED_PII_DETECTED",
                    "Masked SMS contains unmasked 10+ digit sequence; mask reference/phone/card numbers before submitting"
                );
            }
        }
    }

    private void enforceDailyQuota(UUID userId) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Integer count = jdbcTemplate.queryForObject(
            """
            INSERT INTO ai_report_usage (user_id, usage_date, report_count)
            VALUES (?, ?, 1)
            ON CONFLICT (user_id, usage_date) DO UPDATE
                SET report_count = ai_report_usage.report_count + 1
            RETURNING report_count
            """,
            Integer.class,
            userId,
            today
        );
        if (count != null && count > DAILY_REPORT_LIMIT) {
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

    private record UpsertReportRow(
        UUID id,
        ReportStatus status,
        int occurrenceCount,
        int aiAttempts
    ) {
    }
}

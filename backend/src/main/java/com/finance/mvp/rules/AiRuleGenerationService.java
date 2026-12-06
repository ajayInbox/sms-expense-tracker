package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleDtos.AiCandidatePreview;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import com.finance.mvp.rules.RuleEnums.RuleSource;
import com.finance.mvp.rules.RuleSuggestionProvider.CandidateRuleDto;
import com.finance.mvp.rules.RuleSuggestionProvider.ExistingRuleSummary;
import com.finance.mvp.rules.RuleSuggestionProvider.InvalidAiCandidateException;
import com.finance.mvp.rules.RuleSuggestionProvider.RuleSuggestionContext;
import com.finance.mvp.rules.RuleValidationService.AutoPublishValidationResult;
import com.google.re2j.Pattern;
import com.google.re2j.PatternSyntaxException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class AiRuleGenerationService {

    private static final Logger log = LoggerFactory.getLogger(AiRuleGenerationService.class);

    private static final String INSERT_AI_RULE_SQL = """
        INSERT INTO parser_rules (
            rule_key, bank_name, tier, sender_pattern, body_pattern,
            direction_default, instrument_type, priority, version, is_active,
            sample_masked_sms, rule_source, source_report_id, verify_failure_count,
            created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, nextval('parser_rule_version_seq'), TRUE, ?, 'AI', ?, 0, NOW(), NOW())
        """;

    private final AiProperties aiProperties;
    private final RuleSuggestionProvider ruleSuggestionProvider;
    private final RuleValidationService ruleValidationService;
    private final UnparsedSmsReportRepository reportRepository;
    private final ParserRuleRepository parserRuleRepository;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    public AiRuleGenerationService(
        AiProperties aiProperties,
        RuleSuggestionProvider ruleSuggestionProvider,
        RuleValidationService ruleValidationService,
        UnparsedSmsReportRepository reportRepository,
        ParserRuleRepository parserRuleRepository,
        JdbcTemplate jdbcTemplate,
        PlatformTransactionManager transactionManager
    ) {
        this.aiProperties = aiProperties;
        this.ruleSuggestionProvider = ruleSuggestionProvider;
        this.ruleValidationService = ruleValidationService;
        this.reportRepository = reportRepository;
        this.parserRuleRepository = parserRuleRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Async("aiRuleExecutor")
    public void onReportCreated(UnparsedReportCreatedEvent event) {
        processReport(event.reportId());
    }

    public void processReport(UUID reportId) {
        if (!aiProperties.isEnabled()) {
            return;
        }

        ClaimedReportContext claimed = transactionTemplate.execute(status -> claimReportIfOpen(reportId));
        if (claimed == null) {
            log.debug("Skipping AI rule generation for report {} (not found or status != OPEN)", reportId);
            return;
        }

        log.info(
            "Starting AI rule generation: reportId={}, sender={}, failureReason={}, existingMatchingRules={}",
            reportId,
            claimed.senderHeader(),
            claimed.failureReason(),
            claimed.matchingExistingRules().size()
        );

        if (!tryReserveGlobalAiCall()) {
            log.warn("Global daily AI call cap exceeded for report {}", reportId);
            escalateToAdminReview(reportId, null, "Daily global AI call cap exceeded");
            return;
        }

        RuleSuggestionContext baseContext = new RuleSuggestionContext(
            claimed.senderHeader(),
            claimed.maskedBody(),
            claimed.failureReason(),
            claimed.matchingExistingRules()
        );

        AiCandidatePreview lastPreview = null;
        String lastError = null;
        AutoPublishValidationResult finalValidation = null;
        CandidateRuleDto acceptedCandidate = null;
        int extraAttempts = 0;

        try {
            AttemptOutcome firstOutcome = runSingleAttempt(baseContext, claimed);
            if (firstOutcome.empty()) {
                escalateToAdminReview(reportId, null, "AI provider returned no candidate rule");
                return;
            }
            lastPreview = firstOutcome.preview();

            if (firstOutcome.valid()) {
                finalValidation = firstOutcome.validation();
                acceptedCandidate = firstOutcome.candidate();
            } else {
                lastError = firstOutcome.error();
                log.info("AI candidate #1 rejected for report {}: {}", reportId, lastError);
                if (tryReserveGlobalAiCall()) {
                    extraAttempts = 1;
                    AttemptOutcome retryOutcome = runSingleAttempt(
                        baseContext.withPreviousCandidateError(lastError),
                        claimed
                    );
                    if (retryOutcome.preview() != null) {
                        lastPreview = retryOutcome.preview();
                    }
                    if (retryOutcome.valid()) {
                        finalValidation = retryOutcome.validation();
                        acceptedCandidate = retryOutcome.candidate();
                        lastError = null;
                    } else if (!retryOutcome.empty()) {
                        lastError = retryOutcome.error();
                        log.info("AI candidate #2 rejected for report {}: {}", reportId, lastError);
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("AI rule generation failed for report {}: {}", reportId, ex.getMessage(), ex);
            lastError = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        }

        final AutoPublishValidationResult resolvedValidation = finalValidation;
        final CandidateRuleDto resolvedCandidate = acceptedCandidate;
        final AiCandidatePreview previewToPersist = lastPreview;
        final String errorToPersist = lastError;
        final int additionalAttempts = extraAttempts;

        transactionTemplate.executeWithoutResult(status -> {
            UnparsedSmsReportEntity report = reportRepository.findById(reportId).orElse(null);
            if (report == null) {
                return;
            }
            if (additionalAttempts > 0) {
                report.setAiAttempts(report.getAiAttempts() + additionalAttempts);
            }
            report.setAiCandidateJson(previewToPersist);

            if (resolvedValidation != null && resolvedValidation.valid() && resolvedCandidate != null) {
                if (aiProperties.isAutoActivate()) {
                    String uniqueRuleKey = ensureUniqueAiRuleKey(resolvedValidation.preview().ruleKey(), reportId);
                    String bankName = resolvedCandidate.bankName() != null && !resolvedCandidate.bankName().isBlank()
                        ? resolvedCandidate.bankName().trim().toUpperCase(Locale.ROOT)
                        : "UNKNOWN";
                    jdbcTemplate.update(
                        INSERT_AI_RULE_SQL,
                        uniqueRuleKey,
                        bankName.length() > 60 ? bankName.substring(0, 60) : bankName,
                        resolvedValidation.preview().tier().name(),
                        resolvedValidation.preview().senderPattern(),
                        resolvedValidation.preview().bodyPattern(),
                        resolvedValidation.preview().directionDefault(),
                        resolvedValidation.preview().instrumentType().name(),
                        RuleValidationService.AI_RULE_DEFAULT_PRIORITY,
                        report.getMaskedBody(),
                        reportId
                    );
                    report.setResolvedRuleKey(uniqueRuleKey);
                    report.setStatus(ReportStatus.AI_RULE_ACTIVE);
                    report.setAiLastError(null);
                } else {
                    report.setStatus(ReportStatus.NEEDS_ADMIN_REVIEW);
                    report.setAiLastError(null);
                }
            } else {
                report.setStatus(ReportStatus.NEEDS_ADMIN_REVIEW);
                report.setAiLastError(errorToPersist);
            }
            reportRepository.save(report);
            log.info(
                "Completed AI rule generation: reportId={}, status={}, resolvedRuleKey={}, aiAttempts={}, error={}",
                reportId,
                report.getStatus(),
                report.getResolvedRuleKey(),
                report.getAiAttempts(),
                report.getAiLastError()
            );
        });
    }

    private ClaimedReportContext claimReportIfOpen(UUID reportId) {
        UnparsedSmsReportEntity report = reportRepository.findById(reportId).orElse(null);
        if (report == null || report.getStatus() != ReportStatus.OPEN) {
            return null;
        }
        report.setStatus(ReportStatus.AI_GENERATING);
        report.setAiAttempts(report.getAiAttempts() + 1);
        reportRepository.save(report);

        List<ParserRuleEntity> allActive = parserRuleRepository.findByIsActiveTrueOrderByPriorityAsc();
        List<ExistingRuleSummary> matchingExisting = findMatchingBankRules(report.getSenderHeader(), allActive);

        return new ClaimedReportContext(
            report.getSenderHeader(),
            report.getMaskedBody(),
            report.getFailureReason(),
            matchingExisting,
            allActive
        );
    }

    private boolean tryReserveGlobalAiCall() {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            Integer count = jdbcTemplate.queryForObject(
                """
                INSERT INTO ai_global_usage (usage_date, call_count)
                VALUES (?, 1)
                ON CONFLICT (usage_date) DO UPDATE
                    SET call_count = ai_global_usage.call_count + 1
                RETURNING call_count
                """,
                Integer.class,
                today
            );
            if (count != null && count > aiProperties.getMaxDailyCalls()) {
                status.setRollbackOnly();
                return false;
            }
            return true;
        }));
    }

    private void escalateToAdminReview(UUID reportId, AiCandidatePreview preview, String error) {
        transactionTemplate.executeWithoutResult(status -> {
            UnparsedSmsReportEntity report = reportRepository.findById(reportId).orElse(null);
            if (report == null) return;
            report.setStatus(ReportStatus.NEEDS_ADMIN_REVIEW);
            report.setAiCandidateJson(preview);
            report.setAiLastError(error);
            reportRepository.save(report);
            log.info(
                "Completed AI rule generation: reportId={}, status={}, resolvedRuleKey={}, aiAttempts={}, error={}",
                reportId,
                report.getStatus(),
                report.getResolvedRuleKey(),
                report.getAiAttempts(),
                report.getAiLastError()
            );
        });
    }

    private String ensureUniqueAiRuleKey(String candidateKey, UUID reportId) {
        if (!parserRuleRepository.existsById(candidateKey)) {
            return candidateKey;
        }
        String suffix = "_" + reportId.toString().replace("-", "").substring(0, 6);
        int maxPrefix = 80 - suffix.length();
        String base = candidateKey.length() > maxPrefix ? candidateKey.substring(0, maxPrefix) : candidateKey;
        return base + suffix;
    }

    private List<ExistingRuleSummary> findMatchingBankRules(String senderHeader, List<ParserRuleEntity> activeRules) {
        String upperSender = senderHeader == null ? "" : senderHeader.toUpperCase(Locale.ROOT);
        return activeRules.stream()
            .filter(r -> {
                if (!r.getBankName().equalsIgnoreCase("GENERIC") && upperSender.contains(r.getBankName().toUpperCase(Locale.ROOT))) {
                    return true;
                }
                try {
                    return !r.getSenderPattern().equals(".*") && Pattern.compile(r.getSenderPattern()).matcher(senderHeader).find();
                } catch (PatternSyntaxException ignored) {
                    return false;
                }
            })
            .map(r -> new ExistingRuleSummary(
                r.getRuleKey(),
                r.getBankName(),
                r.getTier(),
                r.getSenderPattern(),
                r.getBodyPattern(),
                r.getInstrumentType(),
                r.getPriority()
            ))
            .toList();
    }

    private AttemptOutcome runSingleAttempt(RuleSuggestionContext context, ClaimedReportContext claimed) {
        try {
            Optional<CandidateRuleDto> attempt = ruleSuggestionProvider.suggestRule(context);
            if (attempt.isEmpty()) {
                return new AttemptOutcome(true, false, null, null, null, null);
            }
            CandidateRuleDto candidate = attempt.get();
            AutoPublishValidationResult validation = ruleValidationService.validateForAutoPublish(
                candidate,
                claimed.senderHeader(),
                claimed.maskedBody(),
                claimed.allActiveRules()
            );
            if (validation.valid()) {
                return new AttemptOutcome(false, true, candidate, validation, validation.preview(), null);
            }
            return new AttemptOutcome(false, false, candidate, validation, validation.preview(), validation.errorMessage());
        } catch (InvalidAiCandidateException ex) {
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            return new AttemptOutcome(false, false, null, null, null, msg);
        }
    }

    private record ClaimedReportContext(
        String senderHeader,
        String maskedBody,
        String failureReason,
        List<ExistingRuleSummary> matchingExistingRules,
        List<ParserRuleEntity> allActiveRules
    ) {
    }

    private record AttemptOutcome(
        boolean empty,
        boolean valid,
        CandidateRuleDto candidate,
        AutoPublishValidationResult validation,
        AiCandidatePreview preview,
        String error
    ) {
    }
}

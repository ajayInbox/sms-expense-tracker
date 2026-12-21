package com.finance.mvp;

import com.finance.mvp.auth.AuthDtos.AuthResponse;
import com.finance.mvp.auth.AuthDtos.LoginRequest;
import com.finance.mvp.auth.AuthDtos.RegisterRequest;
import com.finance.mvp.common.ApiError;
import com.finance.mvp.rules.ParserRuleEntity;
import com.finance.mvp.rules.ParserRuleRepository;
import com.finance.mvp.rules.RuleDtos.ParserRuleDto;
import com.finance.mvp.rules.RuleDtos.RulesSyncResponse;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportRequest;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportResponse;
import com.finance.mvp.rules.RuleDtos.UnparsedReportDto;
import com.finance.mvp.rules.RuleDtos.VerifyFailedRequest;
import com.finance.mvp.rules.RuleDtos.VerifyFailedResponse;
import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import com.finance.mvp.rules.RuleEnums.RuleSource;
import com.finance.mvp.rules.RuleEnums.RuleTier;
import com.finance.mvp.rules.RuleSuggestionProvider;
import com.finance.mvp.rules.RuleSuggestionProvider.CandidateRuleDto;
import com.finance.mvp.rules.RuleSuggestionProvider.InvalidAiCandidateException;
import com.finance.mvp.rules.RuleSuggestionProvider.RuleSuggestionContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@TestPropertySource(properties = {
    "app.ai.enabled=true",
    "app.ai.auto-activate=true",
    "app.ai.verify-failure-disable-threshold=2",
    "app.ai.max-daily-calls=50"
})
class AiRuleGenerationIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ParserRuleRepository parserRuleRepository;

    @MockitoBean
    private RuleSuggestionProvider ruleSuggestionProvider;

    private HttpHeaders registerAndAuthUser() {
        String email = "ai-user-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
            "/api/v1/auth/register",
            new RegisterRequest(email, "Password123!", "AI Test User"),
            AuthResponse.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(resp.getBody().accessToken());
        return headers;
    }

    private HttpHeaders loginAsAdmin() {
        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
            "/api/v1/auth/login",
            new LoginRequest("admin@financetracker.local", "AdminPass123!"),
            AuthResponse.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(resp.getBody().accessToken());
        return headers;
    }

    @Test
    void asyncAiRuleGenerationActivatesValidRuleAndVerifyFailedCircuitBreakerDisablesIt() {
        HttpHeaders userHeaders = registerAndAuthUser();
        HttpHeaders adminHeaders = loginAsAdmin();

        String masked = "Kotak transfer Rs.8,888.88 from A/c XX0000 to merchant@upi on 11-Jan-25 Ref 999999999999";
        String bodyPattern = "(?i)kotak\\s+transfer\\s+(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+from\\s+a/c\\s+(?:x+|\\*+)(?P<last4>\\d{4})\\s+to\\s+(?P<merchant>[a-z0-9._@-]+)";

        when(ruleSuggestionProvider.suggestRule(any())).thenReturn(Optional.of(
            new CandidateRuleDto(
                "kotak_transfer_v1",
                "KOTAK",
                RuleTier.UPI,
                "(?i).*KOTAK.*",
                bodyPattern,
                "DEBIT",
                InstrumentType.UPI,
                10,
                "Valid Kotak transfer rule"
            )
        ));

        ResponseEntity<SubmitUnparsedReportResponse> submitResp = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", masked, "NO_MATCHING_RULE", 18L), userHeaders),
            SubmitUnparsedReportResponse.class
        );
        assertThat(submitResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        UUID reportId = submitResp.getBody().reportId();

        awaitUntil(Duration.ofSeconds(10), () -> {
            String status = jdbcTemplate.queryForObject(
                "SELECT status FROM unparsed_sms_reports WHERE id = ?", String.class, reportId
            );
            assertThat(status).isEqualTo(ReportStatus.AI_RULE_ACTIVE.name());
        });

        String resolvedRuleKey = jdbcTemplate.queryForObject(
            "SELECT resolved_rule_key FROM unparsed_sms_reports WHERE id = ?", String.class, reportId
        );
        assertThat(resolvedRuleKey).startsWith("ai_");

        ParserRuleEntity createdRule = parserRuleRepository.findById(resolvedRuleKey).orElseThrow();
        assertThat(createdRule.getRuleSource()).isEqualTo(RuleSource.AI);
        assertThat(createdRule.getPriority()).isEqualTo(40);
        assertThat(createdRule.isActive()).isTrue();

        ResponseEntity<RulesSyncResponse> rulesResp = restTemplate.exchange(
            "/api/v1/rules?sinceVersion=0",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            RulesSyncResponse.class
        );
        assertThat(rulesResp.getBody().rules())
            .anyMatch(r -> r.ruleKey().equals(resolvedRuleKey) && r.isActive() && r.ruleSource() == RuleSource.AI);

        // First verify-failed by user1: escalates report to NEEDS_ADMIN_REVIEW, increments failure count to 1 (still active)
        ResponseEntity<VerifyFailedResponse> vf1 = restTemplate.exchange(
            "/api/v1/unparsed-reports/" + reportId + "/verify-failed",
            HttpMethod.POST,
            new HttpEntity<>(new VerifyFailedRequest(resolvedRuleKey, createdRule.getVersion(), "NO_MATCHING_RULE"), userHeaders),
            VerifyFailedResponse.class
        );
        assertThat(vf1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(vf1.getBody().status()).isEqualTo(ReportStatus.NEEDS_ADMIN_REVIEW);
        assertThat(vf1.getBody().clientVerifyFailures()).isEqualTo(1);
        assertThat(vf1.getBody().deactivatedRuleKey()).isNull();

        // Duplicate verify-failed by the SAME user1: deduplicated (does NOT increment or deactivate)
        ResponseEntity<VerifyFailedResponse> vf1Dup = restTemplate.exchange(
            "/api/v1/unparsed-reports/" + reportId + "/verify-failed",
            HttpMethod.POST,
            new HttpEntity<>(new VerifyFailedRequest(resolvedRuleKey, createdRule.getVersion(), "AMOUNT_PARSE_FAILED"), userHeaders),
            VerifyFailedResponse.class
        );
        assertThat(vf1Dup.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(vf1Dup.getBody().clientVerifyFailures()).isEqualTo(1);
        assertThat(vf1Dup.getBody().deactivatedRuleKey()).isNull();
        assertThat(parserRuleRepository.findById(resolvedRuleKey).orElseThrow().isActive()).isTrue();

        // Second verify-failed by a DISTINCT user2: crosses threshold=2 and auto-deactivates the AI rule
        HttpHeaders user2Headers = registerAndAuthUser();
        ResponseEntity<VerifyFailedResponse> vf2 = restTemplate.exchange(
            "/api/v1/unparsed-reports/" + reportId + "/verify-failed",
            HttpMethod.POST,
            new HttpEntity<>(new VerifyFailedRequest(resolvedRuleKey, createdRule.getVersion(), "AMOUNT_PARSE_FAILED"), user2Headers),
            VerifyFailedResponse.class
        );
        assertThat(vf2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(vf2.getBody().deactivatedRuleKey()).isEqualTo(resolvedRuleKey);

        ParserRuleEntity disabledRule = parserRuleRepository.findById(resolvedRuleKey).orElseThrow();
        assertThat(disabledRule.isActive()).isFalse();
        assertThat(disabledRule.getVerifyFailureCount()).isEqualTo(2);
        assertThat(disabledRule.getVersion()).isGreaterThan(createdRule.getVersion());

        ResponseEntity<List<UnparsedReportDto>> adminNeedsReview = restTemplate.exchange(
            "/api/v1/admin/unparsed-reports?status=NEEDS_ADMIN_REVIEW",
            HttpMethod.GET,
            new HttpEntity<>(adminHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(adminNeedsReview.getBody())
            .anyMatch(r -> r.id().equals(reportId) && r.clientVerifyFailures() == 2 && r.aiCandidate() != null);
    }

    @Test
    void overfittedAndBroadAiCandidatesEscalateToNeedsAdminReviewWithCandidatePreserved() {
        HttpHeaders userHeaders = registerAndAuthUser();
        HttpHeaders adminHeaders = loginAsAdmin();

        String masked = "Kotak pay Rs.888.88 from XX0000 to merchant@upi on 11-Jan-25";
        when(ruleSuggestionProvider.suggestRule(any())).thenReturn(Optional.of(
            new CandidateRuleDto(
                "kotak_bad_overfit",
                "KOTAK",
                RuleTier.UPI,
                ".*",
                "(?i)kotak\\s+pay\\s+rs\\.(?P<amount>888\\.88)\\s+from\\s+xx0000\\s+to\\s+(?P<merchant>merchant@upi)",
                "DEBIT",
                InstrumentType.UPI,
                40,
                "Overfitted and broad"
            )
        ));

        ResponseEntity<SubmitUnparsedReportResponse> submitResp = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", masked, "NO_MATCHING_RULE", 18L), userHeaders),
            SubmitUnparsedReportResponse.class
        );
        assertThat(submitResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        UUID reportId = submitResp.getBody().reportId();

        awaitUntil(Duration.ofSeconds(10), () -> {
            String status = jdbcTemplate.queryForObject(
                "SELECT status FROM unparsed_sms_reports WHERE id = ?", String.class, reportId
            );
            assertThat(status).isEqualTo(ReportStatus.NEEDS_ADMIN_REVIEW.name());
        });

        ResponseEntity<List<UnparsedReportDto>> reviewQueue = restTemplate.exchange(
            "/api/v1/admin/unparsed-reports?status=NEEDS_ADMIN_REVIEW",
            HttpMethod.GET,
            new HttpEntity<>(adminHeaders),
            new ParameterizedTypeReference<>() {}
        );
        UnparsedReportDto dto = reviewQueue.getBody().stream()
            .filter(r -> r.id().equals(reportId))
            .findFirst()
            .orElseThrow();
        assertThat(dto.aiAttempts()).isEqualTo(2); // Initial attempt + 1 self-correction retry
        assertThat(dto.aiLastError()).isNotBlank();
        assertThat(dto.aiCandidate()).isNotNull();
        assertThat(dto.aiCandidate().ruleKey()).isEqualTo("ai_kotak_bad_overfit");

        // Admin retry-ai with a valid candidate succeeds and activates the rule
        when(ruleSuggestionProvider.suggestRule(any())).thenReturn(Optional.of(
            new CandidateRuleDto(
                "kotak_pay_fixed_v1",
                "KOTAK",
                RuleTier.UPI,
                "(?i).*KOTAK.*",
                "(?i)kotak\\s+pay\\s+(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+from\\s+(?:x+|\\*+)(?P<last4>\\d{4})\\s+to\\s+(?P<merchant>[a-z0-9._@-]+)",
                "DEBIT",
                InstrumentType.UPI,
                40,
                "Fixed Kotak pay rule"
            )
        ));
        ResponseEntity<UnparsedReportDto> retryResp = restTemplate.exchange(
            "/api/v1/admin/unparsed-reports/" + reportId + "/retry-ai",
            HttpMethod.POST,
            new HttpEntity<>(adminHeaders),
            UnparsedReportDto.class
        );
        assertThat(retryResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        awaitUntil(Duration.ofSeconds(10), () -> {
            String status = jdbcTemplate.queryForObject(
                "SELECT status FROM unparsed_sms_reports WHERE id = ?", String.class, reportId
            );
            assertThat(status).isEqualTo(ReportStatus.AI_RULE_ACTIVE.name());
        });
    }

    @Test
    void retriesWithPreviousErrorWhenAttempt1ThrowsInvalidCandidateException() {
        HttpHeaders userHeaders = registerAndAuthUser();

        String masked = "Kotak debitcard Rs.8,888.88 from A/c XX0000 at Store on 11-Jan-25 Ref 999999999999";
        String bodyPattern = "(?i)kotak\\s+debitcard\\s+(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+from\\s+a/c\\s+(?:x+|\\*+)(?P<last4>\\d{4})\\s+at\\s+(?P<merchant>[a-z0-9._-]+)";

        when(ruleSuggestionProvider.suggestRule(any()))
            .thenThrow(new InvalidAiCandidateException("Invalid instrumentType 'DEBIT_CARD'; expected one of [BANK_ACCOUNT, CREDIT_CARD, UPI, WALLET]"))
            .thenReturn(Optional.of(
                new CandidateRuleDto(
                    "kotak_debitcard_retry_v1",
                    "KOTAK",
                    RuleTier.BANK_TEMPLATE,
                    "(?i).*KOTAK.*",
                    bodyPattern,
                    "DEBIT",
                    InstrumentType.BANK_ACCOUNT,
                    40,
                    "Fixed enum on retry"
                )
            ));

        ResponseEntity<SubmitUnparsedReportResponse> submitResp = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", masked, "NO_MATCHING_RULE", 18L), userHeaders),
            SubmitUnparsedReportResponse.class
        );
        assertThat(submitResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        UUID reportId = submitResp.getBody().reportId();

        awaitUntil(Duration.ofSeconds(10), () -> {
            String status = jdbcTemplate.queryForObject(
                "SELECT status FROM unparsed_sms_reports WHERE id = ?", String.class, reportId
            );
            assertThat(status).isEqualTo(ReportStatus.AI_RULE_ACTIVE.name());
        });

        Integer attempts = jdbcTemplate.queryForObject(
            "SELECT ai_attempts FROM unparsed_sms_reports WHERE id = ?", Integer.class, reportId
        );
        assertThat(attempts).isEqualTo(2);

        org.mockito.ArgumentCaptor<RuleSuggestionContext> ctxCaptor = org.mockito.ArgumentCaptor.forClass(RuleSuggestionContext.class);
        verify(ruleSuggestionProvider, times(2)).suggestRule(ctxCaptor.capture());
        List<RuleSuggestionContext> calls = ctxCaptor.getAllValues();
        assertThat(calls.get(0).previousCandidateError()).isNull();
        assertThat(calls.get(1).previousCandidateError()).contains("DEBIT_CARD");
    }

    @Test
    void enforcesDbBackedDailyReportQuotaAndBodyLengthLimit() {
        HttpHeaders userHeaders = registerAndAuthUser();
        when(ruleSuggestionProvider.suggestRule(any())).thenReturn(Optional.empty());

        // Oversized body (> 600 chars) rejected before persistence
        String oversized = "Rs.888.88 debited " + "a".repeat(600);
        ResponseEntity<ApiError> tooLongResp = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", oversized, "NO_MATCHING_RULE", 18L), userHeaders),
            ApiError.class
        );
        assertThat(tooLongResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        for (int i = 0; i < 20; i++) {
            ResponseEntity<SubmitUnparsedReportResponse> okResp = restTemplate.exchange(
                "/api/v1/unparsed-reports",
                HttpMethod.POST,
                new HttpEntity<>(
                    new SubmitUnparsedReportRequest("JD-KOTAKB-S", "Kotak debit #" + i + " Rs.888.88 at Store", "NO_MATCHING_RULE", 18L),
                    userHeaders
                ),
                SubmitUnparsedReportResponse.class
            );
            assertThat(okResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        }

        ResponseEntity<ApiError> quotaExceeded = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(
                new SubmitUnparsedReportRequest("JD-KOTAKB-S", "Kotak debit #21 Rs.888.88 at Store", "NO_MATCHING_RULE", 18L),
                userHeaders
            ),
            ApiError.class
        );
        assertThat(quotaExceeded.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(quotaExceeded.getBody().code()).isEqualTo("RATE_LIMIT_EXCEEDED");

        // Drain async workers before test cleanup
        awaitUntil(Duration.ofSeconds(10), () -> {
            Integer pending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM unparsed_sms_reports WHERE status IN ('OPEN', 'AI_GENERATING')",
                Integer.class
            );
            assertThat(pending).isZero();
        });
    }

    @Test
    void verifyFailedRejectsMismatchedRuleKeyAndNonAiResolvedReports() {
        HttpHeaders userHeaders = registerAndAuthUser();
        HttpHeaders otherUserHeaders = registerAndAuthUser();

        // Report A gets an active AI rule
        String maskedA = "Kotak authz A Rs.8,888.88 from A/c XX0000 to merchant@upi on 11-Jan-25";
        when(ruleSuggestionProvider.suggestRule(any())).thenReturn(Optional.of(
            new CandidateRuleDto(
                "kotak_authz_a_v1",
                "KOTAK",
                RuleTier.UPI,
                "(?i).*KOTAK.*",
                "(?i)kotak\\s+authz\\s+a\\s+(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+from\\s+a/c\\s+(?:x+|\\*+)(?P<last4>\\d{4})\\s+to\\s+(?P<merchant>[a-z0-9._@-]+)",
                "DEBIT",
                InstrumentType.UPI,
                10,
                "Authz test rule A"
            )
        ));
        UUID reportA = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", maskedA, "NO_MATCHING_RULE", 18L), userHeaders),
            SubmitUnparsedReportResponse.class
        ).getBody().reportId();

        awaitUntil(Duration.ofSeconds(10), () -> {
            String status = jdbcTemplate.queryForObject(
                "SELECT status FROM unparsed_sms_reports WHERE id = ?", String.class, reportA
            );
            assertThat(status).isEqualTo(ReportStatus.AI_RULE_ACTIVE.name());
        });
        String ruleKeyA = jdbcTemplate.queryForObject(
            "SELECT resolved_rule_key FROM unparsed_sms_reports WHERE id = ?", String.class, reportA
        );

        // Attempting to target a different ruleKey via reportA is rejected
        ResponseEntity<ApiError> mismatchResp = restTemplate.exchange(
            "/api/v1/unparsed-reports/" + reportA + "/verify-failed",
            HttpMethod.POST,
            new HttpEntity<>(new VerifyFailedRequest("ai_some_other_rule", 18L, "NO_MATCHING_RULE"), otherUserHeaders),
            ApiError.class
        );
        assertThat(mismatchResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(mismatchResp.getBody().code()).isEqualTo("RULE_KEY_MISMATCH");

        // Report B has no AI rule (escalated to NEEDS_ADMIN_REVIEW with resolved_rule_key = NULL)
        when(ruleSuggestionProvider.suggestRule(any())).thenReturn(Optional.empty());
        UUID reportB = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", "Kotak authz B Rs.8,888.88 at Store", "NO_MATCHING_RULE", 18L), userHeaders),
            SubmitUnparsedReportResponse.class
        ).getBody().reportId();
        awaitUntil(Duration.ofSeconds(10), () -> {
            String status = jdbcTemplate.queryForObject(
                "SELECT status FROM unparsed_sms_reports WHERE id = ?", String.class, reportB
            );
            assertThat(status).isEqualTo(ReportStatus.NEEDS_ADMIN_REVIEW.name());
        });

        // Attempting to disable ruleKeyA using unrelated reportB is rejected
        ResponseEntity<ApiError> noRuleResp = restTemplate.exchange(
            "/api/v1/unparsed-reports/" + reportB + "/verify-failed",
            HttpMethod.POST,
            new HttpEntity<>(new VerifyFailedRequest(ruleKeyA, 18L, "NO_MATCHING_RULE"), otherUserHeaders),
            ApiError.class
        );
        assertThat(noRuleResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(noRuleResp.getBody().code()).isEqualTo("REPORT_HAS_NO_ACTIVE_AI_RULE");
        assertThat(parserRuleRepository.findById(ruleKeyA).orElseThrow().isActive()).isTrue();
    }

    private static void awaitUntil(Duration timeout, Runnable assertion) {
        Instant deadline = Instant.now().plus(timeout);
        AssertionError lastError = null;
        while (Instant.now().isBefore(deadline)) {
            try {
                assertion.run();
                return;
            } catch (AssertionError ex) {
                lastError = ex;
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("Interrupted while awaiting async condition", ie);
                }
            }
        }
        if (lastError != null) {
            throw lastError;
        }
        assertion.run();
    }
}

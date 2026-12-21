package com.finance.mvp;

import com.finance.mvp.auth.AuthDtos.AuthResponse;
import com.finance.mvp.auth.AuthDtos.RefreshRequest;
import com.finance.mvp.auth.AuthDtos.RefreshResponse;
import com.finance.mvp.auth.AuthDtos.RegisterRequest;
import com.finance.mvp.common.ApiError;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchItemRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchResponse;
import com.finance.mvp.expense.ExpenseEnums.ExpenseDirection;
import com.finance.mvp.expense.ExpenseEnums.ExpenseSource;
import com.finance.mvp.expense.ExpenseEnums.ExpenseStatus;
import com.finance.mvp.expense.ExpenseEnums.ParseConfidence;
import com.finance.mvp.rules.AiRuleGenerationService;
import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import com.finance.mvp.rules.RuleEnums.RuleTier;
import com.finance.mvp.rules.RuleSuggestionProvider.CandidateRuleDto;
import com.finance.mvp.rules.RuleValidationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class P1BackendHardeningIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AiRuleGenerationService aiRuleGenerationService;

    @Autowired
    private RuleValidationService ruleValidationService;

    private AuthResponse registerUser() {
        String email = "p1-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
            "/api/v1/auth/register",
            new RegisterRequest(email, "Password123!", "P1 User"),
            AuthResponse.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return resp.getBody();
    }

    @Test
    void longMerchantWithRememberMerchantCategoryDoesNotCrashBatch() {
        AuthResponse auth = registerUser();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(auth.accessToken());

        String longMerchant = "M".repeat(145);
        UUID expenseId = UUID.randomUUID();
        ExpenseBatchItemRequest item = new ExpenseBatchItemRequest(
            expenseId,
            "fp-" + expenseId,
            ExpenseStatus.CONFIRMED,
            ExpenseSource.MANUAL,
            12500L,
            "INR",
            ExpenseDirection.DEBIT,
            longMerchant,
            "UPI",
            "1234",
            "cat_food",
            Instant.now(),
            null,
            ParseConfidence.HIGH,
            null,
            true
        );

        ResponseEntity<ExpenseBatchResponse> resp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(List.of(item)), headers),
            ExpenseBatchResponse.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().createdIds()).containsExactly(expenseId);
        assertThat(resp.getBody().errors()).isEmpty();
    }

    @Test
    void refreshTokenReuseRevokesActiveSessionTokens() {
        AuthResponse auth = registerUser();
        String originalRefresh = auth.refreshToken();

        ResponseEntity<RefreshResponse> firstRefresh = restTemplate.postForEntity(
            "/api/v1/auth/refresh",
            new RefreshRequest(originalRefresh),
            RefreshResponse.class
        );
        assertThat(firstRefresh.getStatusCode()).isEqualTo(HttpStatus.OK);
        String rotatedRefresh = firstRefresh.getBody().refreshToken();

        // Reuse the already-revoked original token -> must trigger breach containment
        ResponseEntity<ApiError> replayResp = restTemplate.postForEntity(
            "/api/v1/auth/refresh",
            new RefreshRequest(originalRefresh),
            ApiError.class
        );
        assertThat(replayResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // The rotated token must now also be revoked
        ResponseEntity<ApiError> followUp = restTemplate.postForEntity(
            "/api/v1/auth/refresh",
            new RefreshRequest(rotatedRefresh),
            ApiError.class
        );
        assertThat(followUp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void globalExceptionHandlerMapsTypeMismatchMethodNotAllowedAndNotFoundTo4xx() {
        AuthResponse auth = registerUser();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(auth.accessToken());

        ResponseEntity<ApiError> badUuid = restTemplate.exchange(
            "/api/v1/expenses/not-a-uuid",
            HttpMethod.DELETE,
            new HttpEntity<>(headers),
            ApiError.class
        );
        assertThat(badUuid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badUuid.getBody().code()).isEqualTo("INVALID_PARAMETER");

        ResponseEntity<ApiError> wrongMethod = restTemplate.exchange(
            "/api/v1/health",
            HttpMethod.DELETE,
            HttpEntity.EMPTY,
            ApiError.class
        );
        assertThat(wrongMethod.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);

        ResponseEntity<ApiError> notFound = restTemplate.exchange(
            "/api/v1/does-not-exist",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            ApiError.class
        );
        assertThat(notFound.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void recoversStuckAiGeneratingReportAndRejectsInvalidDirectionDefault() {
        UUID reportId = UUID.randomUUID();
        jdbcTemplate.update(
            """
            INSERT INTO unparsed_sms_reports (
                id, template_hash, sender_header, masked_body, failure_reason,
                client_rules_version, occurrence_count, status, first_reported_at, last_reported_at
            ) VALUES (?, ?, 'JD-KOTAKB-S', 'Kotak paid Rs.888 at Store', 'NO_MATCHING_RULE',
                18, 1, 'AI_GENERATING', NOW() - INTERVAL '20 minutes', NOW() - INTERVAL '20 minutes')
            """,
            reportId,
            "hash-" + reportId
        );

        aiRuleGenerationService.recoverStuckGeneratingReports();

        String status = jdbcTemplate.queryForObject(
            "SELECT status FROM unparsed_sms_reports WHERE id = ?", String.class, reportId
        );
        assertThat(status).isEqualTo(ReportStatus.NEEDS_ADMIN_REVIEW.name());

        CandidateRuleDto badDirCandidate = new CandidateRuleDto(
            "kotak_bad_dir_v1",
            "KOTAK",
            RuleTier.UPI,
            "(?i).*KOTAK.*",
            "(?i)paid\\s+rs\\.(?P<amount>[0-9]+)\\s+at\\s+(?P<merchant>[a-z]+)",
            "DEBIT_TRANSACTION",
            InstrumentType.UPI,
            40,
            "Bad direction"
        );
        var result = ruleValidationService.validateForAutoPublish(
            badDirCandidate, "JD-KOTAKB-S", "Kotak paid Rs.888 at Store", List.of()
        );
        assertThat(result.valid()).isFalse();
        assertThat(result.errorMessage()).contains("directionDefault");
    }
}

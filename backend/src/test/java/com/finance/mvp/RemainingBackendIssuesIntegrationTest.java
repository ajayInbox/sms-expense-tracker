package com.finance.mvp;

import com.finance.mvp.auth.AuthDtos.AuthResponse;
import com.finance.mvp.auth.AuthDtos.RegisterRequest;
import com.finance.mvp.common.ApiError;
import com.finance.mvp.common.PageResponse;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchItemRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchResponse;
import com.finance.mvp.expense.ExpenseDtos.ExpenseDto;
import com.finance.mvp.expense.ExpenseEnums.ExpenseDirection;
import com.finance.mvp.expense.ExpenseEnums.ExpenseSource;
import com.finance.mvp.expense.ExpenseEnums.ExpenseStatus;
import com.finance.mvp.expense.ExpenseEnums.ParseConfidence;
import com.finance.mvp.rules.AiProperties;
import com.finance.mvp.rules.RuleDtos.RulesSyncResponse;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportRequest;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportResponse;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import com.finance.mvp.rules.RuleValidationService;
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

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RemainingBackendIssuesIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RuleValidationService ruleValidationService;

    private HttpHeaders registerUser() {
        String email = "rem-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
            "/api/v1/auth/register",
            new RegisterRequest(email, "Password123!", "Rem User"),
            AuthResponse.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(resp.getBody().accessToken());
        return headers;
    }

    @Test
    void seededCreditRulesArePresentAndMonthFilterSupportsTimezoneParam() {
        HttpHeaders headers = registerUser();

        // #48: Credit rules seeded on backend
        ResponseEntity<RulesSyncResponse> rulesResp = restTemplate.exchange(
            "/api/v1/rules?sinceVersion=0",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            RulesSyncResponse.class
        );
        assertThat(rulesResp.getBody().rules())
            .extracting(r -> r.ruleKey())
            .contains("generic_bank_credit_v1", "generic_credit_fallback_v1");

        // #60: 2026-12-01 01:00 IST == 2026-11-30 19:30 UTC
        UUID expId = UUID.randomUUID();
        ExpenseBatchItemRequest item = new ExpenseBatchItemRequest(
            expId,
            "fp-" + expId,
            ExpenseStatus.CONFIRMED,
            ExpenseSource.MANUAL,
            9900L,
            "INR",
            ExpenseDirection.DEBIT,
            "Late Night Cafe",
            "UPI",
            "1234",
            "cat_food",
            Instant.parse("2026-11-30T19:30:00Z"),
            null,
            ParseConfidence.HIGH,
            null,
            false
        );
        ResponseEntity<ExpenseBatchResponse> batchResp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(List.of(item)), headers),
            ExpenseBatchResponse.class
        );
        assertThat(batchResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Default UTC puts it in 2026-11, not 2026-12
        ResponseEntity<PageResponse<ExpenseDto>> decUtc = restTemplate.exchange(
            "/api/v1/expenses?month=2026-12",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(decUtc.getBody().items()).isEmpty();

        // tz=Asia/Kolkata puts it in 2026-12
        ResponseEntity<PageResponse<ExpenseDto>> decIst = restTemplate.exchange(
            "/api/v1/expenses?month=2026-12&tz=Asia/Kolkata",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(decIst.getBody().items()).extracting(ExpenseDto::id).containsExactly(expId);

        // Invalid timezone returns 400
        ResponseEntity<ApiError> badTz = restTemplate.exchange(
            "/api/v1/expenses?month=2026-12&tz=Invalid/Zone",
            HttpMethod.GET,
            new HttpEntity<>(headers),
            ApiError.class
        );
        assertThat(badTz.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badTz.getBody().code()).isEqualTo("INVALID_TIMEZONE");
    }

    @Test
    void reopensIgnoredReportOnNewerClientRulesVersionAndMatchesAiModelAndSingleDigitVariants() {
        HttpHeaders headers = registerUser();

        // #52: re-reporting IGNORED_NOISE template with newer version reopens to NEEDS_ADMIN_REVIEW
        String masked = "Kotak reopen Rs.888.88 from A/c XX0000 at Store";
        ResponseEntity<SubmitUnparsedReportResponse> first = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", masked, "NO_MATCHING_RULE", 18L), headers),
            SubmitUnparsedReportResponse.class
        );
        UUID reportId = first.getBody().reportId();
        jdbcTemplate.update("UPDATE unparsed_sms_reports SET status = 'IGNORED_NOISE' WHERE id = ?", reportId);

        ResponseEntity<SubmitUnparsedReportResponse> second = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", masked, "NO_MATCHING_RULE", 25L), headers),
            SubmitUnparsedReportResponse.class
        );
        assertThat(second.getBody().status()).isEqualTo(ReportStatus.NEEDS_ADMIN_REVIEW);

        // #53: AiProperties default aligns with application.yml & single-digit masked Rs.8 is replaced
        assertThat(new AiProperties().getModel()).isEqualTo("gemini-3.5-flash-lite");
        List<String> variants = ruleValidationService.buildSyntheticVariants("Rs.8 debited from A/c XX0000 to merchant@upi");
        assertThat(variants).isNotEmpty();
        assertThat(variants.get(0)).doesNotContain("Rs.8 ");
    }
}

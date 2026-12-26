package com.finance.mvp;

import com.finance.mvp.auth.AuthDtos.AuthResponse;
import com.finance.mvp.auth.AuthDtos.LoginRequest;
import com.finance.mvp.auth.AuthDtos.RegisterRequest;
import com.finance.mvp.category.CategoryDtos.CategoryDto;
import com.finance.mvp.category.CategoryDtos.CreateCategoryRequest;
import com.finance.mvp.category.CategoryDtos.MerchantRuleDto;
import com.finance.mvp.category.CategoryDtos.UpsertMerchantRuleRequest;
import com.finance.mvp.common.ApiError;
import com.finance.mvp.common.PageResponse;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchItemRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchResponse;
import com.finance.mvp.expense.ExpenseDtos.ExpenseDto;
import com.finance.mvp.expense.ExpenseDtos.PatchExpenseRequest;
import com.finance.mvp.expense.ExpenseEnums.ExpenseDirection;
import com.finance.mvp.expense.ExpenseEnums.ExpenseSource;
import com.finance.mvp.expense.ExpenseEnums.ExpenseStatus;
import com.finance.mvp.expense.ExpenseEnums.ParseConfidence;
import com.finance.mvp.rules.ParserRuleEntity;
import com.finance.mvp.rules.ParserRuleRepository;
import com.finance.mvp.rules.RuleDtos.AdminUpsertRuleRequest;
import com.finance.mvp.rules.RuleDtos.ParserRuleDto;
import com.finance.mvp.rules.RuleDtos.RulesSyncResponse;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportRequest;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportResponse;
import com.finance.mvp.rules.RuleDtos.TestRuleRequest;
import com.finance.mvp.rules.RuleDtos.TestRuleResponse;
import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import com.finance.mvp.rules.RuleEnums.RuleTier;
import com.finance.mvp.rules.RuleSuggestionProvider;
import com.finance.mvp.rules.RuleSuggestionProvider.RuleSuggestionContext;
import com.finance.mvp.rules.RuleValidationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class Phase2CoreApiIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ParserRuleRepository parserRuleRepository;

    @Autowired
    private RuleValidationService ruleValidationService;

    @Autowired
    private RuleSuggestionProvider ruleSuggestionProvider;

    private HttpHeaders registerAndAuthUser() {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
            "/api/v1/auth/register",
            new RegisterRequest(email, "Password123!", "Test User"),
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
    void batchExpenseUploadIsStrictlyIdempotentAndRejectsRawSmsBody() {
        HttpHeaders userHeaders = registerAndAuthUser();

        List<ExpenseBatchItemRequest> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(new ExpenseBatchItemRequest(
                UUID.randomUUID(),
                "fp_" + UUID.randomUUID() + "_" + i,
                ExpenseStatus.DRAFT,
                ExpenseSource.SMS_BACKFILL,
                10000L + i * 100L,
                "INR",
                ExpenseDirection.DEBIT,
                "Swiggy",
                "HDFC ••4821",
                "4821",
                "cat_food",
                Instant.parse("2026-11-26T10:00:00Z").plusSeconds(i * 60L),
                "hdfc_upi_debit_v1",
                ParseConfidence.HIGH,
                null
            ));
        }

        // First upload: 20 created
        ResponseEntity<ExpenseBatchResponse> firstResp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(items), userHeaders),
            ExpenseBatchResponse.class
        );
        assertThat(firstResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(firstResp.getBody()).isNotNull();
        assertThat(firstResp.getBody().createdIds()).hasSize(20);
        assertThat(firstResp.getBody().duplicateIds()).isEmpty();
        assertThat(firstResp.getBody().errors()).isEmpty();

        // Retry same 20 items: 0 created, 20 duplicates, no server ID remapping needed
        ResponseEntity<ExpenseBatchResponse> retryResp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(items), userHeaders),
            ExpenseBatchResponse.class
        );
        assertThat(retryResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retryResp.getBody()).isNotNull();
        assertThat(retryResp.getBody().createdIds()).isEmpty();
        assertThat(retryResp.getBody().duplicateIds()).hasSize(20);
        assertThat(retryResp.getBody().duplicateServerIds()).isEmpty();

        // New UUID with colliding smsFingerprint -> treated as duplicate and mapped to canonical server ID
        UUID collidingId = UUID.randomUUID();
        ExpenseBatchItemRequest collidingItem = new ExpenseBatchItemRequest(
            collidingId,
            items.get(0).smsFingerprint(),
            ExpenseStatus.DRAFT,
            ExpenseSource.SMS_LIVE,
            10000L,
            "INR",
            ExpenseDirection.DEBIT,
            "Swiggy",
            "HDFC ••4821",
            "4821",
            "cat_food",
            Instant.parse("2026-11-26T10:00:03Z"),
            "hdfc_upi_debit_v1",
            ParseConfidence.HIGH,
            null
        );
        ResponseEntity<ExpenseBatchResponse> fpCollisionResp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(List.of(collidingItem)), userHeaders),
            ExpenseBatchResponse.class
        );
        assertThat(fpCollisionResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fpCollisionResp.getBody().createdIds()).isEmpty();
        assertThat(fpCollisionResp.getBody().duplicateIds()).containsExactly(collidingId);
        assertThat(fpCollisionResp.getBody().duplicateServerIds())
            .containsEntry(collidingId, items.get(0).id());

        // Sending rawSmsBody is strictly rejected
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.putAll(userHeaders);
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
        String payloadWithRawSms = """
            {
              "items": [{
                "id": "%s",
                "smsFingerprint": "fp_raw_check",
                "status": "DRAFT",
                "source": "SMS_LIVE",
                "amountPaise": 50000,
                "merchant": "Swiggy",
                "categoryId": "cat_food",
                "occurredAt": "2026-11-26T12:00:00Z",
                "rawSmsBody": "Rs.500 debited secret raw text"
              }]
            }
            """.formatted(UUID.randomUUID());
        ResponseEntity<ApiError> rawReject = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(payloadWithRawSms, jsonHeaders),
            ApiError.class
        );
        assertThat(rawReject.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void expensePatchWithRememberMerchantRuleAndCategoryDeletionReassignment() {
        HttpHeaders userHeaders = registerAndAuthUser();

        // Create custom category
        ResponseEntity<CategoryDto> catResp = restTemplate.exchange(
            "/api/v1/categories",
            HttpMethod.POST,
            new HttpEntity<>(new CreateCategoryRequest("Coffee Runs", "coffee", "#8D6E63"), userHeaders),
            CategoryDto.class
        );
        assertThat(catResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String customCatId = catResp.getBody().id();

        // Deleting system category -> 403 Forbidden
        ResponseEntity<ApiError> sysDelete = restTemplate.exchange(
            "/api/v1/categories/cat_food",
            HttpMethod.DELETE,
            new HttpEntity<>(userHeaders),
            ApiError.class
        );
        assertThat(sysDelete.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // Insert a draft expense
        UUID expenseId = UUID.randomUUID();
        ExpenseBatchItemRequest item = new ExpenseBatchItemRequest(
            expenseId,
            "fp_" + expenseId,
            ExpenseStatus.DRAFT,
            ExpenseSource.SMS_LIVE,
            35000L,
            "INR",
            ExpenseDirection.DEBIT,
            "Blue Tokai",
            "HDFC ••4821",
            "4821",
            "cat_other",
            Instant.parse("2026-11-26T09:30:00Z"),
            "hdfc_upi_debit_v1",
            ParseConfidence.HIGH,
            null
        );
        restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(List.of(item)), userHeaders),
            ExpenseBatchResponse.class
        );

        // Patch expense to CONFIRMED + custom category + rememberMerchantCategory=true
        ResponseEntity<ExpenseDto> patchResp = restTemplate.exchange(
            "/api/v1/expenses/" + expenseId,
            HttpMethod.PATCH,
            new HttpEntity<>(
                new PatchExpenseRequest(ExpenseStatus.CONFIRMED, null, null, null, null, null, customCatId, null, "Morning latte", true),
                userHeaders
            ),
            ExpenseDto.class
        );
        assertThat(patchResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patchResp.getBody().status()).isEqualTo(ExpenseStatus.CONFIRMED);
        assertThat(patchResp.getBody().categoryId()).isEqualTo(customCatId);

        // Verify user merchant rule saved
        ResponseEntity<List<MerchantRuleDto>> merchantRules = restTemplate.exchange(
            "/api/v1/merchant-rules",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(merchantRules.getBody())
            .anyMatch(r -> r.keyword().equals("blue tokai") && r.categoryId().equals(customCatId) && r.isUserOverride());

        // Delete custom category -> expense is reassigned to cat_other
        ResponseEntity<Void> deleteCatResp = restTemplate.exchange(
            "/api/v1/categories/" + customCatId,
            HttpMethod.DELETE,
            new HttpEntity<>(userHeaders),
            Void.class
        );
        assertThat(deleteCatResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        ResponseEntity<PageResponse<ExpenseDto>> expensesAfterCatDelete = restTemplate.exchange(
            "/api/v1/expenses?month=2026-11&status=CONFIRMED",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(expensesAfterCatDelete.getBody().items())
            .anyMatch(e -> e.id().equals(expenseId) && e.categoryId().equals("cat_other"));

        // Soft delete expense -> disappears from default listing, appears with includeDeleted=true
        ResponseEntity<Void> softDeleteResp = restTemplate.exchange(
            "/api/v1/expenses/" + expenseId,
            HttpMethod.DELETE,
            new HttpEntity<>(userHeaders),
            Void.class
        );
        assertThat(softDeleteResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        ResponseEntity<PageResponse<ExpenseDto>> afterSoftDelete = restTemplate.exchange(
            "/api/v1/expenses?month=2026-11",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(afterSoftDelete.getBody().items()).noneMatch(e -> e.id().equals(expenseId));
    }

    @Test
    void batchExpenseUploadWithRememberMerchantCategoryPersistsUserRule() {
        HttpHeaders userHeaders = registerAndAuthUser();
        UUID manualExpenseId = UUID.randomUUID();
        ExpenseBatchItemRequest manualItem = new ExpenseBatchItemRequest(
            manualExpenseId,
            null,
            ExpenseStatus.CONFIRMED,
            ExpenseSource.MANUAL,
            42000L,
            "INR",
            ExpenseDirection.DEBIT,
            "Third Wave Coffee",
            "UPI",
            null,
            "cat_food",
            Instant.parse("2026-11-26T11:00:00Z"),
            null,
            ParseConfidence.HIGH,
            "Cold brew",
            true
        );

        ResponseEntity<ExpenseBatchResponse> batchResp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(List.of(manualItem)), userHeaders),
            ExpenseBatchResponse.class
        );
        assertThat(batchResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(batchResp.getBody().createdIds()).containsExactly(manualExpenseId);

        ResponseEntity<List<MerchantRuleDto>> merchantRules = restTemplate.exchange(
            "/api/v1/merchant-rules",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(merchantRules.getBody())
            .anyMatch(r -> r.keyword().equals("third wave coffee")
                && r.categoryId().equals("cat_food")
                && r.isUserOverride());
    }

    @Test
    void adminRuleValidationRejectsInvalidAndOverlyLooseRulesAndSyncsNewVersion() {
        HttpHeaders userHeaders = registerAndAuthUser();
        HttpHeaders adminHeaders = loginAsAdmin();

        // 0. Seeded V3 rules all pass validation against negative corpus & their samples
        List<ParserRuleEntity> seededRules = parserRuleRepository.findAll();
        for (ParserRuleEntity rule : seededRules) {
            if (rule.isActive()) {
                try {
                    ruleValidationService.validateForPublish(
                        rule.getSenderPattern(),
                        rule.getBodyPattern(),
                        rule.getBankName(),
                        rule.getSampleMaskedSms(),
                        true
                    );
                } catch (Exception ex) {
                    throw new AssertionError("Seeded rule failed validation: " + rule.getRuleKey() + " -> " + ex.getMessage(), ex);
                }
            }
        }
        assertThat(ruleSuggestionProvider.suggestRule(
            new RuleSuggestionContext("JD-KOTAKB-S", "test", "NO_MATCHING_RULE", List.of())
        )).isEmpty();

        // 1. User unparsed report rejects unmasked 10+ digit PII and OTP keywords
        ResponseEntity<ApiError> piiReject = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", "Sent Rs.888.00 Ref 9876543210", "NO_MATCHING_RULE", 10L), userHeaders),
            ApiError.class
        );
        assertThat(piiReject.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        ResponseEntity<ApiError> unmaskedPhoneReject = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("AD-AXISBK-S", "Spent INR 8888 using Axis Bank Credit Card no. XX0000. SMS BLOCK 0000 to +919876543210.", "NO_MATCHING_RULE", 10L), userHeaders),
            ApiError.class
        );
        assertThat(unmaskedPhoneReject.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        ResponseEntity<SubmitUnparsedReportResponse> maskedPhoneAccept = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("AD-AXISBK-S", "Spent INR 8888 using Axis Bank Credit Card no. XX0000 on 11-01-25 21:44:27 IST at Flipkart. Avl limit: INR 88888.88. Not you? SMS BLOCK 0000 to +919999999999.", "NO_MATCHING_RULE", 10L), userHeaders),
            SubmitUnparsedReportResponse.class
        );
        assertThat(maskedPhoneAccept.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);

        ResponseEntity<ApiError> otpReject = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", "123456 is your OTP for Rs.888.00", "NO_MATCHING_RULE", 10L), userHeaders),
            ApiError.class
        );
        assertThat(otpReject.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Spaced phone, formatted card, email, and passcode variants are also rejected
        for (String badBody : List.of(
            "Sent Rs.888.00 call +91 98765 43210",
            "Spent Rs.888.00 on card 4111 1111 1111 1111",
            "Alert for alice@gmail.com Rs.888.00 debited",
            "Your passcode for Rs.888.00 login is 123456"
        )) {
            ResponseEntity<ApiError> reject = restTemplate.exchange(
                "/api/v1/unparsed-reports",
                HttpMethod.POST,
                new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", badBody, "NO_MATCHING_RULE", 10L), userHeaders),
                ApiError.class
            );
            assertThat(reject.getStatusCode())
                .withFailMessage("Expected 422 for body: %s, got %s", badBody, reject.getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }

        // 2. Valid masked report deduplicates and increments occurrenceCount
        String maskedSample = "Sent Rs.8,888.88 from Kotak Bank AC X0000 to merchant@upi on 11-01-25. UPI Ref 999999999999.";
        ResponseEntity<SubmitUnparsedReportResponse> report1 = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", maskedSample, "NO_MATCHING_RULE", 10L), userHeaders),
            SubmitUnparsedReportResponse.class
        );
        assertThat(report1.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(report1.getBody().occurrenceCount()).isEqualTo(1);
        UUID reportId = report1.getBody().reportId();

        ResponseEntity<SubmitUnparsedReportResponse> report2 = restTemplate.exchange(
            "/api/v1/unparsed-reports",
            HttpMethod.POST,
            new HttpEntity<>(new SubmitUnparsedReportRequest("JD-KOTAKB-S", maskedSample, "NO_MATCHING_RULE", 10L), userHeaders),
            SubmitUnparsedReportResponse.class
        );
        assertThat(report2.getBody().reportId()).isEqualTo(reportId);
        assertThat(report2.getBody().occurrenceCount()).isEqualTo(2);

        // 3. Non-admin cannot access /api/v1/admin/**
        ResponseEntity<ApiError> nonAdminForbidden = restTemplate.exchange(
            "/api/v1/admin/unparsed-reports",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            ApiError.class
        );
        assertThat(nonAdminForbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 4. Reject non-RE2 lookahead syntax
        ResponseEntity<ApiError> invalidRe2 = restTemplate.exchange(
            "/api/v1/admin/rules",
            HttpMethod.POST,
            new HttpEntity<>(
                new AdminUpsertRuleRequest(
                    "bad_lookahead_v1", "KOTAK", RuleTier.UPI, "(?i).*KOTAK.*",
                    "(?i)Rs\\.(?P<amount>[0-9,.]+)(?=\\s+from)", "DEBIT", InstrumentType.UPI,
                    10, true, "JD-KOTAKB-S", maskedSample, null
                ),
                adminHeaders
            ),
            ApiError.class
        );
        assertThat(invalidRe2.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(invalidRe2.getBody().code()).isEqualTo("INVALID_REGEX_PATTERN");

        // 5. Reject missing (?P<amount>...)
        ResponseEntity<ApiError> missingAmountGroup = restTemplate.exchange(
            "/api/v1/admin/rules",
            HttpMethod.POST,
            new HttpEntity<>(
                new AdminUpsertRuleRequest(
                    "bad_missing_group_v1", "KOTAK", RuleTier.UPI, "(?i).*KOTAK.*",
                    "(?i)Sent Rs\\.[0-9,.]+", "DEBIT", InstrumentType.UPI,
                    10, true, "JD-KOTAKB-S", maskedSample, null
                ),
                adminHeaders
            ),
            ApiError.class
        );
        assertThat(missingAmountGroup.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 6. Reject overly loose regex matching negative_sms_corpus.json
        ResponseEntity<ApiError> looseRule = restTemplate.exchange(
            "/api/v1/admin/rules",
            HttpMethod.POST,
            new HttpEntity<>(
                new AdminUpsertRuleRequest(
                    "bad_loose_v1", "KOTAK", RuleTier.GENERIC, ".*",
                    "(?i)(?:rs\\.?|inr)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)", "DEBIT", InstrumentType.BANK_ACCOUNT,
                    10, true, "JD-KOTAKB-S", maskedSample, null
                ),
                adminHeaders
            ),
            ApiError.class
        );
        assertThat(looseRule.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(looseRule.getBody().code()).isEqualTo("NEGATIVE_CORPUS_MATCH");

        // 7. Dry-run valid Kotak rule
        String kotakBodyPattern = "(?i)sent\\s+(?:rs\\.?|inr|₹)\\s*(?P<amount>[0-9,]+(?:\\.[0-9]{1,2})?)\\s+from\\s+kotak\\s+bank\\s+ac\\s+(?:x+|\\*+)(?P<last4>\\d{4})\\s+to\\s+(?P<merchant>[a-z0-9._@-]+)";
        ResponseEntity<TestRuleResponse> dryRunResp = restTemplate.exchange(
            "/api/v1/admin/rules/test",
            HttpMethod.POST,
            new HttpEntity<>(new TestRuleRequest("JD-KOTAKB-S", "(?i).*KOTAK.*", kotakBodyPattern, maskedSample), adminHeaders),
            TestRuleResponse.class
        );
        assertThat(dryRunResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(dryRunResp.getBody().validRe2()).isTrue();
        assertThat(dryRunResp.getBody().sampleMatched()).isTrue();
        assertThat(dryRunResp.getBody().extractedAmount()).isEqualTo("8,888.88");
        assertThat(dryRunResp.getBody().extractedMerchant()).isEqualTo("merchant@upi");
        assertThat(dryRunResp.getBody().extractedLast4()).isEqualTo("0000");
        assertThat(dryRunResp.getBody().negativeMatchCount()).isZero();

        // 8. Check current rules version before publish
        ResponseEntity<RulesSyncResponse> beforeSync = restTemplate.exchange(
            "/api/v1/rules?sinceVersion=0",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            RulesSyncResponse.class
        );
        long prevVersion = beforeSync.getBody().latestVersion();

        // 9. Publish valid Kotak rule + resolve the unparsed report
        String ruleKey = "kotak_upi_sent_" + UUID.randomUUID().toString().substring(0, 8);
        ResponseEntity<ParserRuleDto> publishResp = restTemplate.exchange(
            "/api/v1/admin/rules",
            HttpMethod.POST,
            new HttpEntity<>(
                new AdminUpsertRuleRequest(
                    ruleKey, "KOTAK", RuleTier.UPI, "(?i).*KOTAK.*", kotakBodyPattern,
                    "DEBIT", InstrumentType.UPI, 10, true, "JD-KOTAKB-S", maskedSample, reportId
                ),
                adminHeaders
            ),
            ParserRuleDto.class
        );
        assertThat(publishResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(publishResp.getBody().version()).isGreaterThan(prevVersion);

        // 10. Delta sync GET /api/v1/rules?sinceVersion=<prev> returns the newly published rule
        ResponseEntity<RulesSyncResponse> deltaSync = restTemplate.exchange(
            "/api/v1/rules?sinceVersion=" + prevVersion,
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            RulesSyncResponse.class
        );
        assertThat(deltaSync.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(deltaSync.getBody().latestVersion()).isEqualTo(publishResp.getBody().version());
        assertThat(deltaSync.getBody().rules()).extracting(ParserRuleDto::ruleKey).containsExactly(ruleKey);

        // Verify report transitioned to RULE_CREATED
        String reportStatus = jdbcTemplate.queryForObject(
            "SELECT status FROM unparsed_sms_reports WHERE id = ?", String.class, reportId);
        assertThat(reportStatus).isEqualTo(ReportStatus.RULE_CREATED.name());
    }

    @Test
    void incrementalExpenseSyncUsesKeysetCursorWithoutSkippingTiedUpdatedAtRows() {
        HttpHeaders userHeaders = registerAndAuthUser();

        // Batch-insert 5 items in a single transaction so all share the exact same PostgreSQL NOW() updated_at
        List<ExpenseBatchItemRequest> items = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            items.add(new ExpenseBatchItemRequest(
                UUID.randomUUID(),
                "fp_keyset_" + i,
                ExpenseStatus.CONFIRMED,
                ExpenseSource.SMS_LIVE,
                10_000L + i * 100L,
                "INR",
                ExpenseDirection.DEBIT,
                "Merchant " + i,
                "UPI",
                null,
                "cat_food",
                Instant.parse("2026-11-26T10:00:00Z").plusSeconds(i * 60L),
                "hdfc_upi_debit_v1",
                ParseConfidence.HIGH,
                null
            ));
        }
        ResponseEntity<ExpenseBatchResponse> batchResp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(items), userHeaders),
            ExpenseBatchResponse.class
        );
        assertThat(batchResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(batchResp.getBody().createdIds()).hasSize(5);

        // Paginate with size=2 using keyset cursor (updatedSince + afterId)
        List<UUID> pulledIds = new ArrayList<>();
        String nextUpdatedSince = "1970-01-01T00:00:00Z";
        String nextAfterId = null;
        UUID patchedItemId = null;
        int pages = 0;
        while (true) {
            String url = "/api/v1/expenses?updatedSince=" + nextUpdatedSince + "&size=2"
                + (nextAfterId != null ? "&afterId=" + nextAfterId : "");
            ResponseEntity<PageResponse<ExpenseDto>> pageResp = restTemplate.exchange(
                url,
                HttpMethod.GET,
                new HttpEntity<>(userHeaders),
                new ParameterizedTypeReference<>() {}
            );
            assertThat(pageResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            PageResponse<ExpenseDto> body = pageResp.getBody();
            assertThat(body).isNotNull();
            pages++;

            // Simulate concurrent update on first page item while still paginating remaining pages
            if (pages == 1) {
                patchedItemId = body.items().get(0).id();
                restTemplate.exchange(
                    "/api/v1/expenses/" + patchedItemId,
                    HttpMethod.PATCH,
                    new HttpEntity<>(new PatchExpenseRequest(null, null, null, "Updated Merchant 0", null, null, null, null, null, null), userHeaders),
                    ExpenseDto.class
                );
            }

            body.items().forEach(e -> pulledIds.add(e.id()));
            assertThat(body.nextCursor()).contains("|");
            String[] parts = body.nextCursor().split("\\|");
            nextUpdatedSince = parts[0];
            nextAfterId = parts[1];
            if (!body.hasMore()) {
                break;
            }
        }

        // All 5 items must be retrieved cleanly (even with identical updated_at and concurrent PATCH on page 1)
        assertThat(pulledIds).containsAll(items.stream().map(ExpenseBatchItemRequest::id).toList());
        assertThat(pages).isEqualTo(3);

        // Next incremental poll with final cursor returns empty and preserves updatedSince in serverTime
        ResponseEntity<PageResponse<ExpenseDto>> emptyFollowup = restTemplate.exchange(
            "/api/v1/expenses?updatedSince=" + nextUpdatedSince + "&afterId=" + nextAfterId + "&size=2",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(emptyFollowup.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(emptyFollowup.getBody().items()).isEmpty();
        assertThat(emptyFollowup.getBody().hasMore()).isFalse();
        assertThat(emptyFollowup.getBody().nextCursor()).isNull();
        assertThat(emptyFollowup.getBody().serverTime()).isEqualTo(Instant.parse(nextUpdatedSince));
    }

    @Test
    void userMerchantRulesCanBeCreatedUpdatedDeletedAndProtected() {
        HttpHeaders userHeaders = registerAndAuthUser();
        HttpHeaders otherUserHeaders = registerAndAuthUser();

        // Create user override rule
        ResponseEntity<MerchantRuleDto> createResp = restTemplate.exchange(
            "/api/v1/merchant-rules",
            HttpMethod.POST,
            new HttpEntity<>(new UpsertMerchantRuleRequest("  Third Wave Coffee ", "cat_food"), userHeaders),
            MerchantRuleDto.class
        );
        assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        MerchantRuleDto created = createResp.getBody();
        assertThat(created).isNotNull();
        assertThat(created.keyword()).isEqualTo("third wave coffee");
        assertThat(created.categoryId()).isEqualTo("cat_food");
        assertThat(created.isUserOverride()).isTrue();
        assertThat(created.priority()).isEqualTo(10);

        // Update same keyword to another category
        ResponseEntity<MerchantRuleDto> updateResp = restTemplate.exchange(
            "/api/v1/merchant-rules",
            HttpMethod.POST,
            new HttpEntity<>(new UpsertMerchantRuleRequest("third wave coffee", "cat_subscriptions"), userHeaders),
            MerchantRuleDto.class
        );
        assertThat(updateResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updateResp.getBody().id()).isEqualTo(created.id());
        assertThat(updateResp.getBody().categoryId()).isEqualTo("cat_subscriptions");

        // Another user cannot delete it -> 403
        ResponseEntity<ApiError> crossUserDelete = restTemplate.exchange(
            "/api/v1/merchant-rules/" + created.id(),
            HttpMethod.DELETE,
            new HttpEntity<>(otherUserHeaders),
            ApiError.class
        );
        assertThat(crossUserDelete.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // System global rule cannot be deleted -> 403
        ResponseEntity<List<MerchantRuleDto>> rules = restTemplate.exchange(
            "/api/v1/merchant-rules",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            new ParameterizedTypeReference<>() {}
        );
        MerchantRuleDto globalRule = rules.getBody().stream()
            .filter(r -> !r.isUserOverride())
            .findFirst()
            .orElseThrow();
        ResponseEntity<ApiError> deleteGlobal = restTemplate.exchange(
            "/api/v1/merchant-rules/" + globalRule.id(),
            HttpMethod.DELETE,
            new HttpEntity<>(userHeaders),
            ApiError.class
        );
        assertThat(deleteGlobal.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // Owner can delete user rule -> 204
        ResponseEntity<Void> deleteOwn = restTemplate.exchange(
            "/api/v1/merchant-rules/" + created.id(),
            HttpMethod.DELETE,
            new HttpEntity<>(userHeaders),
            Void.class
        );
        assertThat(deleteOwn.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        ResponseEntity<List<MerchantRuleDto>> rulesAfter = restTemplate.exchange(
            "/api/v1/merchant-rules",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(rulesAfter.getBody()).noneMatch(r -> r.id().equals(created.id()));
    }

    @Test
    void supportsTransferExpenseDirectionAcrossBatchPatchAndList() {
        HttpHeaders userHeaders = registerAndAuthUser();
        UUID transferId = UUID.randomUUID();
        UUID debitToTransferId = UUID.randomUUID();

        ExpenseBatchRequest batchReq = new ExpenseBatchRequest(List.of(
            new ExpenseBatchItemRequest(
                transferId,
                null,
                ExpenseStatus.CONFIRMED,
                ExpenseSource.MANUAL,
                250000L,
                "INR",
                ExpenseDirection.TRANSFER,
                "Self Transfer",
                "UPI",
                null,
                "cat_transfers",
                Instant.parse("2026-12-01T10:00:00Z"),
                null,
                ParseConfidence.HIGH,
                "Moved to savings"
            ),
            new ExpenseBatchItemRequest(
                debitToTransferId,
                null,
                ExpenseStatus.CONFIRMED,
                ExpenseSource.MANUAL,
                500000L,
                "INR",
                ExpenseDirection.DEBIT,
                "HDFC Card Bill",
                "Bank",
                null,
                "cat_transfers",
                Instant.parse("2026-12-02T10:00:00Z"),
                null,
                ParseConfidence.HIGH,
                null
            )
        ));

        ResponseEntity<ExpenseBatchResponse> batchResp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(batchReq, userHeaders),
            ExpenseBatchResponse.class
        );
        assertThat(batchResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(batchResp.getBody().createdIds()).containsExactlyInAnyOrder(transferId, debitToTransferId);
        assertThat(batchResp.getBody().errors()).isEmpty();

        ResponseEntity<ExpenseDto> patchResp = restTemplate.exchange(
            "/api/v1/expenses/" + debitToTransferId,
            HttpMethod.PATCH,
            new HttpEntity<>(
                new PatchExpenseRequest(null, null, ExpenseDirection.TRANSFER, null, null, null, null, null, null, null, null),
                userHeaders
            ),
            ExpenseDto.class
        );
        assertThat(patchResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patchResp.getBody().direction()).isEqualTo(ExpenseDirection.TRANSFER);

        ResponseEntity<PageResponse<ExpenseDto>> listResp = restTemplate.exchange(
            "/api/v1/expenses?status=CONFIRMED",
            HttpMethod.GET,
            new HttpEntity<>(userHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().items())
            .filteredOn(e -> e.id().equals(transferId) || e.id().equals(debitToTransferId))
            .hasSize(2)
            .allMatch(e -> e.direction() == ExpenseDirection.TRANSFER);
    }

    @Test
    void transferDirectionHandlesIdempotencyTransitionsValidationSyncAndIsolation() {
        HttpHeaders ownerHeaders = registerAndAuthUser();
        HttpHeaders otherUserHeaders = registerAndAuthUser();
        UUID id = UUID.randomUUID();
        String fingerprint = "fp_transfer_" + UUID.randomUUID();
        Instant occurred = Instant.parse("2026-12-03T09:15:00Z");

        ExpenseBatchItemRequest transferItem = new ExpenseBatchItemRequest(
            id,
            fingerprint,
            ExpenseStatus.CONFIRMED,
            ExpenseSource.SMS_LIVE,
            750000L,
            "INR",
            ExpenseDirection.TRANSFER,
            "Savings Sweep",
            "UPI",
            "1234",
            "cat_transfers",
            occurred,
            null,
            ParseConfidence.HIGH,
            "Initial transfer"
        );

        // Create and re-submit duplicate batch: idempotency must keep TRANSFER
        ResponseEntity<ExpenseBatchResponse> first = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(List.of(transferItem)), ownerHeaders),
            ExpenseBatchResponse.class
        );
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody().createdIds()).containsExactly(id);

        ResponseEntity<ExpenseBatchResponse> dup = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(new ExpenseBatchRequest(List.of(transferItem)), ownerHeaders),
            ExpenseBatchResponse.class
        );
        assertThat(dup.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(dup.getBody().duplicateIds()).containsExactly(id);
        assertThat(dup.getBody().createdIds()).isEmpty();

        // PATCH with direction = null must leave TRANSFER intact
        ResponseEntity<ExpenseDto> patchNotesOnly = restTemplate.exchange(
            "/api/v1/expenses/" + id,
            HttpMethod.PATCH,
            new HttpEntity<>(
                new PatchExpenseRequest(null, null, null, null, null, null, null, null, "Updated note", null, null),
                ownerHeaders
            ),
            ExpenseDto.class
        );
        assertThat(patchNotesOnly.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patchNotesOnly.getBody().direction()).isEqualTo(ExpenseDirection.TRANSFER);
        assertThat(patchNotesOnly.getBody().notes()).isEqualTo("Updated note");

        // Roundtrip TRANSFER -> CREDIT -> DEBIT -> TRANSFER
        for (ExpenseDirection next : List.of(ExpenseDirection.CREDIT, ExpenseDirection.DEBIT, ExpenseDirection.TRANSFER)) {
            ResponseEntity<ExpenseDto> resp = restTemplate.exchange(
                "/api/v1/expenses/" + id,
                HttpMethod.PATCH,
                new HttpEntity<>(
                    new PatchExpenseRequest(null, null, next, null, null, null, null, null, null, null, null),
                    ownerHeaders
                ),
                ExpenseDto.class
            );
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody().direction()).isEqualTo(next);
        }

        // Soft-delete & restore preserves TRANSFER
        ResponseEntity<ExpenseDto> deleted = restTemplate.exchange(
            "/api/v1/expenses/" + id,
            HttpMethod.PATCH,
            new HttpEntity<>(
                new PatchExpenseRequest(null, null, null, null, null, null, null, null, null, null, true),
                ownerHeaders
            ),
            ExpenseDto.class
        );
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(deleted.getBody().deleted()).isTrue();
        assertThat(deleted.getBody().direction()).isEqualTo(ExpenseDirection.TRANSFER);

        ResponseEntity<ExpenseDto> restored = restTemplate.exchange(
            "/api/v1/expenses/" + id,
            HttpMethod.PATCH,
            new HttpEntity<>(
                new PatchExpenseRequest(null, null, null, null, null, null, null, null, null, null, false),
                ownerHeaders
            ),
            ExpenseDto.class
        );
        assertThat(restored.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(restored.getBody().deleted()).isFalse();
        assertThat(restored.getBody().direction()).isEqualTo(ExpenseDirection.TRANSFER);

        // Incremental sync via updatedSince returns TRANSFER
        ResponseEntity<PageResponse<ExpenseDto>> syncResp = restTemplate.exchange(
            "/api/v1/expenses?updatedSince=2020-01-01T00:00:00Z",
            HttpMethod.GET,
            new HttpEntity<>(ownerHeaders),
            new ParameterizedTypeReference<>() {}
        );
        assertThat(syncResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(syncResp.getBody().items())
            .filteredOn(e -> e.id().equals(id))
            .singleElement()
            .satisfies(e -> assertThat(e.direction()).isEqualTo(ExpenseDirection.TRANSFER));

        // Invalid direction value in batch payload is rejected cleanly with 400
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.putAll(ownerHeaders);
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
        String badJson = """
            {"items":[{
              "id":"%s",
              "status":"CONFIRMED",
              "source":"MANUAL",
              "amountPaise":10000,
              "currency":"INR",
              "direction":"INVALID_DIR",
              "merchant":"Test",
              "categoryId":"cat_transfers",
              "occurredAt":"2026-12-03T09:15:00Z",
              "parseConfidence":"HIGH"
            }]}
            """.formatted(UUID.randomUUID());
        ResponseEntity<ApiError> badResp = restTemplate.exchange(
            "/api/v1/expenses/batch",
            HttpMethod.POST,
            new HttpEntity<>(badJson, jsonHeaders),
            ApiError.class
        );
        assertThat(badResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badResp.getBody().code()).isEqualTo("MALFORMED_JSON");

        // Cross-user PATCH on another user's TRANSFER returns 404
        ResponseEntity<ApiError> crossUserPatch = restTemplate.exchange(
            "/api/v1/expenses/" + id,
            HttpMethod.PATCH,
            new HttpEntity<>(
                new PatchExpenseRequest(null, null, ExpenseDirection.DEBIT, null, null, null, null, null, null, null, null),
                otherUserHeaders
            ),
            ApiError.class
        );
        assertThat(crossUserPatch.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}

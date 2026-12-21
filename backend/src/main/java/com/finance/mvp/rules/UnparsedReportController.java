package com.finance.mvp.rules;

import com.finance.mvp.auth.AuthenticatedUser;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportRequest;
import com.finance.mvp.rules.RuleDtos.SubmitUnparsedReportResponse;
import com.finance.mvp.rules.RuleDtos.VerifyFailedRequest;
import com.finance.mvp.rules.RuleDtos.VerifyFailedResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/unparsed-reports")
public class UnparsedReportController {

    private final RuleService ruleService;

    public UnparsedReportController(RuleService ruleService) {
        this.ruleService = ruleService;
    }

    @PostMapping
    public ResponseEntity<SubmitUnparsedReportResponse> submit(
        @AuthenticationPrincipal AuthenticatedUser user,
        @Valid @RequestBody SubmitUnparsedReportRequest request
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ruleService.submitUnparsedReport(user, request));
    }

    @PostMapping("/{id}/verify-failed")
    public ResponseEntity<VerifyFailedResponse> verifyFailed(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @Valid @RequestBody VerifyFailedRequest request
    ) {
        return ResponseEntity.ok(ruleService.reportVerifyFailed(user, id, request));
    }
}

package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleDtos.AdminUpsertRuleRequest;
import com.finance.mvp.rules.RuleDtos.ParserRuleDto;
import com.finance.mvp.rules.RuleDtos.TestRuleRequest;
import com.finance.mvp.rules.RuleDtos.TestRuleResponse;
import com.finance.mvp.rules.RuleDtos.UnparsedReportDto;
import com.finance.mvp.rules.RuleDtos.UpdateReportStatusRequest;
import com.finance.mvp.rules.RuleEnums.ReportStatus;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminRuleController {

    private final RuleService ruleService;

    public AdminRuleController(RuleService ruleService) {
        this.ruleService = ruleService;
    }

    @GetMapping("/unparsed-reports")
    public List<UnparsedReportDto> listReports(@RequestParam(required = false) ReportStatus status) {
        return ruleService.listUnparsedReports(status);
    }

    @PostMapping("/rules/test")
    public TestRuleResponse testRule(@Valid @RequestBody TestRuleRequest request) {
        return ruleService.testRule(request);
    }

    @PostMapping("/rules")
    public ParserRuleDto upsertRule(@Valid @RequestBody AdminUpsertRuleRequest request) {
        return ruleService.upsertRule(request);
    }

    @PatchMapping("/unparsed-reports/{id}")
    public UnparsedReportDto updateReportStatus(
        @PathVariable UUID id,
        @Valid @RequestBody UpdateReportStatusRequest request
    ) {
        return ruleService.updateReportStatus(id, request);
    }

    @PostMapping("/unparsed-reports/{id}/retry-ai")
    public UnparsedReportDto retryAiGeneration(@PathVariable UUID id) {
        return ruleService.retryAiGeneration(id);
    }
}

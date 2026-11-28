package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleDtos.RulesSyncResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rules")
public class RuleController {

    private final RuleService ruleService;

    public RuleController(RuleService ruleService) {
        this.ruleService = ruleService;
    }

    @GetMapping
    public RulesSyncResponse getRules(@RequestParam(defaultValue = "0") long sinceVersion) {
        return ruleService.getRulesSince(sinceVersion);
    }
}

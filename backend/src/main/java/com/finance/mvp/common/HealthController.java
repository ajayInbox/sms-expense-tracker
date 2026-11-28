package com.finance.mvp.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class HealthController {

    private final JdbcTemplate jdbcTemplate;

    public HealthController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/health")
    public HealthResponse health() {
        Long latestVersion = jdbcTemplate.queryForObject(
            "SELECT COALESCE(MAX(version), 0) FROM parser_rules",
            Long.class
        );
        return new HealthResponse("UP", latestVersion != null ? latestVersion : 0L);
    }

    public record HealthResponse(String status, long latestRulesVersion) {
    }
}

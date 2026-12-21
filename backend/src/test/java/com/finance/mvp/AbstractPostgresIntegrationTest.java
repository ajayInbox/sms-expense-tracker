package com.finance.mvp;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class AbstractPostgresIntegrationTest {

    @Autowired
    private JdbcTemplate cleanupJdbcTemplate;

    /**
     * Clean test-generated data before each test so results are deterministic
     * even when tests run against a persistent local database (i.e. when
     * Docker / Testcontainers is unavailable).
     */
    @BeforeEach
    void cleanDatabase() {
        // Order respects FK constraints: children first, then parents.
        cleanupJdbcTemplate.execute("DELETE FROM unparsed_report_verify_failures");
        cleanupJdbcTemplate.execute("UPDATE parser_rules SET source_report_id = NULL WHERE source_report_id IS NOT NULL");
        cleanupJdbcTemplate.execute("DELETE FROM unparsed_sms_reports WHERE resolved_rule_key IS NOT NULL");
        cleanupJdbcTemplate.execute(
            "DELETE FROM parser_rules WHERE rule_key NOT IN (" +
            "'hdfc_upi_debit_v1','hdfc_upi_sent_v1','icici_upi_p2m_debit_v1'," +
            "'icici_upi_credited_debit_v1','sbi_upi_debit_v1','sbi_upi_alt_debit_v1'," +
            "'axis_upi_debit_v1','generic_upi_vpa_debit_v1','hdfc_credit_card_spent_v1'," +
            "'hdfc_account_debit_v1','icici_credit_card_spent_v1','icici_account_debit_v1'," +
            "'sbi_credit_card_spent_v1','sbi_account_debit_v1','axis_credit_card_spent_v1'," +
            "'axis_account_debit_v1','generic_card_spent_v1','generic_debit_fallback_v1'," +
            "'generic_bank_credit_v1','generic_credit_fallback_v1')"
        );
        cleanupJdbcTemplate.execute("DELETE FROM unparsed_sms_reports");
        cleanupJdbcTemplate.execute("DELETE FROM ai_report_usage");
        cleanupJdbcTemplate.execute("DELETE FROM ai_global_usage");
        cleanupJdbcTemplate.execute("TRUNCATE expenses CASCADE");
        cleanupJdbcTemplate.execute("DELETE FROM merchant_category_rules WHERE user_id IS NOT NULL");
        cleanupJdbcTemplate.execute("TRUNCATE refresh_tokens CASCADE");
        cleanupJdbcTemplate.execute("DELETE FROM categories WHERE is_system = FALSE");
        cleanupJdbcTemplate.execute("DELETE FROM users WHERE role != 'ADMIN'");
    }

    private static final boolean DOCKER_AVAILABLE = checkDockerAvailable();
    private static PostgreSQLContainer<?> postgresContainer;

    static {
        if (DOCKER_AVAILABLE) {
            postgresContainer = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("sms_expense_tracker_test")
                .withUsername("postgres")
                .withPassword("postgres");
            postgresContainer.start();
        }
    }

    private static boolean checkDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @DynamicPropertySource
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (DOCKER_AVAILABLE && postgresContainer != null) {
            registry.add("spring.datasource.url", postgresContainer::getJdbcUrl);
            registry.add("spring.datasource.username", postgresContainer::getUsername);
            registry.add("spring.datasource.password", postgresContainer::getPassword);
        } else {
            registry.add("spring.datasource.url", () -> System.getProperty("test.db.url", "jdbc:postgresql://localhost:5432/sms_expense_tracker_test"));
            registry.add("spring.datasource.username", () -> System.getProperty("test.db.user", "postgres"));
            registry.add("spring.datasource.password", () -> System.getProperty("test.db.pass", "postgres"));
        }
    }
}

package com.finance.mvp.expense;

import com.finance.mvp.category.CategoryRepository;
import com.finance.mvp.expense.ExpenseDtos.BatchItemError;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchItemRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchResponse;
import com.finance.mvp.expense.ExpenseEnums.ExpenseDirection;
import com.finance.mvp.expense.ExpenseEnums.ParseConfidence;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
public class ExpenseBatchRepository {

    private static final String INSERT_IDEMPOTENT_SQL = """
        INSERT INTO expenses (
            id, user_id, sms_fingerprint, status, source, amount_paise, currency,
            direction, merchant, payment_instrument, account_last4, category_id,
            occurred_at, parser_rule_key, parse_confidence, notes, deleted, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE, clock_timestamp(), clock_timestamp())
        ON CONFLICT DO NOTHING
        """;

    private static final String UPSERT_MERCHANT_RULE_SQL = """
        INSERT INTO merchant_category_rules (id, user_id, keyword, category_id, priority, updated_at)
        VALUES (?, ?, ?, ?, 10, NOW())
        ON CONFLICT (user_id, keyword) WHERE user_id IS NOT NULL
        DO UPDATE SET category_id = EXCLUDED.category_id, priority = 10, updated_at = NOW()
        """;

    private final JdbcTemplate jdbcTemplate;
    private final CategoryRepository categoryRepository;

    public ExpenseBatchRepository(JdbcTemplate jdbcTemplate, CategoryRepository categoryRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.categoryRepository = categoryRepository;
    }

    @Transactional
    public ExpenseBatchResponse insertBatchIdempotently(UUID userId, List<ExpenseBatchItemRequest> items) {
        List<UUID> createdIds = new ArrayList<>();
        List<UUID> duplicateIds = new ArrayList<>();
        List<BatchItemError> errors = new ArrayList<>();
        Map<UUID, UUID> duplicateServerIds = new LinkedHashMap<>();
        Set<String> accessibleCategoryIds = categoryRepository.findAllAvailableForUser(userId).stream()
            .map(c -> c.getId())
            .collect(Collectors.toSet());

        for (ExpenseBatchItemRequest item : items) {
            if (!accessibleCategoryIds.contains(item.categoryId())) {
                errors.add(new BatchItemError(item.id(), "INVALID_CATEGORY", "Category not found: " + item.categoryId()));
                continue;
            }

            String currency = (item.currency() != null && !item.currency().isBlank())
                ? item.currency().trim().toUpperCase(Locale.ROOT)
                : "INR";
            ExpenseDirection direction = item.direction() != null ? item.direction() : ExpenseDirection.DEBIT;
            ParseConfidence confidence = item.parseConfidence() != null ? item.parseConfidence() : ParseConfidence.HIGH;
            String fingerprint = (item.smsFingerprint() != null && !item.smsFingerprint().isBlank())
                ? item.smsFingerprint().trim()
                : null;

            int inserted = jdbcTemplate.update(
                INSERT_IDEMPOTENT_SQL,
                item.id(),
                userId,
                fingerprint,
                item.status().name(),
                item.source().name(),
                item.amountPaise(),
                currency,
                direction.name(),
                item.merchant().trim(),
                item.paymentInstrument(),
                item.accountLast4(),
                item.categoryId(),
                Timestamp.from(item.occurredAt()),
                item.parserRuleKey(),
                confidence.name(),
                item.notes()
            );

            if (inserted > 0) {
                createdIds.add(item.id());
                if (Boolean.TRUE.equals(item.rememberMerchantCategory())) {
                    upsertUserMerchantRule(userId, item.merchant(), item.categoryId());
                }
            } else {
                UUID existingServerId = findExistingExpenseId(userId, item.id(), fingerprint);
                if (existingServerId != null) {
                    duplicateIds.add(item.id());
                    if (!existingServerId.equals(item.id())) {
                        duplicateServerIds.put(item.id(), existingServerId);
                    }
                } else {
                    errors.add(new BatchItemError(item.id(), "ID_CONFLICT", "Expense ID conflicts with an existing record"));
                }
            }
        }

        return new ExpenseBatchResponse(createdIds, duplicateIds, errors, duplicateServerIds);
    }

    public void upsertUserMerchantRule(UUID userId, String merchant, String categoryId) {
        if (merchant == null) {
            return;
        }
        String keyword = merchant.trim().toLowerCase(Locale.ROOT);
        if (!keyword.isEmpty() && keyword.length() <= 120 && !"unknown merchant".equals(keyword)) {
            jdbcTemplate.update(
                UPSERT_MERCHANT_RULE_SQL,
                UUID.randomUUID(),
                userId,
                keyword,
                categoryId
            );
        }
    }

    private UUID findExistingExpenseId(UUID userId, UUID itemId, String fingerprint) {
        List<UUID> matches = fingerprint != null
            ? jdbcTemplate.query(
                """
                SELECT id FROM expenses
                WHERE user_id = ? AND (id = ? OR sms_fingerprint = ?)
                ORDER BY CASE WHEN id = ? THEN 0 ELSE 1 END
                LIMIT 1
                """,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                userId,
                itemId,
                fingerprint,
                itemId
            )
            : jdbcTemplate.query(
                "SELECT id FROM expenses WHERE user_id = ? AND id = ? LIMIT 1",
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                userId,
                itemId
            );
        return matches.isEmpty() ? null : matches.get(0);
    }
}

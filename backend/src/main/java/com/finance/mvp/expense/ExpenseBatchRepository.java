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
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Repository
public class ExpenseBatchRepository {

    private static final String INSERT_IDEMPOTENT_SQL = """
        INSERT INTO expenses (
            id, user_id, sms_fingerprint, status, source, amount_paise, currency,
            direction, merchant, payment_instrument, account_last4, category_id,
            occurred_at, parser_rule_key, parse_confidence, notes, deleted, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE, NOW(), NOW())
        ON CONFLICT DO NOTHING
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

        for (ExpenseBatchItemRequest item : items) {
            if (!categoryRepository.isAccessibleToUser(item.categoryId(), userId)) {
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
            } else {
                duplicateIds.add(item.id());
            }
        }

        return new ExpenseBatchResponse(createdIds, duplicateIds, errors);
    }
}

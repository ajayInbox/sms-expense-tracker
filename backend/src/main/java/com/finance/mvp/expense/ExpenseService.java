package com.finance.mvp.expense;

import com.finance.mvp.auth.AuthenticatedUser;
import com.finance.mvp.category.CategoryRepository;
import com.finance.mvp.common.ApiException;
import com.finance.mvp.common.PageResponse;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchResponse;
import com.finance.mvp.expense.ExpenseDtos.ExpenseDto;
import com.finance.mvp.expense.ExpenseDtos.PatchExpenseRequest;
import com.finance.mvp.expense.ExpenseEnums.ExpenseStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ExpenseService {

    private static final String UPSERT_MERCHANT_RULE_SQL = """
        INSERT INTO merchant_category_rules (id, user_id, keyword, category_id, priority, updated_at)
        VALUES (?, ?, ?, ?, 10, NOW())
        ON CONFLICT (user_id, keyword) WHERE user_id IS NOT NULL
        DO UPDATE SET category_id = EXCLUDED.category_id, priority = 10, updated_at = NOW()
        """;

    private final ExpenseRepository expenseRepository;
    private final ExpenseBatchRepository expenseBatchRepository;
    private final CategoryRepository categoryRepository;
    private final JdbcTemplate jdbcTemplate;

    public ExpenseService(
        ExpenseRepository expenseRepository,
        ExpenseBatchRepository expenseBatchRepository,
        CategoryRepository categoryRepository,
        JdbcTemplate jdbcTemplate
    ) {
        this.expenseRepository = expenseRepository;
        this.expenseBatchRepository = expenseBatchRepository;
        this.categoryRepository = categoryRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    public ExpenseBatchResponse ingestBatch(AuthenticatedUser user, ExpenseBatchRequest request) {
        return expenseBatchRepository.insertBatchIdempotently(user.userId(), request.items());
    }

    @Transactional(readOnly = true)
    public PageResponse<ExpenseDto> listExpenses(
        AuthenticatedUser user,
        Instant updatedSince,
        String month,
        ExpenseStatus status,
        String categoryId,
        Boolean includeDeleted,
        int page,
        int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 200);
        boolean effectiveIncludeDeleted = includeDeleted != null ? includeDeleted : (updatedSince != null);

        Specification<ExpenseEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("userId"), user.userId()));

            if (!effectiveIncludeDeleted) {
                predicates.add(cb.isFalse(root.get("deleted")));
            }
            if (updatedSince != null) {
                predicates.add(cb.greaterThan(root.get("updatedAt"), updatedSince));
            }
            if (month != null && !month.isBlank()) {
                YearMonth ym = parseYearMonth(month);
                Instant start = ym.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
                Instant end = ym.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
                predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), start));
                predicates.add(cb.lessThan(root.get("occurredAt"), end));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (categoryId != null && !categoryId.isBlank()) {
                predicates.add(cb.equal(root.get("categoryId"), categoryId.trim()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort sort = updatedSince != null
            ? Sort.by(Sort.Direction.ASC, "updatedAt")
            : Sort.by(Sort.Direction.DESC, "occurredAt");

        Page<ExpenseEntity> result = expenseRepository.findAll(spec, PageRequest.of(safePage, safeSize, sort));
        List<ExpenseDto> items = result.getContent().stream().map(ExpenseDto::from).toList();
        return new PageResponse<>(items, Instant.now(), result.hasNext());
    }

    @Transactional
    public ExpenseDto patchExpense(AuthenticatedUser user, UUID expenseId, PatchExpenseRequest request) {
        ExpenseEntity entity = expenseRepository.findByIdAndUserId(expenseId, user.userId())
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EXPENSE_NOT_FOUND", "Expense not found"));

        if (request.status() != null) {
            entity.setStatus(request.status());
        }
        if (request.amountPaise() != null) {
            entity.setAmountPaise(request.amountPaise());
        }
        if (request.direction() != null) {
            entity.setDirection(request.direction());
        }
        if (request.merchant() != null && !request.merchant().isBlank()) {
            entity.setMerchant(request.merchant().trim());
        }
        if (request.paymentInstrument() != null) {
            entity.setPaymentInstrument(request.paymentInstrument().isBlank() ? null : request.paymentInstrument().trim());
        }
        if (request.accountLast4() != null) {
            entity.setAccountLast4(request.accountLast4().isBlank() ? null : request.accountLast4().trim());
        }
        if (request.categoryId() != null && !request.categoryId().isBlank()) {
            String catId = request.categoryId().trim();
            if (!categoryRepository.isAccessibleToUser(catId, user.userId())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORY", "Category not found: " + catId);
            }
            entity.setCategoryId(catId);
        }
        if (request.occurredAt() != null) {
            entity.setOccurredAt(request.occurredAt());
        }
        if (request.notes() != null) {
            entity.setNotes(request.notes().isBlank() ? null : request.notes());
        }

        entity = expenseRepository.saveAndFlush(entity);

        if (Boolean.TRUE.equals(request.rememberMerchantCategory())) {
            String keyword = entity.getMerchant().trim().toLowerCase(Locale.ROOT);
            if (!keyword.isEmpty() && !"unknown merchant".equals(keyword)) {
                jdbcTemplate.update(
                    UPSERT_MERCHANT_RULE_SQL,
                    UUID.randomUUID(),
                    user.userId(),
                    keyword,
                    entity.getCategoryId()
                );
            }
        }

        return ExpenseDto.from(entity);
    }

    @Transactional
    public void softDeleteExpense(AuthenticatedUser user, UUID expenseId) {
        ExpenseEntity entity = expenseRepository.findByIdAndUserId(expenseId, user.userId())
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EXPENSE_NOT_FOUND", "Expense not found"));
        if (!entity.isDeleted()) {
            entity.setDeleted(true);
            expenseRepository.save(entity);
        }
    }

    private YearMonth parseYearMonth(String month) {
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MONTH_FORMAT", "month must be YYYY-MM");
        }
    }
}

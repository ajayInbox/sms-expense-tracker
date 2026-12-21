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
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.DateTimeException;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ExpenseService {

    private static final int MAX_OFFSET_PAGE = 1000;

    private final ExpenseRepository expenseRepository;
    private final ExpenseBatchRepository expenseBatchRepository;
    private final CategoryRepository categoryRepository;
    private final EntityManager entityManager;

    public ExpenseService(
        ExpenseRepository expenseRepository,
        ExpenseBatchRepository expenseBatchRepository,
        CategoryRepository categoryRepository,
        EntityManager entityManager
    ) {
        this.expenseRepository = expenseRepository;
        this.expenseBatchRepository = expenseBatchRepository;
        this.categoryRepository = categoryRepository;
        this.entityManager = entityManager;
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
        return listExpenses(user, updatedSince, null, null, month, null, status, categoryId, includeDeleted, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<ExpenseDto> listExpenses(
        AuthenticatedUser user,
        Instant updatedSince,
        UUID afterId,
        String cursor,
        String month,
        ExpenseStatus status,
        String categoryId,
        Boolean includeDeleted,
        int page,
        int size
    ) {
        return listExpenses(user, updatedSince, afterId, cursor, month, null, status, categoryId, includeDeleted, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<ExpenseDto> listExpenses(
        AuthenticatedUser user,
        Instant updatedSince,
        UUID afterId,
        String cursor,
        String month,
        String tz,
        ExpenseStatus status,
        String categoryId,
        Boolean includeDeleted,
        int page,
        int size
    ) {
        int safePage = Math.min(Math.max(0, page), MAX_OFFSET_PAGE);
        int safeSize = Math.min(Math.max(1, size), 200);
        Instant effectiveUpdatedSince = updatedSince;
        UUID effectiveAfterId = afterId;
        if (cursor != null && !cursor.isBlank()) {
            ParsedCursor parsed = parseCursor(cursor);
            effectiveUpdatedSince = parsed.updatedAt();
            effectiveAfterId = parsed.id();
        }
        boolean useKeyset = effectiveUpdatedSince != null || effectiveAfterId != null;
        boolean effectiveIncludeDeleted = includeDeleted != null ? includeDeleted : useKeyset;
        Instant queryStart = Instant.now();

        final Instant keysetTime = effectiveUpdatedSince;
        final UUID keysetId = effectiveAfterId;

        Specification<ExpenseEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("userId"), user.userId()));

            if (!effectiveIncludeDeleted) {
                predicates.add(cb.isFalse(root.get("deleted")));
            }
            if (keysetTime != null && keysetId != null) {
                predicates.add(cb.or(
                    cb.greaterThan(root.get("updatedAt"), keysetTime),
                    cb.and(
                        cb.equal(root.get("updatedAt"), keysetTime),
                        cb.greaterThan(root.get("id"), keysetId)
                    )
                ));
            } else if (keysetTime != null) {
                predicates.add(cb.greaterThan(root.get("updatedAt"), keysetTime));
            } else if (keysetId != null) {
                predicates.add(cb.greaterThan(root.get("id"), keysetId));
            }
            if (month != null && !month.isBlank()) {
                YearMonth ym = parseYearMonth(month);
                ZoneId zoneId = parseZoneId(tz);
                Instant start = ym.atDay(1).atStartOfDay(zoneId).toInstant();
                Instant end = ym.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant();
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

        if (useKeyset) {
            CriteriaBuilder cb = entityManager.getCriteriaBuilder();
            CriteriaQuery<ExpenseEntity> cq = cb.createQuery(ExpenseEntity.class);
            Root<ExpenseEntity> root = cq.from(ExpenseEntity.class);
            Predicate where = spec.toPredicate(root, cq, cb);
            if (where != null) {
                cq.where(where);
            }
            if (effectiveUpdatedSince == null && effectiveAfterId != null) {
                cq.orderBy(cb.asc(root.get("id")));
            } else {
                cq.orderBy(cb.asc(root.get("updatedAt")), cb.asc(root.get("id")));
            }
            List<ExpenseEntity> fetched = entityManager.createQuery(cq)
                .setMaxResults(safeSize + 1)
                .getResultList();
            boolean hasMore = fetched.size() > safeSize;
            List<ExpenseEntity> slice = hasMore ? fetched.subList(0, safeSize) : fetched;
            List<ExpenseDto> items = slice.stream().map(ExpenseDto::from).toList();
            if (slice.isEmpty()) {
                Instant fallbackTime = effectiveUpdatedSince != null ? effectiveUpdatedSince : queryStart;
                return new PageResponse<>(items, fallbackTime, false, null);
            }
            ExpenseEntity last = slice.get(slice.size() - 1);
            Instant sliceMaxUpdatedAt = last.getUpdatedAt();
            String nextCursor = sliceMaxUpdatedAt.toString() + "|" + last.getId().toString();
            return new PageResponse<>(items, sliceMaxUpdatedAt, hasMore, nextCursor);
        }

        Sort sort = Sort.by(Sort.Direction.DESC, "occurredAt").and(Sort.by(Sort.Direction.DESC, "id"));
        Page<ExpenseEntity> result = expenseRepository.findAll(spec, PageRequest.of(safePage, safeSize, sort));
        List<ExpenseDto> items = result.getContent().stream().map(ExpenseDto::from).toList();
        return new PageResponse<>(items, queryStart, result.hasNext(), null);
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
        if (request.deleted() != null) {
            entity.setDeleted(request.deleted());
        }

        entity = expenseRepository.saveAndFlush(entity);

        if (Boolean.TRUE.equals(request.rememberMerchantCategory())) {
            expenseBatchRepository.upsertUserMerchantRule(user.userId(), entity.getMerchant(), entity.getCategoryId());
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

    private ZoneId parseZoneId(String tz) {
        if (tz == null || tz.isBlank()) {
            return ZoneOffset.UTC;
        }
        try {
            return ZoneId.of(tz.trim());
        } catch (DateTimeException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TIMEZONE", "Invalid timezone: " + tz);
        }
    }

    private YearMonth parseYearMonth(String month) {
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MONTH_FORMAT", "month must be YYYY-MM");
        }
    }

    private ParsedCursor parseCursor(String cursor) {
        int sep = cursor.indexOf('|');
        if (sep <= 0 || sep >= cursor.length() - 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURSOR", "cursor must be <isoInstant>|<uuid>");
        }
        try {
            Instant updatedAt = Instant.parse(cursor.substring(0, sep).trim());
            UUID id = UUID.fromString(cursor.substring(sep + 1).trim());
            return new ParsedCursor(updatedAt, id);
        } catch (RuntimeException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURSOR", "cursor must be <isoInstant>|<uuid>");
        }
    }

    private record ParsedCursor(Instant updatedAt, UUID id) {
    }
}

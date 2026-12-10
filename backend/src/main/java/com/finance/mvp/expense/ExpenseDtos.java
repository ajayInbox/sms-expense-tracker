package com.finance.mvp.expense;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.finance.mvp.expense.ExpenseEnums.ExpenseDirection;
import com.finance.mvp.expense.ExpenseEnums.ExpenseSource;
import com.finance.mvp.expense.ExpenseEnums.ExpenseStatus;
import com.finance.mvp.expense.ExpenseEnums.ParseConfidence;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ExpenseDtos {

    private ExpenseDtos() {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ExpenseBatchItemRequest(
        @NotNull UUID id,
        @Size(max = 64) String smsFingerprint,
        @NotNull ExpenseStatus status,
        @NotNull ExpenseSource source,
        @Positive long amountPaise,
        @Size(min = 3, max = 3) String currency,
        ExpenseDirection direction,
        @NotBlank @Size(max = 160) String merchant,
        @Size(max = 80) String paymentInstrument,
        @Size(max = 4) String accountLast4,
        @NotBlank @Size(max = 64) String categoryId,
        @NotNull Instant occurredAt,
        @Size(max = 80) String parserRuleKey,
        ParseConfidence parseConfidence,
        String notes,
        Boolean rememberMerchantCategory
    ) {
        public ExpenseBatchItemRequest(
            UUID id,
            String smsFingerprint,
            ExpenseStatus status,
            ExpenseSource source,
            long amountPaise,
            String currency,
            ExpenseDirection direction,
            String merchant,
            String paymentInstrument,
            String accountLast4,
            String categoryId,
            Instant occurredAt,
            String parserRuleKey,
            ParseConfidence parseConfidence,
            String notes
        ) {
            this(
                id, smsFingerprint, status, source, amountPaise, currency, direction, merchant,
                paymentInstrument, accountLast4, categoryId, occurredAt, parserRuleKey,
                parseConfidence, notes, null
            );
        }
    }

    public record ExpenseBatchRequest(
        @NotEmpty @Size(max = 100) List<@Valid ExpenseBatchItemRequest> items
    ) {
    }

    public record BatchItemError(UUID id, String code, String message) {
    }

    public record ExpenseBatchResponse(
        List<UUID> createdIds,
        List<UUID> duplicateIds,
        List<BatchItemError> errors,
        Map<UUID, UUID> duplicateServerIds
    ) {
        public ExpenseBatchResponse(
            List<UUID> createdIds,
            List<UUID> duplicateIds,
            List<BatchItemError> errors
        ) {
            this(createdIds, duplicateIds, errors, Map.of());
        }
    }

    public record PatchExpenseRequest(
        ExpenseStatus status,
        @Positive Long amountPaise,
        ExpenseDirection direction,
        @Size(max = 160) String merchant,
        @Size(max = 80) String paymentInstrument,
        @Size(max = 4) String accountLast4,
        @Size(max = 64) String categoryId,
        Instant occurredAt,
        String notes,
        Boolean rememberMerchantCategory,
        Boolean deleted
    ) {
        public PatchExpenseRequest(
            ExpenseStatus status,
            Long amountPaise,
            ExpenseDirection direction,
            String merchant,
            String paymentInstrument,
            String accountLast4,
            String categoryId,
            Instant occurredAt,
            String notes,
            Boolean rememberMerchantCategory
        ) {
            this(status, amountPaise, direction, merchant, paymentInstrument, accountLast4, categoryId, occurredAt, notes, rememberMerchantCategory, null);
        }
    }

    public record ExpenseDto(
        UUID id,
        String smsFingerprint,
        ExpenseStatus status,
        ExpenseSource source,
        long amountPaise,
        String currency,
        ExpenseDirection direction,
        String merchant,
        String paymentInstrument,
        String accountLast4,
        String categoryId,
        Instant occurredAt,
        String parserRuleKey,
        ParseConfidence parseConfidence,
        String notes,
        boolean deleted,
        Instant createdAt,
        Instant updatedAt
    ) {
        public static ExpenseDto from(ExpenseEntity e) {
            return new ExpenseDto(
                e.getId(),
                e.getSmsFingerprint(),
                e.getStatus(),
                e.getSource(),
                e.getAmountPaise(),
                e.getCurrency(),
                e.getDirection(),
                e.getMerchant(),
                e.getPaymentInstrument(),
                e.getAccountLast4(),
                e.getCategoryId(),
                e.getOccurredAt(),
                e.getParserRuleKey(),
                e.getParseConfidence(),
                e.getNotes(),
                e.isDeleted(),
                e.getCreatedAt(),
                e.getUpdatedAt()
            );
        }
    }
}

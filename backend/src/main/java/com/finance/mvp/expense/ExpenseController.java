package com.finance.mvp.expense;

import com.finance.mvp.auth.AuthenticatedUser;
import com.finance.mvp.common.PageResponse;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchRequest;
import com.finance.mvp.expense.ExpenseDtos.ExpenseBatchResponse;
import com.finance.mvp.expense.ExpenseDtos.ExpenseDto;
import com.finance.mvp.expense.ExpenseDtos.PatchExpenseRequest;
import com.finance.mvp.expense.ExpenseEnums.ExpenseStatus;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/expenses")
public class ExpenseController {

    private final ExpenseService expenseService;

    public ExpenseController(ExpenseService expenseService) {
        this.expenseService = expenseService;
    }

    @PostMapping("/batch")
    public ExpenseBatchResponse ingestBatch(
        @AuthenticationPrincipal AuthenticatedUser user,
        @Valid @RequestBody ExpenseBatchRequest request
    ) {
        return expenseService.ingestBatch(user, request);
    }

    @GetMapping
    public PageResponse<ExpenseDto> listExpenses(
        @AuthenticationPrincipal AuthenticatedUser user,
        @RequestParam(required = false) Instant updatedSince,
        @RequestParam(required = false) UUID afterId,
        @RequestParam(required = false) String cursor,
        @RequestParam(required = false) String month,
        @RequestParam(required = false) String tz,
        @RequestParam(required = false) ExpenseStatus status,
        @RequestParam(required = false) String categoryId,
        @RequestParam(required = false) Boolean includeDeleted,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "100") int size
    ) {
        return expenseService.listExpenses(user, updatedSince, afterId, cursor, month, tz, status, categoryId, includeDeleted, page, size);
    }

    @PatchMapping("/{id}")
    public ExpenseDto patchExpense(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @Valid @RequestBody PatchExpenseRequest request
    ) {
        return expenseService.patchExpense(user, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteExpense(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id
    ) {
        expenseService.softDeleteExpense(user, id);
        return ResponseEntity.noContent().build();
    }
}

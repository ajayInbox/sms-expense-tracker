package com.tracker.mvp.domain.usecase

import com.tracker.mvp.data.local.dao.CategoryDao
import com.tracker.mvp.data.local.dao.ExpenseDao
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ExportCsvUseCase @Inject constructor(
    private val expenseDao: ExpenseDao,
    private val categoryDao: CategoryDao
) {
    suspend operator fun invoke(month: YearMonth, zoneId: ZoneId = ZoneId.systemDefault()): String {
        return invoke(
            startDate = month.atDay(1),
            endDateInclusive = month.atEndOfMonth(),
            zoneId = zoneId
        )
    }

    suspend operator fun invoke(
        startDate: LocalDate,
        endDateInclusive: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val (fromDate, toDate) = if (endDateInclusive.isBefore(startDate)) {
            endDateInclusive to startDate
        } else {
            startDate to endDateInclusive
        }
        val startMs = fromDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = toDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val expenses = expenseDao.getConfirmedBetween(startMs, endMs)
        val categories = categoryDao.getAll().associateBy { it.id }

        val formatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(zoneId)
        val sb = StringBuilder()
        sb.appendLine("Date,Merchant,Category,Direction,AmountINR,PaymentInstrument,Source,Notes")
        for (expense in expenses) {
            val dateStr = formatter.format(Instant.ofEpochMilli(expense.occurredAtEpochMs))
            val catName = categories[expense.categoryId]?.name
                ?: categories["cat_other"]?.name
                ?: "Other"
            val amountStr = BigDecimal.valueOf(expense.amountPaise, 2).toPlainString()
            sb.append(csvCell(dateStr)).append(',')
                .append(csvCell(expense.merchant)).append(',')
                .append(csvCell(catName)).append(',')
                .append(csvCell(expense.direction)).append(',')
                .append(csvCell(amountStr)).append(',')
                .append(csvCell(expense.paymentInstrument.orEmpty())).append(',')
                .append(csvCell(expense.source)).append(',')
                .append(csvCell(expense.notes.orEmpty()))
                .append('\n')
        }
        return sb.toString()
    }

    private fun csvCell(value: String): String {
        val safeValue = if (isFormulaInjectionRisk(value)) "'$value" else value
        val escaped = safeValue.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    private fun isFormulaInjectionRisk(value: String): Boolean {
        if (value.isEmpty()) return false
        val first = value[0]
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return true
        }
        val trimmed = value.trimStart()
        return trimmed.isNotEmpty() && trimmed[0] in charArrayOf('=', '+', '-', '@')
    }
}

package com.tracker.parser

import java.math.BigDecimal
import java.math.RoundingMode

object AmountParser {
    private const val MAX_AMOUNT_PAISE = 10_000_000_00L // ₹1,00,00,000.00 sanity cap
    private val HUNDRED = BigDecimal(100)

    fun parseToPaise(rawAmount: String?): Long? {
        if (rawAmount.isNullOrBlank()) return null
        val cleaned = rawAmount.replace(",", "").trim()
        if (cleaned.isEmpty()) return null
        return try {
            val decimal = BigDecimal(cleaned)
            val paise = decimal.multiply(HUNDRED)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
            if (paise <= 0L || paise > MAX_AMOUNT_PAISE) null else paise
        } catch (_: Exception) {
            null
        }
    }
}

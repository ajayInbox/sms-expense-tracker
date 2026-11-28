package com.tracker.mvp.presentation.components

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

object CurrencyFormatter {

    fun formatPaise(paise: Long, showDecimalsWhenZero: Boolean = true): String {
        val sign = if (paise < 0) "-" else ""
        val absPaise = abs(paise)
        val rupees = absPaise / 100L
        val remPaise = (absPaise % 100L).toInt()

        val groupedRupees = formatIndianGrouping(rupees)
        return if (!showDecimalsWhenZero && remPaise == 0) {
            "${sign}₹$groupedRupees"
        } else {
            val dec = remPaise.toString().padStart(2, '0')
            "${sign}₹$groupedRupees.$dec"
        }
    }

    fun paiseToInputString(paise: Long): String {
        if (paise <= 0L) return ""
        val bd = BigDecimal.valueOf(paise, 2)
        return if (paise % 100L == 0L) bd.toBigInteger().toString() else bd.toPlainString()
    }

    fun parseInputToPaise(input: String): Long? {
        val cleaned = input.replace(",", "").trim()
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            val paise = bd.multiply(BigDecimal(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
            if (paise > 0L && paise <= 10_000_000_00L) paise else null
        } catch (_: Exception) {
            null
        }
    }

    private fun formatIndianGrouping(value: Long): String {
        val digits = value.toString()
        if (digits.length <= 3) return digits
        val last3 = digits.takeLast(3)
        val rest = digits.dropLast(3)
        val pairs = rest.reversed().chunked(2).joinToString(",").reversed()
        return "$pairs,$last3"
    }
}

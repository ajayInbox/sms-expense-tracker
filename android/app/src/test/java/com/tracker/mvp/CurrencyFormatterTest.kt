package com.tracker.mvp

import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.presentation.components.CurrencyFormatter
import org.junit.Test

class CurrencyFormatterTest {

    @Test
    fun formatsIndianNumberingInPaiseAccurately() {
        assertThat(CurrencyFormatter.formatPaise(14_950L)).isEqualTo("₹149.50")
        assertThat(CurrencyFormatter.formatPaise(2_458_000L)).isEqualTo("₹24,580.00")
        assertThat(CurrencyFormatter.formatPaise(12_545_050L)).isEqualTo("₹1,25,450.50")
        assertThat(CurrencyFormatter.formatPaise(64_000L, showDecimalsWhenZero = false)).isEqualTo("₹640")
        assertThat(CurrencyFormatter.parseInputToPaise("1,25,450.50")).isEqualTo(12_545_050L)
        assertThat(CurrencyFormatter.parseInputToPaise("0")).isNull()
    }
}

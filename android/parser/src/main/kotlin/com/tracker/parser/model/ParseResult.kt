package com.tracker.parser.model

sealed interface ParseResult {
    data class Parsed(
        val amountPaise: Long,
        val merchant: String,
        val paymentInstrument: String?,
        val accountLast4: String?,
        val direction: Direction,
        val bankName: String,
        val ruleKey: String,
        val confidence: ParseConfidence
    ) : ParseResult

    data class Ignored(val reason: String) : ParseResult

    data class Unparsed(
        val reason: String,
        val failedRuleKey: String? = null
    ) : ParseResult
}

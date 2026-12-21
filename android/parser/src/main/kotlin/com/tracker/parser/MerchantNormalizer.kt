package com.tracker.parser

import java.util.Locale

object MerchantNormalizer {
    private val TRAILING_STOPWORDS = setOf(
        "on", "ref", "utr", "via", "avl", "bal", "info", "to", "at", "for", "from", "upi", "by", "date"
    )
    private val VPA_REGEX = Regex("\\b[a-zA-Z0-9._-]+@[a-zA-Z0-9.-]+\\b")
    private val MULTI_SPACE = Regex("\\s+")
    private val PUNCT_EDGES = Regex("^[\\s.,;:\\-_/|*()]+|[\\s.,;:\\-_/|*()]+$")
    private val DATE_TAIL_REGEX = Regex(
        "(?:\\s+(?:on\\s+)?(?:\\d{1,2}[-/]\\w{2,4}(?:[-/]\\d{2,4})?|\\d{4}[-/]\\d{1,2}[-/]\\d{1,2})|\\s+on\\s+\\d{1,2})\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val REF_TAIL_REGEX = Regex("\\s+(?:upi|ref|utr|avl|bal)\\b.*$", RegexOption.IGNORE_CASE)

    fun normalize(rawMerchant: String?): String {
        if (rawMerchant.isNullOrBlank()) return "Unknown Merchant"

        var cleaned = rawMerchant
            .replace(REF_TAIL_REGEX, "")
            .replace(DATE_TAIL_REGEX, "")
            .replace(PUNCT_EDGES, "")
            .replace(MULTI_SPACE, " ")
            .trim()

        val tokens = cleaned.split(" ").toMutableList()
        while (tokens.isNotEmpty() && tokens.last().trimEnd('.', ':', ';', '-', ',').lowercase(Locale.ROOT) in TRAILING_STOPWORDS) {
            tokens.removeAt(tokens.lastIndex)
        }
        while (tokens.isNotEmpty() && tokens.first().trimStart('.', ':', ';', '-', ',').lowercase(Locale.ROOT) in TRAILING_STOPWORDS) {
            tokens.removeAt(0)
        }
        cleaned = tokens.joinToString(" ").replace(PUNCT_EDGES, "").trim()

        if (cleaned.isEmpty()) return "Unknown Merchant"

        val vpaMatches = VPA_REGEX.findAll(cleaned).toList()
        if (vpaMatches.isNotEmpty()) {
            val withoutVpa = cleaned.replace(VPA_REGEX, "").replace(PUNCT_EDGES, "").replace(MULTI_SPACE, " ").trim()
            if (withoutVpa.length >= 2) {
                cleaned = withoutVpa
            } else {
                return cleaned.lowercase(Locale.ROOT)
            }
        }

        return toTitleCase(cleaned)
    }

    private fun toTitleCase(input: String): String {
        return input.split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                val lower = word.lowercase(Locale.ROOT)
                lower.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                }
            }
    }
}

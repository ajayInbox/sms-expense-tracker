package com.tracker.parser

object SmsMasker {
    private val URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val EMAIL_REGEX = Regex("\\b[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}\\b")
    private val UPI_VPA_REGEX = Regex("\\b[a-zA-Z0-9._-]{2,}@[a-zA-Z]{2,}\\b")
    private val ACCOUNT_MASK_REGEX = Regex("(?i)(x{2,}|\\*{2,}|\\bx)(\\d{3,4})\\b")
    private val LONG_DIGITS_REGEX = Regex("(\\+91[-\\s]?)?(\\d{7,})")
    private val AMOUNT_REGEX = Regex("(?i)((?:rs\\.?|inr|₹)\\s*)([0-9,]+(?:\\.[0-9]{1,2})?)")
    private val SUFFIX_AMOUNT_REGEX = Regex("(?i)(?<![0-9,])([0-9,]+(?:\\.[0-9]{1,2})?)(\\s*(?:(?:rs\\.?|inr)\\b|₹))")
    private val VERB_AMOUNT_REGEX = Regex(
        "(?i)\\b((?:debited|credited|deducted|paid|spent|charged|withdrawn|transferred|sent|txn(?:\\s+of)?|amt|amount)(?:\\s*[:\\-]\\s*|\\s+(?:(?:by|of|for)\\s+)?))([0-9,]+(?:\\.[0-9]{1,2})?)(?![0-9/:-]|\\.[0-9])"
    )
    private val DATE_MMM_YYYY_REGEX = Regex("(?i)\\b\\d{1,2}-(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)-\\d{4}\\b")
    private val DATE_MMM_YY_REGEX = Regex("(?i)\\b\\d{1,2}-(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)-\\d{2}\\b")
    private val DATE_NUM_SLASH_YYYY_REGEX = Regex("\\b\\d{1,2}/\\d{1,2}/\\d{4}\\b")
    private val DATE_NUM_DASH_YYYY_REGEX = Regex("\\b\\d{1,2}-\\d{1,2}-\\d{4}\\b")
    private val DATE_NUM_SLASH_YY_REGEX = Regex("\\b\\d{1,2}/\\d{1,2}/\\d{2}\\b")
    private val DATE_NUM_DASH_YY_REGEX = Regex("\\b\\d{1,2}-\\d{1,2}-\\d{2}\\b")
    private val STANDALONE_LAST4_REGEX = Regex(
        "(?i)\\b(ending(?:\\s+with)?|card(?:\\s+no\\.?)?|a/c(?:\\s+no\\.?)?|ac(?:\\s+no\\.?)?|acct(?:\\s+no\\.?)?|block)(\\s*[:#\\-]?\\s*)(\\d{4})\\b"
    )

    fun mask(body: String): String {
        if (body.isBlank()) return body

        var result = body

        // 1. URLs & Emails
        result = URL_REGEX.replace(result, "https://example.com/link")
        result = EMAIL_REGEX.replace(result, "user@example.com")

        // 2. UPI VPAs
        result = UPI_VPA_REGEX.replace(result) { match ->
            if (match.value.equals("user@example", ignoreCase = true)) match.value else "merchant@upi"
        }

        // 3. Masked account/card tails (XX4821 -> XX0000)
        result = ACCOUNT_MASK_REGEX.replace(result) { match ->
            match.groupValues[1] + "0".repeat(match.groupValues[2].length)
        }

        // 4. Reference / UTR / Phone numbers (7+ consecutive digits)
        result = LONG_DIGITS_REGEX.replace(result) { match ->
            match.groupValues[1] + "9".repeat(match.groupValues[2].length)
        }

        // 5. Currency amounts preserving commas and decimal structure
        result = maskAmounts(result, AMOUNT_REGEX, prefixGroup = 1, numberGroup = 2, suffixGroup = null)
        result = maskAmounts(result, SUFFIX_AMOUNT_REGEX, prefixGroup = null, numberGroup = 1, suffixGroup = 2)
        result = maskAmounts(result, VERB_AMOUNT_REGEX, prefixGroup = 1, numberGroup = 2, suffixGroup = null)

        // 6. Dates
        result = DATE_MMM_YYYY_REGEX.replace(result, "11-Jan-2025")
        result = DATE_MMM_YY_REGEX.replace(result, "11-Jan-25")
        result = DATE_NUM_SLASH_YYYY_REGEX.replace(result, "11/01/2025")
        result = DATE_NUM_DASH_YYYY_REGEX.replace(result, "11-01-2025")
        result = DATE_NUM_SLASH_YY_REGEX.replace(result, "11/01/25")
        result = DATE_NUM_DASH_YY_REGEX.replace(result, "11-01-25")

        // 7. Standalone 4-digit tails preceded by ending/card/a/c
        result = STANDALONE_LAST4_REGEX.replace(result) { match ->
            match.groupValues[1] + match.groupValues[2] + "0000"
        }

        return result
    }

    private fun maskAmounts(
        input: String,
        regex: Regex,
        prefixGroup: Int?,
        numberGroup: Int,
        suffixGroup: Int?
    ): String {
        return regex.replace(input) { match ->
            val prefix = prefixGroup?.let { match.groupValues[it] }.orEmpty()
            val suffix = suffixGroup?.let { match.groupValues[it] }.orEmpty()
            val numericPart = match.groupValues[numberGroup]
            val masked = numericPart.map { ch -> if (ch.isDigit()) '8' else ch }.joinToString("")
            prefix + masked + suffix
        }
    }
}

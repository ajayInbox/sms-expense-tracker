package com.tracker.parser

object SmsMasker {
    private val URL_REGEX = Regex(
        "(?i)(?:https?://\\S+|\\bwww\\.\\S+|\\b[a-z0-9-]+\\.(?:io|ly|co|in|me|gl|link|app|bank|com|net|org)/[a-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+)"
    )
    private val DOTTED_OR_KNOWN_UPI_VPA_REGEX = Regex(
        "(?i)\\b[a-z0-9._-]+@(?:[a-z0-9-]+\\.upi|(?:upi|okaxis|okicici|oksbi|okhdfcbank|ybl|ibl|axl|paytm|apl|fbl|sbi|hdfcbank|icici|axisbank|kotak|pnb|boi|barodampay|jupiteraxis|sliceaxis|naviaxis|pingpay|postbank|fam|superyes)[a-z0-9-]*)\\b"
    )
    private val EMAIL_REGEX = Regex("\\b[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}\\b")
    private val UPI_VPA_REGEX = Regex("\\b[a-zA-Z0-9._-]+@[a-zA-Z][a-zA-Z0-9-]{1,}\\b")
    private val ACCOUNT_MASK_REGEX = Regex("(?i)(x{2,}|\\*{1,}|•{2,}|#{2,}|\\bx[- ]?)(\\d{3,6})\\b")
    private val FORMATTED_PHONE_OR_CARD_REGEX = Regex(
        "(\\+91[\\s-]?)?\\d{2,5}(?:[\\s-]\\d{2,8}){1,3}"
    )
    private val LONG_DIGITS_REGEX = Regex("(\\+91[-\\s]?)?(\\d{7,})")
    private val KEYWORD_REF_DIGITS_REGEX = Regex(
        "(?i)\\b(ref(?:\\s+no\\.?)?|utr(?:\\s+no\\.?)?|txn(?:\\s*id|\\s+no\\.?)?|rrn|stan|a/c(?:\\s+no\\.?)?|ac(?:\\s+no\\.?)?|acct(?:\\s+no\\.?)?|account(?:\\s+no\\.?)?|card(?:\\s+no\\.?)?|order(?:\\s+id)?|id)(\\s*[:#\\-]?\\s*)(\\d{5,6})\\b"
    )
    private val AMOUNT_REGEX = Regex("(?i)((?:rs\\.?|inr|₹)[\\s:-]*)([0-9,]+(?:\\.[0-9]{1,2})?)")
    private val SUFFIX_AMOUNT_REGEX = Regex("(?i)(?<![0-9,])([0-9,]+(?:\\.[0-9]{1,2})?)(\\s*(?:(?:rs\\.?|inr)\\b|₹))")
    private val VERB_AMOUNT_REGEX = Regex(
        "(?i)\\b((?:debited|credited|deducted|paid|spent|charged|withdrawn|transferred|sent|refunded|deposited|received|autopay|txn(?:\\s+of)?|amt|amount|avl\\s+bal|avail\\s+bal|available\\s+bal|balance|bal|avl\\s+limit|limit|min\\s+due|total\\s+due|due|total|emi)(?:\\s*[:\\-]\\s*|\\s+(?:(?:by|of|for)\\s+)?))([0-9,]+(?:\\.[0-9]{1,2})?)(?![0-9/:-]|\\.[0-9])"
    )
    private val DATE_ISO_REGEX = Regex("\\b\\d{4}-\\d{2}-\\d{2}\\b")
    private val DATE_MMM_YYYY_REGEX = Regex("(?i)\\b\\d{1,2}[-\\s](?:jan|feb|mar|apr|may|jun|jul|aug|sept?|oct|nov|dec)[-\\s]\\d{4}\\b")
    private val DATE_MMM_YY_REGEX = Regex("(?i)\\b\\d{1,2}[-\\s](?:jan|feb|mar|apr|may|jun|jul|aug|sept?|oct|nov|dec)[-\\s]\\d{2}\\b")
    private val DATE_NUM_SLASH_YYYY_REGEX = Regex("\\b\\d{1,2}/\\d{1,2}/\\d{4}\\b")
    private val DATE_NUM_DASH_YYYY_REGEX = Regex("\\b\\d{1,2}-\\d{1,2}-\\d{4}\\b")
    private val DATE_NUM_SLASH_YY_REGEX = Regex("\\b\\d{1,2}/\\d{1,2}/\\d{2}\\b")
    private val DATE_NUM_DASH_YY_REGEX = Regex("\\b\\d{1,2}-\\d{1,2}-\\d{2}\\b")
    private val EXPIRY_DATE_REGEX = Regex("(?i)\\b(exp(?:iry)?|valid\\s+thru)(\\s*[:\\-]?\\s*)(\\d{2}/\\d{2,4})\\b")
    private val STANDALONE_LAST4_REGEX = Regex(
        "(?i)\\b(ending(?:\\s+(?:with|in))?|card(?:\\s+no\\.?)?|a/c(?:\\s+no\\.?)?|ac(?:\\s+no\\.?)?|acct(?:\\s+no\\.?)?|account(?:\\s+no\\.?)?|block)(\\s*[:#\\-]?\\s*)(\\d{4})\\b(?![\\s-]\\d)"
    )

    fun mask(body: String): String {
        if (body.isBlank()) return body

        var result = body

        // 1. URLs (including www. and bare short links)
        result = URL_REGEX.replace(result, "https://example.com/link")

        // 2. Known/dotted UPI VPAs before email masking (so pay@sbi.upi becomes merchant@upi)
        result = DOTTED_OR_KNOWN_UPI_VPA_REGEX.replace(result, "merchant@upi")

        // 3. Emails
        result = EMAIL_REGEX.replace(result, "user@example.com")

        // 4. Remaining UPI VPAs (preserve placeholder email user@example.com)
        result = UPI_VPA_REGEX.replace(result) { match ->
            if (match.value.equals("user@example", ignoreCase = true)) match.value else "merchant@upi"
        }

        // 5. Masked account/card tails (XX4821 -> XX0000, *4821 -> *0000, XX12345 -> XX00000)
        result = ACCOUNT_MASK_REGEX.replace(result) { match ->
            match.groupValues[1] + "0".repeat(match.groupValues[2].length)
        }

        // 6. Spaced/hyphenated phone & card numbers (10+ total digits, preserving +91 and separators)
        result = FORMATTED_PHONE_OR_CARD_REGEX.replace(result) { match ->
            val raw = match.value
            val prefix = match.groupValues[1]
            val rest = raw.removePrefix(prefix)
            val digitCount = rest.count { it.isDigit() }
            if (digitCount >= 10) {
                prefix + rest.map { ch -> if (ch.isDigit()) '9' else ch }.joinToString("")
            } else {
                raw
            }
        }

        // 7. Contiguous Reference / UTR / Phone numbers (7+ consecutive digits)
        result = LONG_DIGITS_REGEX.replace(result) { match ->
            match.groupValues[1] + "9".repeat(match.groupValues[2].length)
        }

        // 8. Keyword-prefixed 5-6 digit account / reference numbers (avoids 4-digit years)
        result = KEYWORD_REF_DIGITS_REGEX.replace(result) { match ->
            match.groupValues[1] + match.groupValues[2] + "9".repeat(match.groupValues[3].length)
        }

        // 9. Currency amounts preserving commas and decimal structure
        result = maskAmounts(result, AMOUNT_REGEX, prefixGroup = 1, numberGroup = 2, suffixGroup = null)
        result = maskAmounts(result, SUFFIX_AMOUNT_REGEX, prefixGroup = null, numberGroup = 1, suffixGroup = 2)
        result = maskAmounts(result, VERB_AMOUNT_REGEX, prefixGroup = 1, numberGroup = 2, suffixGroup = null)

        // 10. Dates (including ISO, space-separated MMM, Sept, and card expiry)
        result = DATE_ISO_REGEX.replace(result, "2025-01-11")
        result = DATE_MMM_YYYY_REGEX.replace(result, "11-Jan-2025")
        result = DATE_MMM_YY_REGEX.replace(result, "11-Jan-25")
        result = DATE_NUM_SLASH_YYYY_REGEX.replace(result, "11/01/2025")
        result = DATE_NUM_DASH_YYYY_REGEX.replace(result, "11-01-2025")
        result = DATE_NUM_SLASH_YY_REGEX.replace(result, "11/01/25")
        result = DATE_NUM_DASH_YY_REGEX.replace(result, "11-01-25")
        result = EXPIRY_DATE_REGEX.replace(result) { match ->
            val expVal = match.groupValues[3]
            val maskedExp = if (expVal.length == 7) "01/2025" else "01/25"
            match.groupValues[1] + match.groupValues[2] + maskedExp
        }

        // 11. Standalone 4-digit tails preceded by ending/card/a/c/account/block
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

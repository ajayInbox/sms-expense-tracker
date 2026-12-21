package com.tracker.parser

import com.google.re2j.Pattern

object SmsPreFilter {
    sealed interface PreFilterResult {
        data object Pass : PreFilterResult
        data class Ignored(val reason: String) : PreFilterResult
    }

    private val PERSONAL_NUMBER_PATTERN = Pattern.compile("^\\+?[0-9]{7,}$")
    private val SENDER_STRIP_REGEX = Regex("[\\s().-]+")

    private val STRONG_OTP_PATTERN = Pattern.compile(
        "(?i)\\b(is\\s+your\\s+otp|your\\s+otp\\s+is|otp\\s+is|otp\\s+for|one[\\s-]+time\\s+password|verification\\s+code|mpin\\s+reset|use\\s+otp)\\b"
    )
    private val SECURITY_FOOTER_PATTERN = Pattern.compile(
        "(?i)\\b(otp|cvv|mpin|secret\\s+code|do\\s+not\\s+share)\\b"
    )
    private val URL_PATTERN = Pattern.compile("(?i)https?://\\S+")
    private val FAILED_PATTERN = Pattern.compile(
        "(?i)\\b(failed|declined|unsuccessful|could not be processed|insufficient balance|rejected)\\b|(?:\\b(?:is|was|has been|will be|being)\\s+reversed\\b|\\breversed\\s+(?:to|back|for|due|in)\\b)"
    )
    private val STRICT_PROMO_PATTERN = Pattern.compile(
        "(?i)\\b(statement is generated|min due|total due|pre-approved|apply now)\\b"
    )
    private val SOFT_PROMO_PATTERN = Pattern.compile(
        "(?i)\\b(due on|kyc|click here|cashback up to|offer valid|emi available)\\b"
    )
    private val STRICT_CREDIT_PROMO_PATTERN = Pattern.compile(
        "(?i)\\b(due on|cashback up to|offer valid)\\b"
    )
    private val BALANCE_ENQUIRY_PATTERN = Pattern.compile(
        "(?i)\\b(available balance is|avail bal is)\\b"
    )
    private val CURRENCY_CUE_PATTERN = Pattern.compile(
        "(?i)(?:(?:\\b(?:rs|inr)[.:\\s-]*|₹[\\s:-]*)[0-9]|[0-9][0-9,]*(?:\\.[0-9]{1,2})?\\s*(?:(?:rs|inr)\\b|₹)|(?:debited|credited|deducted|paid|spent|charged|withdrawn|refunded|deposited|received|autopay)\\s+(?:by|of|for)\\s+[0-9])"
    )
    private val DEBIT_CUE_PATTERN = Pattern.compile(
        "(?i)\\b(debited|spent|paid|sent|deducted|withdrawn|purchase|txn of|transferred|charged|used|autopay|auto-debit|auto debit|auto-debited|autodebited|debit of|payment of)\\b"
    )
    private val CREDIT_CUE_PATTERN = Pattern.compile(
        "(?i)(?:\\b(?:credited|refund|refunded|cashback|deposited|credit of)\\b|\\breceived\\s+(?:rs\\.?|inr|₹|payment|refund|cashback)\\b)"
    )

    fun evaluate(sender: String, body: String, includeCredits: Boolean = true): PreFilterResult {
        val compactSender = sender.trim().replace(SENDER_STRIP_REGEX, "")
        if (compactSender.isEmpty() || PERSONAL_NUMBER_PATTERN.matcher(compactSender).matches()) {
            return PreFilterResult.Ignored("PERSONAL_NUMBER")
        }

        if (body.isBlank()) {
            return PreFilterResult.Ignored("EMPTY_BODY")
        }
        if (STRONG_OTP_PATTERN.matcher(body).find()) {
            return PreFilterResult.Ignored("OTP_OR_AUTH")
        }
        val bodyWithoutUrls = URL_PATTERN.matcher(body).replaceAll(" ")
        if (FAILED_PATTERN.matcher(bodyWithoutUrls).find()) {
            return PreFilterResult.Ignored("FAILED_OR_DECLINED")
        }
        if (STRICT_PROMO_PATTERN.matcher(body).find()) {
            return PreFilterResult.Ignored("PROMO_OR_REMINDER")
        }

        val hasDebitCue = DEBIT_CUE_PATTERN.matcher(body).find()
        val hasCreditCue = includeCredits &&
            CREDIT_CUE_PATTERN.matcher(body).find() &&
            !STRICT_CREDIT_PROMO_PATTERN.matcher(body).find()
        val hasTransactionCue = hasDebitCue || hasCreditCue

        if (SECURITY_FOOTER_PATTERN.matcher(body).find() && !hasTransactionCue) {
            return PreFilterResult.Ignored("OTP_OR_AUTH")
        }

        if (SOFT_PROMO_PATTERN.matcher(body).find() && !hasTransactionCue) {
            return PreFilterResult.Ignored("PROMO_OR_REMINDER")
        }
        if (BALANCE_ENQUIRY_PATTERN.matcher(body).find() && !hasTransactionCue) {
            return PreFilterResult.Ignored("BALANCE_ENQUIRY")
        }

        val hasCurrencyCue = CURRENCY_CUE_PATTERN.matcher(body).find()
        if (!hasCurrencyCue || !hasTransactionCue) {
            return PreFilterResult.Ignored("NOT_A_DEBIT_ALERT")
        }

        return PreFilterResult.Pass
    }
}

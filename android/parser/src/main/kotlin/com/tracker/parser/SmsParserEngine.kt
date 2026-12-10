package com.tracker.parser

import com.google.re2j.Matcher
import com.google.re2j.Pattern
import com.google.re2j.PatternSyntaxException
import com.tracker.parser.model.Direction
import com.tracker.parser.model.InstrumentType
import com.tracker.parser.model.ParseConfidence
import com.tracker.parser.model.ParseResult
import com.tracker.parser.model.ParserRule
import com.tracker.parser.model.RawSms
import com.tracker.parser.model.RuleTier
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class SmsParserEngine {

    private data class RuleCacheKey(
        val ruleKey: String,
        val version: Long,
        val senderPattern: String,
        val bodyPattern: String
    )

    private data class CompiledRule(
        val senderPattern: Pattern,
        val bodyPattern: Pattern,
        val hasMerchantGroup: Boolean,
        val hasLast4Group: Boolean,
        val hasBankGroup: Boolean
    )

    private val patternCache = ConcurrentHashMap<RuleCacheKey, CompiledRule>()

    fun parse(sms: RawSms, rules: List<ParserRule>, includeCredits: Boolean = true): ParseResult {
        when (val preFilter = SmsPreFilter.evaluate(sms.sender, sms.body, includeCredits)) {
            is SmsPreFilter.PreFilterResult.Ignored -> return ParseResult.Ignored(preFilter.reason)
            SmsPreFilter.PreFilterResult.Pass -> Unit
        }

        val sortedRules = rules
            .asSequence()
            .filter { it.isActive && (includeCredits || it.directionDefault != Direction.CREDIT) }
            .sortedWith(compareBy<ParserRule> { it.tier.order }.thenBy { it.priority })
            .toList()

        var amountParseFailed = false
        var lastAmountFailedRuleKey: String? = null

        for (rule in sortedRules) {
            val compiled = getOrCompile(rule) ?: continue
            if (!compiled.senderPattern.matcher(sms.sender).find()) continue

            val bodyMatcher = compiled.bodyPattern.matcher(sms.body)
            if (!bodyMatcher.find()) continue

            val rawAmount = safeGroup(bodyMatcher, "amount")
            val amountPaise = AmountParser.parseToPaise(rawAmount)
            if (amountPaise == null) {
                amountParseFailed = true
                lastAmountFailedRuleKey = rule.ruleKey
                continue
            }

            val rawMerchant = if (compiled.hasMerchantGroup) safeGroup(bodyMatcher, "merchant") else null
            val merchant = MerchantNormalizer.normalize(rawMerchant)

            val rawLast4 = if (compiled.hasLast4Group) safeGroup(bodyMatcher, "last4") else null
            val accountLast4 = rawLast4?.filter { it.isDigit() }?.takeLast(4)?.takeIf { it.length == 4 }

            val extractedBank = if (compiled.hasBankGroup) {
                safeGroup(bodyMatcher, "bank")?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            val bankName = extractedBank ?: rule.bankName

            val confidence = when (rule.tier) {
                RuleTier.GENERIC -> ParseConfidence.LOW
                RuleTier.UPI, RuleTier.BANK_TEMPLATE -> {
                    if (merchant != "Unknown Merchant") ParseConfidence.HIGH else ParseConfidence.MEDIUM
                }
            }

            val paymentInstrument = formatPaymentInstrument(
                bankName = bankName,
                instrumentType = rule.instrumentType,
                accountLast4 = accountLast4
            )

            return ParseResult.Parsed(
                amountPaise = amountPaise,
                merchant = merchant,
                paymentInstrument = paymentInstrument,
                accountLast4 = accountLast4,
                direction = rule.directionDefault,
                bankName = bankName,
                ruleKey = rule.ruleKey,
                confidence = confidence
            )
        }

        return if (amountParseFailed) {
            ParseResult.Unparsed("AMOUNT_PARSE_FAILED", lastAmountFailedRuleKey)
        } else {
            ParseResult.Unparsed("NO_MATCHING_RULE")
        }
    }

    private fun getOrCompile(rule: ParserRule): CompiledRule? {
        val key = RuleCacheKey(rule.ruleKey, rule.version, rule.senderPattern, rule.bodyPattern)
        patternCache[key]?.let { return it }

        return try {
            val compiled = CompiledRule(
                senderPattern = Pattern.compile(rule.senderPattern),
                bodyPattern = Pattern.compile(rule.bodyPattern),
                hasMerchantGroup = rule.bodyPattern.contains("(?P<merchant>"),
                hasLast4Group = rule.bodyPattern.contains("(?P<last4>"),
                hasBankGroup = rule.bodyPattern.contains("(?P<bank>")
            )
            patternCache[key] = compiled
            compiled
        } catch (_: PatternSyntaxException) {
            null
        }
    }

    private fun safeGroup(matcher: Matcher, name: String): String? {
        return try {
            matcher.group(name)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        fun isValidRe2Rule(rule: ParserRule): Boolean {
            return try {
                Pattern.compile(rule.senderPattern)
                Pattern.compile(rule.bodyPattern)
                rule.bodyPattern.contains("(?P<amount>")
            } catch (_: PatternSyntaxException) {
                false
            }
        }

        fun formatPaymentInstrument(
            bankName: String,
            instrumentType: InstrumentType,
            accountLast4: String?
        ): String? {
            val knownBank = bankName.takeIf { it.isNotBlank() && !it.equals("GENERIC", ignoreCase = true) }
            return when {
                instrumentType == InstrumentType.CREDIT_CARD && knownBank != null && accountLast4 != null ->
                    "$knownBank CC ••$accountLast4"
                instrumentType == InstrumentType.CREDIT_CARD && accountLast4 != null ->
                    "CC ••$accountLast4"
                knownBank != null && accountLast4 != null ->
                    "$knownBank ••$accountLast4"
                accountLast4 != null ->
                    "••$accountLast4"
                instrumentType == InstrumentType.UPI ->
                    if (knownBank != null) "$knownBank UPI" else "UPI"
                knownBank != null ->
                    knownBank
                else -> null
            }
        }
    }
}

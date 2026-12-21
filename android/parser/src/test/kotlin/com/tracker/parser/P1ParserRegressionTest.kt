package com.tracker.parser

import com.google.common.truth.Truth.assertThat
import com.tracker.parser.model.Direction
import com.tracker.parser.model.InstrumentType
import com.tracker.parser.model.ParseResult
import com.tracker.parser.model.ParserRule
import com.tracker.parser.model.RawSms
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class P1ParserRegressionTest {

    @Serializable
    private data class RuleBundle(val bundleVersion: Int, val rules: List<ParserRule>)

    private val engine = SmsParserEngine()
    private val rules: List<ParserRule> by lazy {
        val text = javaClass.classLoader.getResource("parser_rules_fallback_v1.json")!!.readText()
        Json { ignoreUnknownKeys = true }.decodeFromString<RuleBundle>(text).rules
    }

    @Test
    fun `parses multiline debit SMS and distinguishes debit card from credit card`() {
        val multiline = "Rs. 450.00 debited from A/c XX1234\nto swiggy@okaxis on 10-12-26"
        val multiRes = engine.parse(RawSms("AD-HDFCBK", multiline, 1000L), rules)
        assertThat(multiRes).isInstanceOf(ParseResult.Parsed::class.java)
        assertThat((multiRes as ParseResult.Parsed).amountPaise).isEqualTo(45000L)

        val debitCard = "Rs. 1,200.00 spent on debit card XX4321 at Amazon on 10-12-26"
        val dcRes = engine.parse(RawSms("JD-KOTAKB", debitCard, 1000L), rules)
        assertThat(dcRes).isInstanceOf(ParseResult.Parsed::class.java)
        val dcParsed = dcRes as ParseResult.Parsed
        assertThat(dcParsed.ruleKey).isEqualTo("generic_debit_card_spent_v1")
        assertThat(dcParsed.paymentInstrument).doesNotContain("CC")

        val debitWithCashback = "Rs. 500.00 debited from A/c XX1234 at Zomato; cashback Rs. 50.00 credited to A/c XX1234"
        val cbRes = engine.parse(RawSms("JD-YESBNK", debitWithCashback, 1000L), rules, includeCredits = true)
        assertThat(cbRes).isInstanceOf(ParseResult.Parsed::class.java)
        val parsed = cbRes as ParseResult.Parsed
        assertThat(parsed.direction).isEqualTo(Direction.DEBIT)
        assertThat(parsed.amountPaise).isEqualTo(50000L)
    }

    @Test
    fun `merchant normalizer preserves numeric suffixes and strips ref before date`() {
        assertThat(MerchantNormalizer.normalize("Store 24")).isEqualTo("Store 24")
        assertThat(MerchantNormalizer.normalize("Sector 18")).isEqualTo("Sector 18")
        assertThat(MerchantNormalizer.normalize("Swiggy on 12-Jan Ref 12345")).isEqualTo("Swiggy")
    }

    @Test
    fun `prefilter allows legitimate transaction alerts with security or EMI footers`() {
        assertThat(
            SmsPreFilter.evaluate(
                "AD-HDFCBK",
                "Rs. 500.00 debited from A/c XX1234 at Swiggy. Do not share OTP/CVV with anyone."
            )
        ).isEqualTo(SmsPreFilter.PreFilterResult.Pass)

        assertThat(
            SmsPreFilter.evaluate(
                "AD-HDFCBK",
                "Rs. 5,000.00 spent on HDFC Credit Card XX1234 at Flipkart. EMI available on this purchase."
            )
        ).isEqualTo(SmsPreFilter.PreFilterResult.Pass)
    }
}

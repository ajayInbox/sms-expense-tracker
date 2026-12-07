package com.tracker.parser

import com.google.common.truth.Truth.assertThat
import com.tracker.parser.model.Direction
import com.tracker.parser.model.ParseConfidence
import com.tracker.parser.model.ParseResult
import com.tracker.parser.model.ParserRule
import com.tracker.parser.model.RawSms
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

class GoldenSmsCorpusTest {

    @Serializable
    private data class RuleBundle(val bundleVersion: Int, val rules: List<ParserRule>)

    data class PositiveCase(
        val sender: String,
        val body: String,
        val expectedPaise: Long,
        val expectedMerchantContains: String,
        val expectedLast4: String?,
        val expectedConfidence: ParseConfidence
    )

    data class NegativeCase(
        val sender: String,
        val body: String,
        val expectedReason: String
    )

    @ParameterizedTest
    @MethodSource("positiveCases")
    fun `parses positive Indian debit SMS accurately`(tc: PositiveCase) {
        val result = engine.parse(RawSms(tc.sender, tc.body, 1_732_630_000_000L), rules)
        assertThat(result).isInstanceOf(ParseResult.Parsed::class.java)
        val parsed = result as ParseResult.Parsed
        assertThat(parsed.amountPaise).isEqualTo(tc.expectedPaise)
        assertThat(parsed.merchant.lowercase()).contains(tc.expectedMerchantContains.lowercase())
        assertThat(parsed.accountLast4).isEqualTo(tc.expectedLast4)
        assertThat(parsed.direction).isEqualTo(Direction.DEBIT)
        assertThat(parsed.confidence).isEqualTo(tc.expectedConfidence)
    }

    @ParameterizedTest
    @MethodSource("negativeCases")
    fun `ignores non-debit and noise SMS before regex engine`(tc: NegativeCase) {
        val result = engine.parse(RawSms(tc.sender, tc.body, 1_732_630_000_000L), rules)
        assertThat(result).isInstanceOf(ParseResult.Ignored::class.java)
        val ignored = result as ParseResult.Ignored
        assertThat(ignored.reason).isEqualTo(tc.expectedReason)
    }

    @Test
    fun `unrecognized debit SMS returns Unparsed`() {
        val result = engine.parse(
            RawSms(
                "JD-KOTAKB-S",
                "Money transferred Rs.750.00 via Kotak NetBanking Ref 999888777666",
                1_732_630_000_000L
            ),
            rules
        )
        assertThat(result).isInstanceOf(ParseResult.Unparsed::class.java)
    }

    @Test
    fun `preFilter passes charged used and fraud-footer click-here debit alerts`() {
        assertThat(
            SmsPreFilter.evaluate(
                "AD-HDFCBK",
                "Your HDFC Card XX4821 was charged Rs.499.00 at Netflix. Not you? Click here to block."
            )
        ).isEqualTo(SmsPreFilter.PreFilterResult.Pass)

        assertThat(
            SmsPreFilter.evaluate(
                "VM-KOTAKB",
                "Kotak A/c X0000 debited by 245.00 on 26-11-26 at Swiggy"
            )
        ).isEqualTo(SmsPreFilter.PreFilterResult.Pass)

        assertThat(
            SmsPreFilter.evaluate(
                "VM-ICICIB",
                "ICICI Card XX1234 used for INR 1,299.00 at Uber"
            )
        ).isEqualTo(SmsPreFilter.PreFilterResult.Pass)

        assertThat(
            SmsPreFilter.evaluate(
                "AD-HDFCBK",
                "Autopay of INR: 499.00 from A/c XX4821 for Netflix. Offer valid on annual plans."
            )
        ).isEqualTo(SmsPreFilter.PreFilterResult.Pass)

        assertThat(
            SmsPreFilter.evaluate(
                "VM-AXISBK",
                "500.00 INR debited from A/c XX8899 at Reversed Coffee. Report at https://axis.in/failed"
            )
        ).isEqualTo(SmsPreFilter.PreFilterResult.Pass)
    }

    @Test
    fun `amount parser rejects zero negative and overflow amounts`() {
        assertThat(AmountParser.parseToPaise("0")).isNull()
        assertThat(AmountParser.parseToPaise("0.00")).isNull()
        assertThat(AmountParser.parseToPaise("-120.00")).isNull()
        assertThat(AmountParser.parseToPaise("10,00,00,001.00")).isNull()
        assertThat(AmountParser.parseToPaise("1,25,450.50")).isEqualTo(12_545_050L)
        assertThat(AmountParser.parseToPaise("149.50")).isEqualTo(14_950L)
    }

    companion object {
        private val engine = SmsParserEngine()
        private lateinit var rules: List<ParserRule>

        @JvmStatic
        @BeforeAll
        fun loadRules() {
            val jsonText = GoldenSmsCorpusTest::class.java.classLoader
                .getResource("parser_rules_fallback_v1.json")!!
                .readText()
            val json = Json { ignoreUnknownKeys = true }
            rules = json.decodeFromString<RuleBundle>(jsonText).rules
        }

        @JvmStatic
        fun positiveCases(): Stream<PositiveCase> = Stream.of(
            // HDFC UPI & Cards & Bank (6)
            PositiveCase("JD-HDFCBK-S", "Rs.450.00 debited from A/c XX4821 on 26-11-26 to VPA swiggy@axisbank. Avl Bal Rs.12,400.00", 45_000L, "swiggy", "4821", ParseConfidence.HIGH),
            PositiveCase("VM-HDFCBK", "Sent Rs.1,250.50 from HDFC Bank A/c x4821 to zomato@hdfcbank on 26/11/26 Ref 431298765432", 125_050L, "zomato", "4821", ParseConfidence.HIGH),
            PositiveCase("AD-HDFCBK", "Amt Sent Rs.299 from HDFC Bank A/c XX9012 to netflix@icici on 26-11-26", 29_900L, "netflix", "9012", ParseConfidence.HIGH),
            PositiveCase("JX-HDFCBK", "Spent Rs.3,499.00 on HDFC Bank Credit Card ending 7711 at Amazon India on 26-11-26 20:15:00", 349_900L, "amazon", "7711", ParseConfidence.HIGH),
            PositiveCase("AD-HDFCBK", "Spent INR 1,899.00 on HDFC Bank Card XX7711 at Decathlon Sports on 26-11-26", 189_900L, "decathlon", "7711", ParseConfidence.HIGH),
            PositiveCase("VM-HDFCBK", "INR 2,400.00 is debited from HDFC Bank A/c XX4821 on 26-11-26 towards Bescom Bill", 240_000L, "bescom", "4821", ParseConfidence.HIGH),

            // ICICI UPI & Cards & Bank (5)
            PositiveCase("VM-ICICIB", "ICICI Bank Acct XX9012 debited for Rs 540.00 on 26-Nov-26 towards UPI/P2M/431298765432/Swiggy", 54_000L, "swiggy", "9012", ParseConfidence.HIGH),
            PositiveCase("AD-ICICIB", "ICICI Bank Acct XX9012 is debited with INR 320.00 on 26-Nov-26; Blinkit credited. UPI:431298765432", 32_000L, "blinkit", "9012", ParseConfidence.HIGH),
            PositiveCase("JD-ICICIB", "ICICI Bank Acct XX1122 debited for Rs 1,25,450.50 on 26-Nov-26 towards UPI/P2A/998877665544/Apple Store", 12_545_050L, "apple", "1122", ParseConfidence.HIGH),
            PositiveCase("VM-ICICIB", "INR 4,999.00 spent using ICICI Bank Credit Card XX5544 on 26-Nov-26 on Flipkart", 499_900L, "flipkart", "5544", ParseConfidence.HIGH),
            PositiveCase("AD-ICICIB", "Acct XX9012 debited with INR 890.00 on 26-Nov-26. Info: Apollo Pharmacy", 89_000L, "apollo", "9012", ParseConfidence.HIGH),

            // SBI UPI & Cards & Bank (5)
            PositiveCase("AD-SBIUPI", "Dear UPI user A/c X1234 debited by 245.00 on date 26Nov26 trf to Zomato Refno 431298765432", 24_500L, "zomato", "1234", ParseConfidence.HIGH),
            PositiveCase("AX-SBIUPI", "Dear UPI user A/c X5678 debited by Rs.1,100.00 on date 26Nov26 trf to Uber India Refno 998811223344", 110_000L, "uber", "5678", ParseConfidence.HIGH),
            PositiveCase("VM-SBIINB", "Your SBI A/C X1234 debited for Rs.650.00 on 26-11-26 via UPI zepto@okicici", 65_000L, "zepto", "1234", ParseConfidence.HIGH),
            PositiveCase("AD-SBICRD", "Rs.2,299.00 spent on your SBI Credit Card ending 3344 at BookMyShow on 26/11/26", 229_900L, "bookmyshow", "3344", ParseConfidence.HIGH),
            PositiveCase("AX-SBIINB", "Your A/c XX1234 is debited by INR 1,500.00 on 26-11-26 transfer to IndianOil", 150_000L, "indianoil", "1234", ParseConfidence.HIGH),

            // Axis UPI & Cards & Bank (4)
            PositiveCase("JD-AXISBK", "INR 375.00 debited from A/c no. XX8899 on 26-11-26. Info: UPI/P2M/431298765432/Rapido", 37_500L, "rapido", "8899", ParseConfidence.HIGH),
            PositiveCase("VM-AXISBK", "Rs.920.00 debited from A/c XX8899 on 26-11-26 via UPI to starbucks@okaxis", 92_000L, "starbucks", "8899", ParseConfidence.HIGH),
            PositiveCase("AD-AXISBK", "INR 640.00 spent on Axis Bank Credit Card no. XX6677 at Starbucks on 26-11-26", 64_000L, "starbucks", "6677", ParseConfidence.HIGH),
            PositiveCase("JD-AXISBK", "INR 1,850.00 debited from A/c no. XX8899 on 26-11-26 at BigBasket", 185_000L, "bigbasket", "8899", ParseConfidence.HIGH),

            // Generic UPI / Card / Bank Fallback (6)
            PositiveCase("AD-KOTAKB", "Rs.149.50 paid from A/c XX2211 to VPA chai@paytm Ref 431298765432", 14_950L, "chai@paytm", "2211", ParseConfidence.HIGH),
            PositiveCase("VM-IDFCFB", "INR 799.00 paid from Acct XX3300 to VPA spotify@icici Ref 112233445566", 79_900L, "spotify@icici", "3300", ParseConfidence.HIGH),
            PositiveCase("AD-ONECARD", "Rs.1,299.00 spent on Credit Card ending 9900 at Nykaa on 26-11-26", 129_900L, "nykaa", "9900", ParseConfidence.LOW),
            PositiveCase("VM-YESBNK", "INR 599.00 debited via Debit Card XX4455 at Airtel Payments on 26-11-26", 59_900L, "airtel", "4455", ParseConfidence.LOW),
            PositiveCase("JD-INDUSB", "₹499.00 debited from A/c XX7788 towards Netflix India on 26-11-26", 49_900L, "netflix", "7788", ParseConfidence.LOW),
            PositiveCase("AD-FEDBNK", "Rs. 2,150.00 withdrawn from A/c XX1029 at Myntra Fashion on 26-11-26", 215_000L, "myntra", "1029", ParseConfidence.LOW)
        )

        @JvmStatic
        fun negativeCases(): Stream<NegativeCase> = Stream.of(
            NegativeCase("9876543210", "Hey paid Rs.500.00 for lunch today", "PERSONAL_NUMBER"),
            NegativeCase("+91 98765 43210", "Sent Rs.1,200.00 to your account", "PERSONAL_NUMBER"),
            NegativeCase("AD-HDFCBK", "482910 is your OTP for Rs.4,500.00 transaction on HDFC Card XX4821.", "OTP_OR_AUTH"),
            NegativeCase("VM-ICICIB", "Use verification code 991234 to authorize INR 2,500.00. Do not share CVV.", "OTP_OR_AUTH"),
            NegativeCase("AX-SBIINB", "Your MPIN reset One Time Password is 654321.", "OTP_OR_AUTH"),
            NegativeCase("AD-HDFCBK", "Transaction of Rs.450.00 on HDFC Card XX4821 failed due to timeout.", "FAILED_OR_DECLINED"),
            NegativeCase("VM-ICICIB", "Your txn of INR 1,299.00 on Card XX9012 was declined due to insufficient balance.", "FAILED_OR_DECLINED"),
            NegativeCase("AX-SBIUPI", "UPI payment of Rs.500.00 to swiggy@axis was unsuccessful.", "FAILED_OR_DECLINED"),
            NegativeCase("JD-AXISBK", "Rs.1,500.00 reversed to Axis A/c XX8899 for rejected txn.", "FAILED_OR_DECLINED"),
            NegativeCase("AD-HDFCBK", "HDFC Credit Card XX4821 Statement is generated. Total due Rs.12,450.00, Min due Rs.625.00.", "PROMO_OR_REMINDER"),
            NegativeCase("JD-AXISBK", "Pre-approved loan up to Rs.5,00,000! Apply now.", "PROMO_OR_REMINDER"),
            NegativeCase("AD-SBIINB", "Cashback up to Rs.500 on SBI Card! Offer valid till 30-Nov-26.", "PROMO_OR_REMINDER"),
            NegativeCase("VM-AIRTEL", "Your Airtel bill of Rs.599.00 is due on 10-Dec-26. Click here to pay.", "PROMO_OR_REMINDER"),
            NegativeCase("AD-ICICIB", "Available balance is INR 45,230.50 in your ICICI Bank A/c XX4821.", "BALANCE_ENQUIRY"),
            NegativeCase("AX-SBIINB", "Avail bal is Rs.12,340.00 in SBI A/c XX5678.", "BALANCE_ENQUIRY")
        )
    }

    @Test
    fun `parses credit salary refund and cashback SMS when includeCredits is enabled and ignores when disabled`() {
        val salarySms = RawSms(
            "AD-HDFCBK",
            "INR 25,000.00 credited to HDFC Bank A/c XX4821 on 26-11-26 by Salary.",
            1_732_630_000_000L
        )
        val parsedSalary = engine.parse(salarySms, rules, includeCredits = true) as ParseResult.Parsed
        assertThat(parsedSalary.direction).isEqualTo(Direction.CREDIT)
        assertThat(parsedSalary.amountPaise).isEqualTo(2_500_000L)
        assertThat(parsedSalary.accountLast4).isEqualTo("4821")
        assertThat(parsedSalary.merchant.lowercase()).contains("salary")

        val ignoredWhenDisabled = engine.parse(salarySms, rules, includeCredits = false) as ParseResult.Ignored
        assertThat(ignoredWhenDisabled.reason).isEqualTo("NOT_A_DEBIT_ALERT")

        val refundSms = RawSms(
            "AD-HDFCBK",
            "Refund of Rs.499.00 credited to HDFC Card XX7711 from Amazon India.",
            1_732_630_000_000L
        )
        val parsedRefund = engine.parse(refundSms, rules, includeCredits = true) as ParseResult.Parsed
        assertThat(parsedRefund.direction).isEqualTo(Direction.CREDIT)
        assertThat(parsedRefund.amountPaise).isEqualTo(49_900L)
        assertThat(parsedRefund.merchant.lowercase()).contains("amazon")
    }
}

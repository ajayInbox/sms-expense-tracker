package com.tracker.parser

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SmsMaskerTest {

    @Test
    fun `masks amounts account last4 UTRs VPAs dates and URLs without PII leakage`() {
        val raw = "Sent Rs. 1,25,450.50 from Kotak Bank A/c XX4821 to rahul.sharma@okaxis on 26-11-2026. " +
            "UPI Ref 431298765432. Call +919876543210 or visit https://kotak.com/track?id=9912."

        val masked = SmsMasker.mask(raw)

        assertThat(masked).doesNotContain("1,25,450.50")
        assertThat(masked).doesNotContain("4821")
        assertThat(masked).doesNotContain("rahul.sharma@okaxis")
        assertThat(masked).doesNotContain("431298765432")
        assertThat(masked).doesNotContain("9876543210")
        assertThat(masked).doesNotContain("26-11-2026")
        assertThat(masked).doesNotContain("kotak.com")

        assertThat(masked).contains("Rs. 8,88,888.88")
        assertThat(masked).contains("XX0000")
        assertThat(masked).contains("merchant@upi")
        assertThat(masked).contains("11-01-2025")
        assertThat(masked).contains("999999999999")
        assertThat(masked).contains("https://example.com/link")
    }

    @Test
    fun `masks standalone card ending digits and MMM date format`() {
        val raw = "INR 499.00 spent on Card ending 7711 on 26-Nov-26 at Netflix."
        val masked = SmsMasker.mask(raw)

        assertThat(masked).doesNotContain("499.00")
        assertThat(masked).doesNotContain("7711")
        assertThat(masked).doesNotContain("26-Nov-26")
        assertThat(masked).contains("INR 888.88")
        assertThat(masked).contains("ending 0000")
        assertThat(masked).contains("11-Jan-25")
    }

    @Test
    fun `masks block footer card last4 and preserves +919999999999 phone mask`() {
        val raw = "Spent INR 1299 using Axis Bank Credit Card no. XX6151 on 06-12-26 21:44:27 IST at Flipkart. " +
            "Avl limit: INR 50000.00. Not you? SMS BLOCK 6151 to +919876543210."
        val masked = SmsMasker.mask(raw)

        assertThat(masked).doesNotContain("6151")
        assertThat(masked).doesNotContain("9876543210")
        assertThat(masked).contains("SMS BLOCK 0000 to +919999999999.")
    }

    @Test
    fun `masks unprefixed amounts after verbs and before trailing currency tokens`() {
        val verbMsg = "Your A/c XX4821 debited by 500.00 on 26-11-26. Also spent 1,299 at Amazon and charged 250.50."
        val maskedVerb = SmsMasker.mask(verbMsg)

        assertThat(maskedVerb).doesNotContain("500.00")
        assertThat(maskedVerb).doesNotContain("1,299")
        assertThat(maskedVerb).doesNotContain("250.50")
        assertThat(maskedVerb).contains("debited by 888.88")
        assertThat(maskedVerb).contains("spent 8,888")
        assertThat(maskedVerb).contains("charged 888.88.")
        assertThat(maskedVerb).contains("11-01-25")

        val suffixMsg = "500.00 INR debited from A/c XX4821; 1,250 Rs. paid at Swiggy on 26/11/2026."
        val maskedSuffix = SmsMasker.mask(suffixMsg)

        assertThat(maskedSuffix).doesNotContain("500.00")
        assertThat(maskedSuffix).doesNotContain("1,250")
        assertThat(maskedSuffix).contains("888.88 INR debited")
        assertThat(maskedSuffix).contains("8,888 Rs. paid")
        assertThat(maskedSuffix).contains("11/01/2025")
    }

    @Test
    fun `masks single-asterisk accounts 6-digit refs dotted UPIs spaced phones card numbers short URLs and colon amounts`() {
        val raw = "Sent Rs-500.00 INR:120 from A/C *4821 (account 7711, ending in 4321) to pay@sbi.upi Ref 123456. " +
            "Card 4111 1111 1111 1111 exp 09/28. Call +91 98765 43210 or 022-23456789. " +
            "Avl Bal: 45,230.00. Refunded by 250.00 on 2026-12-05. Visit hdfcbk.io/abc123"

        val masked = SmsMasker.mask(raw)

        assertThat(masked).doesNotContain("500.00")
        assertThat(masked).doesNotContain("120")
        assertThat(masked).doesNotContain("4821")
        assertThat(masked).doesNotContain("7711")
        assertThat(masked).doesNotContain("4321")
        assertThat(masked).doesNotContain("pay@sbi.upi")
        assertThat(masked).doesNotContain("user@example.com")
        assertThat(masked).doesNotContain("123456")
        assertThat(masked).doesNotContain("4111")
        assertThat(masked).doesNotContain("09/28")
        assertThat(masked).doesNotContain("98765")
        assertThat(masked).doesNotContain("23456789")
        assertThat(masked).doesNotContain("45,230.00")
        assertThat(masked).doesNotContain("250.00")
        assertThat(masked).doesNotContain("2026-12-05")
        assertThat(masked).doesNotContain("hdfcbk.io")

        assertThat(masked).contains("*0000")
        assertThat(masked).contains("merchant@upi")
        assertThat(masked).contains("Ref 999999")
        assertThat(masked).contains("9999 9999 9999 9999")
        assertThat(masked).contains("+91 99999 99999")
        assertThat(masked).contains("999-99999999")
        assertThat(masked).contains("https://example.com/link")

        // Verify idempotency (re-masking on repository submit does not corrupt template)
        assertThat(SmsMasker.mask(masked)).isEqualTo(masked)
    }
}

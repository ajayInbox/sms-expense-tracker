package com.tracker.parser

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SmsFingerprinterTest {

    @Test
    fun `3-second timestamp delta in same minute produces identical fingerprint`() {
        val minuteStartMs = (1_732_630_020_000L / 60_000L) * 60_000L
        val liveTimestamp = minuteStartMs + 12_000L
        val inboxTimestamp = minuteStartMs + 15_000L

        val fpLive = SmsFingerprinter.fingerprint("JD-HDFCBK-S", "Rs.450.00 debited   from A/c XX4821", liveTimestamp)
        val fpInbox = SmsFingerprinter.fingerprint("jd-hdfcbk-s", "  Rs.450.00 debited from A/c XX4821  ", inboxTimestamp)

        assertThat(fpLive).isEqualTo(fpInbox)
        assertThat(fpLive).hasLength(64)
    }

    @Test
    fun `different minute buckets produce distinct fingerprints`() {
        val minuteStartMs = (1_732_630_020_000L / 60_000L) * 60_000L
        val fp1 = SmsFingerprinter.fingerprint("JD-HDFCBK-S", "Rs.450.00 debited", minuteStartMs)
        val fp2 = SmsFingerprinter.fingerprint("JD-HDFCBK-S", "Rs.450.00 debited", minuteStartMs + 60_000L)

        assertThat(fp1).isNotEqualTo(fp2)
    }
}

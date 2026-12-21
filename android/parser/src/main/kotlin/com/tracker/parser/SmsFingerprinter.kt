package com.tracker.parser

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

object SmsFingerprinter {
    private val NON_ALNUM = Regex("[^A-Z0-9]")
    private val MULTI_SPACE = Regex("\\s+")

    fun fingerprint(sender: String, body: String, timestampMs: Long): String {
        val normSender = sender.trim().uppercase(Locale.ROOT).replace(NON_ALNUM, "")
        val normBody = body.trim().replace(MULTI_SPACE, " ")
        val minuteBucket = timestampMs / 60_000L
        return sha256("$normSender|$normBody|$minuteBucket")
    }

    fun adjacentFingerprints(sender: String, body: String, timestampMs: Long): List<String> {
        val normSender = sender.trim().uppercase(Locale.ROOT).replace(NON_ALNUM, "")
        val normBody = body.trim().replace(MULTI_SPACE, " ")
        val minuteBucket = timestampMs / 60_000L
        return listOf(minuteBucket - 1L, minuteBucket, minuteBucket + 1L)
            .filter { it >= 0L }
            .map { sha256("$normSender|$normBody|$it") }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

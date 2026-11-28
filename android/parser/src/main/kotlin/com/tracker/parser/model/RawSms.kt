package com.tracker.parser.model

data class RawSms(
    val sender: String,
    val body: String,
    val receivedAtMillis: Long
)

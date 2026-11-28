package com.tracker.parser.model

import kotlinx.serialization.Serializable

@Serializable
enum class RuleTier(val order: Int) {
    UPI(1),
    BANK_TEMPLATE(2),
    GENERIC(3)
}

@Serializable
enum class InstrumentType {
    BANK_ACCOUNT,
    CREDIT_CARD,
    UPI,
    WALLET
}

@Serializable
enum class Direction {
    DEBIT,
    CREDIT
}

@Serializable
enum class ParseConfidence {
    HIGH,
    MEDIUM,
    LOW
}

@Serializable
data class ParserRule(
    val ruleKey: String,
    val bankName: String,
    val tier: RuleTier,
    val senderPattern: String,
    val bodyPattern: String,
    val directionDefault: Direction = Direction.DEBIT,
    val instrumentType: InstrumentType,
    val priority: Int = 50,
    val version: Long = 1L,
    val isActive: Boolean = true
)

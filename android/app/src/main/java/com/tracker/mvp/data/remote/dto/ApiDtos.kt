package com.tracker.mvp.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class RegisterRequestDto(
    val email: String,
    val password: String,
    val fullName: String
)

@Serializable
data class LoginRequestDto(
    val email: String,
    val password: String
)

@Serializable
data class RefreshRequestDto(
    val refreshToken: String
)

@Serializable
data class LogoutRequestDto(
    val refreshToken: String
)

@Serializable
data class UserDto(
    val id: String,
    val email: String,
    val fullName: String,
    val role: String
)

@Serializable
data class AuthResponseDto(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
    val user: UserDto
)

@Serializable
data class RefreshResponseDto(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long
)

@Serializable
data class ParserRuleDto(
    val ruleKey: String,
    val bankName: String,
    val tier: String,
    val senderPattern: String,
    val bodyPattern: String,
    val directionDefault: String,
    val instrumentType: String,
    val priority: Int,
    val version: Long,
    val isActive: Boolean,
    val sourceReportId: String? = null
)

@Serializable
data class RulesSyncResponseDto(
    val latestVersion: Long,
    val rules: List<ParserRuleDto>
)

@Serializable
data class ExpenseBatchItemDto(
    val id: String,
    val smsFingerprint: String?,
    val status: String,
    val source: String,
    val amountPaise: Long,
    val currency: String = "INR",
    val direction: String = "DEBIT",
    val merchant: String,
    val paymentInstrument: String?,
    val accountLast4: String?,
    val categoryId: String,
    val occurredAt: String,
    val parserRuleKey: String?,
    val parseConfidence: String = "HIGH",
    val notes: String? = null,
    val rememberMerchantCategory: Boolean? = null
)

@Serializable
data class ExpenseBatchRequestDto(
    val items: List<ExpenseBatchItemDto>
)

@Serializable
data class BatchItemErrorDto(
    val id: String,
    val code: String,
    val message: String
)

@Serializable
data class ExpenseBatchResponseDto(
    val createdIds: List<String>,
    val duplicateIds: List<String>,
    val errors: List<BatchItemErrorDto> = emptyList(),
    val duplicateServerIds: Map<String, String> = emptyMap()
)

@Serializable
data class PatchExpenseRequestDto(
    val status: String? = null,
    val amountPaise: Long? = null,
    val direction: String? = null,
    val merchant: String? = null,
    val paymentInstrument: String? = null,
    val accountLast4: String? = null,
    val categoryId: String? = null,
    val occurredAt: String? = null,
    val notes: String? = null,
    val rememberMerchantCategory: Boolean? = null,
    val deleted: Boolean? = null
)

@Serializable
data class ExpenseDto(
    val id: String,
    val smsFingerprint: String? = null,
    val status: String,
    val source: String,
    val amountPaise: Long,
    val currency: String = "INR",
    val direction: String = "DEBIT",
    val merchant: String,
    val paymentInstrument: String? = null,
    val accountLast4: String? = null,
    val categoryId: String,
    val occurredAt: String,
    val parserRuleKey: String? = null,
    val parseConfidence: String = "HIGH",
    val notes: String? = null,
    val deleted: Boolean = false,
    val createdAt: String,
    val updatedAt: String
)

@Serializable
data class ExpensePageResponseDto(
    val items: List<ExpenseDto>,
    val serverTime: String,
    val hasMore: Boolean,
    val nextCursor: String? = null
)

@Serializable
data class CategoryDto(
    val id: String,
    val name: String,
    val iconKey: String,
    val colorHex: String,
    val isSystem: Boolean,
    val sortOrder: Int
)

@Serializable
data class CreateCategoryRequestDto(
    val name: String,
    val iconKey: String,
    val colorHex: String
)

@Serializable
data class UpsertMerchantRuleRequestDto(
    val keyword: String,
    val categoryId: String
)

@Serializable
data class MerchantRuleDto(
    val id: String,
    val keyword: String,
    val categoryId: String,
    val priority: Int,
    val isUserOverride: Boolean = false,
    val updatedAt: String
)

@Serializable
data class SubmitUnparsedReportRequestDto(
    val senderHeader: String,
    val maskedBody: String,
    val failureReason: String,
    val clientRulesVersion: Long
)

@Serializable
data class SubmitUnparsedReportResponseDto(
    val reportId: String,
    val status: String,
    val occurrenceCount: Int
)

@Serializable
data class VerifyFailedRequestDto(
    val ruleKey: String? = null,
    val clientRulesVersion: Long,
    val failureReason: String
)

@Serializable
data class VerifyFailedResponseDto(
    val reportId: String,
    val status: String,
    val clientVerifyFailures: Int,
    val deactivatedRuleKey: String? = null
)

@Serializable
data class ApiErrorDto(
    val code: String,
    val message: String,
    val requestId: String? = null,
    val timestamp: String? = null
)

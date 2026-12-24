package com.example.student_wallet.core.domain.payment

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Match a single complete reference, never a substring of another identifier. */
object PaymentCodes {
    const val LENGTH = 10
    private val token = Regex("(?<![A-Z0-9])SW[A-F0-9]{8}(?![A-Z0-9])")

    fun extract(text: String): String? =
        token.findAll(text.uppercase()).map { it.value }.distinct().singleOrNull()

    fun valid(code: String) = token.matches(code)
}

data class PaymentNotice(val code: String, val amount: Long, val at: Long, val fingerprint: String)

data class PaymentInboxState(
    val enabled: Boolean = false,
    val credits: List<PaymentNotice> = emptyList(),
    val unavailable: Boolean = false,
)

interface PaymentNoticeInbox {
    val state: Flow<PaymentInboxState>
    suspend fun finish(fingerprint: String)

    object Disabled : PaymentNoticeInbox {
        override val state = flowOf(PaymentInboxState())
        override suspend fun finish(fingerprint: String) = Unit
    }
}

fun interface PaymentCodeDirectory {
    fun observe(): Flow<Set<String>>
}

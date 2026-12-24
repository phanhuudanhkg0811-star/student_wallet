package com.example.student_wallet.core.domain.payment

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Match a single complete reference, never a substring of another identifier. */
object PaymentCodes {
    const val LENGTH = 10
    private val token = Regex("(?<![A-Z0-9])SW[A-F0-9]{8}(?![A-Z0-9])")
    private val expenseToken = Regex("(?<![A-Z0-9])SX[A-F0-9]{8}(?![A-Z0-9])")

    /** Reference of money coming in (F22). */
    fun extract(text: String): String? = token.single(text)

    /** Reference of money going out (F16). */
    fun extractExpense(text: String): String? = expenseToken.single(text)

    fun valid(code: String) = token.matches(code)

    private fun Regex.single(text: String) = findAll(text.uppercase()).map { it.value }.distinct().singleOrNull()
}

data class PaymentNotice(val code: String, val amount: Long, val at: Long, val fingerprint: String)

/** Money going out. Many banks leave out the transfer content, so [code] is often missing. */
data class DebitNotice(val code: String?, val amount: Long, val at: Long, val fingerprint: String)

data class PaymentInboxState(
    val enabled: Boolean = false,
    val credits: List<PaymentNotice> = emptyList(),
    val debits: List<DebitNotice> = emptyList(),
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

/** Codes in both directions that the QR screens still own, so no other screen records them. */
fun interface PaymentCodeDirectory {
    fun observe(): Flow<Set<String>>
}

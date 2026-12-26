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

/** [source] is the package of the app that reported it. */
data class PaymentNotice(val code: String, val amount: Long, val at: Long, val fingerprint: String, val source: String? = null)

/** Money going out. Many banks leave out the transfer content, so [code] is often missing. */
data class DebitNotice(
    val code: String?,
    val amount: Long,
    val at: Long,
    val fingerprint: String,
    val source: String? = null,
    /** Words of the transfer details that can be an account number, in capitals. Often the receiver is among them. */
    val mentions: Set<String> = emptySet(),
)

data class PaymentInboxState(
    val enabled: Boolean = false,
    val credits: List<PaymentNotice> = emptyList(),
    val debits: List<DebitNotice> = emptyList(),
    val unavailable: Boolean = false,
    /** Packages the user chose to read. */
    val sources: Set<String> = emptySet(),
    /** False while Android does not deliver notifications, even though the user allowed it. */
    val connected: Boolean = true,
    /** The user wants an exact match of code, amount and bank to be recorded without asking. */
    val autoRecord: Boolean = false,
)

interface PaymentNoticeInbox {
    val state: Flow<PaymentInboxState>
    suspend fun finish(fingerprint: String)

    suspend fun select(source: String, enabled: Boolean) = Unit
    suspend fun setAutoRecord(enabled: Boolean) = Unit

    /** Asks Android to deliver notifications again. Some phones stop after an update or to save battery. */
    fun reconnect() = Unit

    object Disabled : PaymentNoticeInbox {
        override val state = flowOf(PaymentInboxState())
        override suspend fun finish(fingerprint: String) = Unit
    }
}

/** Codes in both directions that the QR screens still own, so no other screen records them. */
fun interface PaymentCodeDirectory {
    fun observe(): Flow<Set<String>>
}

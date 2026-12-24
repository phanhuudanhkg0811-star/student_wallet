package com.example.student_wallet.feature.scanner.qr.pay

import java.io.IOException
import kotlinx.coroutines.flow.Flow

/** What the app knows for certain. Evidence from a bank is read again each time, never stored as fact. */
internal enum class PayStatus { DRAFT, WAITING, RECORDED, NOT_PAID, DUPLICATE }

internal enum class LaunchKind { PREFILLED, APP_ONLY, MANUAL }

/** Who confirmed the recorded expense. None of them proves that the receiver got the money. */
internal enum class RecordSource { SEPAY_AUTO, SEPAY, NOTICE, MANUAL }

internal data class PaySession(
    val id: String,
    val bankBin: String,
    val accountNumber: String,
    val recipientName: String?,
    val amount: Long,
    /** Content printed in the code. It is sent unchanged. */
    val content: String?,
    val codeAllowed: Boolean,
    val categoryId: Long,
    val categoryName: String,
    val categoryEmoji: String,
    val note: String,
    val createdAt: Long,
    val bankId: String? = null,
    val code: String? = null,
    val launch: LaunchKind? = null,
    /** The evidence source accepted the code before the bank app was opened. */
    val registered: Boolean = false,
    val autoRecord: Boolean = false,
    val status: PayStatus = PayStatus.DRAFT,
    val transactionId: Long? = null,
    val recordedBy: RecordSource? = null,
    val closedAt: Long? = null,
) {
    val transferContent: String get() = content ?: code.orEmpty()
    val open: Boolean get() = status == PayStatus.WAITING

    // The account number stays out of logs.
    override fun toString() = "PaySession($id, $status)"
}

internal data class PayData(
    val sessions: List<PaySession> = emptyList(),
    val lastBank: String? = null,
    val autoRecord: Boolean = false,
) {
    fun find(id: String) = sessions.firstOrNull { it.id == id }

    fun change(id: String, transform: (PaySession) -> PaySession) =
        copy(sessions = sessions.map { if (it.id == id) transform(it) else it })
}

internal interface PayStore {
    val data: Flow<PayData>

    /** @throws IOException when the data cannot be written. */
    suspend fun update(transform: (PayData) -> PayData)
}

internal enum class SignalSource { SEPAY, NOTICE }

/** One debit reported by a source. [key] is the SePay transaction ID or the notification fingerprint. */
internal data class DebitSignal(
    val source: SignalSource,
    val key: String,
    val amount: Long,
    val at: Long,
    val code: String? = null,
    val bankId: String? = null,
) {
    /** Notifications keep the plain fingerprint, so the Budget import shares the same claim. */
    val claim: String get() = if (source == SignalSource.SEPAY) "sepay:$key" else key
}

internal class EvidenceException : IOException()

/** Reports money leaving the user's own account. */
internal interface ExpenseEvidence {
    val available: Boolean

    /** @throws EvidenceException when the code could not be registered. */
    suspend fun register(session: PaySession)

    /** @throws EvidenceException when the source cannot be reached. */
    suspend fun find(session: PaySession): List<DebitSignal>

    object None : ExpenseEvidence {
        override val available = false
        override suspend fun register(session: PaySession) = throw EvidenceException()
        override suspend fun find(session: PaySession) = emptyList<DebitSignal>()
    }
}

/** Opens a bank app. The result says how it was opened and nothing about the payment. */
internal interface BankLauncher {
    fun kind(session: PaySession, bank: PayBank): LaunchKind
    fun open(session: PaySession, bank: PayBank): LaunchKind
}

package com.example.student_wallet.feature.scanner.qr.pay

import java.io.IOException
import kotlinx.coroutines.flow.Flow

/** What the app knows for certain. Evidence from a bank is read again each time, never stored as fact. */
internal enum class PayStatus { DRAFT, WAITING, RECORDED, NOT_PAID, DUPLICATE }

/** With [QR_IMAGE] the bank app scans a picture the wallet saved, because it cannot be filled in. */
internal enum class LaunchKind { PREFILLED, QR_IMAGE, APP_ONLY, MANUAL }

/** Who confirmed the recorded expense. None of them proves that the receiver got the money. */
internal enum class RecordSource { SEPAY_AUTO, SEPAY, NOTICE, MANUAL, NOTICE_AUTO }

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
    /** Text of the scanned code. */
    val original: String? = null,
    /** The code has no bank account that can be filled in, so it is only handed over as an image. */
    val imageOnly: Boolean = false,
) {
    val transferContent: String get() = content ?: code.orEmpty()
    val open: Boolean get() = status == PayStatus.WAITING

    /** The bank named the receiver of this payment. A short number could be anything. */
    fun isPaidTo(mentions: Set<String>) = accountNumber.length >= MIN_ACCOUNT && accountNumber.uppercase() in mentions

    // The account number stays out of logs.
    override fun toString() = "PaySession($id, $status)"

    private companion object {
        const val MIN_ACCOUNT = 6
    }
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
    /** The source later reported different data under the same key. */
    val changed: Boolean = false,
    val mentions: Set<String> = emptySet(),
) {
    /** Notifications keep the plain fingerprint, so the Budget import shares the same claim. */
    val claim: String get() = if (source == SignalSource.SEPAY) "sepay:$key" else key
}

internal class EvidenceException : IOException()

/** Reports money leaving the user's own account. */
internal interface ExpenseEvidence {
    val state: Flow<EvidenceState>

    /** @throws EvidenceException when the code could not be registered. */
    suspend fun register(session: PaySession)

    suspend fun find(session: PaySession): Evidence

    /** Clears notifications that belong to a finished payment from the shared inbox. */
    suspend fun finish(signals: List<DebitSignal>) = Unit
}

/** [notices] covers every bank. [banks] are the ones whose debits can be tied to the app's code. */
internal data class EvidenceState(
    val notices: Boolean = false,
    val banks: Set<String> = emptySet(),
    /** The user lets an exact notification record the expense. */
    val noticesRecord: Boolean = false,
) {
    fun covers(bankId: String?): Boolean = notices || bankId in banks
}

/** [offline] means one source did not answer. Signals from the others are still valid. */
internal data class Evidence(val signals: List<DebitSignal> = emptyList(), val offline: Boolean = false)

/** Opens a bank app. The result says how it was opened and nothing about the payment. */
internal interface BankLauncher {
    /** Banks the user can pay from. */
    val banks: List<PayBank> get() = PayBanks.all

    /** Ids of the ones on this phone. */
    fun installed(): Set<String> = emptySet()

    /** Whether a scanned code can be handed to another app as an image. */
    val savesImages: Boolean get() = false

    fun kind(session: PaySession, bank: PayBank): LaunchKind
    suspend fun open(session: PaySession, bank: PayBank): LaunchKind

    /** Opens the app without filling anything in, with an image to scan when possible. */
    suspend fun openByImage(session: PaySession, bank: PayBank): LaunchKind = open(session, bank)
}

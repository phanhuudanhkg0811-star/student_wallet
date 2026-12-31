package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.core.data.local.entity.BankImportEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.data.local.entity.toDomain
import com.example.student_wallet.core.data.local.entity.toEntity
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val RECOVERY_CATEGORY = "Thu hồi nợ"

internal fun RepaymentRequest.income(at: Long, categoryId: Long, emoji: String) = Transaction(
    amount = amount,
    type = TransactionType.INCOME,
    categoryId = categoryId,
    categoryName = RECOVERY_CATEGORY,
    categoryEmoji = emoji,
    note = listOf(debtorName, content).filter { it.isNotBlank() }.joinToString(" · "),
    paymentMethod = if (byCash) PaymentMethod.CASH else PaymentMethod.BANK_TRANSFER,
    timestampEpochMillis = at,
)

internal fun RepaymentRequest.matchesIncome(row: Transaction): Boolean =
    walletTransactionId == row.id && paidAtEpochMillis != null &&
        row == income(paidAtEpochMillis, row.categoryId, row.categoryEmoji).copy(id = row.id)

internal fun DebtData.replace(id: String, by: List<RepaymentRequest>) =
    copy(requests = requests.flatMap { if (it.id == id) by else listOf(it) })

internal interface DebtWallet {
    fun observe(id: Long): Flow<Transaction?>
    suspend fun post(request: RepaymentRequest, at: Long, link: suspend (Long) -> Unit)
    suspend fun reverse(request: RepaymentRequest)
}

internal class RoomDebtWallet(private val db: AppDatabase) : DebtWallet {
    private val transactions = db.transactionDao()

    override fun observe(id: Long) = transactions.observeById(id).map { it?.toDomain() }

    override suspend fun post(request: RepaymentRequest, at: Long, link: suspend (Long) -> Unit) {
        db.withTransaction {
            request.notificationId?.let { fingerprint ->
                if (db.budgetDao().claimBankImport(BankImportEntity(fingerprint)) == -1L) throw AlreadyPosted()
            }
            val categories = db.categoryDao()
            val income = TransactionType.INCOME.name
            val category = categories.findByName(income, RECOVERY_CATEGORY) ?: run {
                val new = CategoryEntity(name = RECOVERY_CATEGORY, emoji = "↩️", type = income, colorHex = 0xFF00855FL)
                new.copy(id = categories.insert(new))
            }
            val row = request.income(at, category.id, category.emoji)
            // Persist Room's generated ID before commit. A failed DataStore write rolls back the insert.
            link(transactions.insert(row.toEntity()))
        }
    }

    override suspend fun reverse(request: RepaymentRequest) {
        val id = requireNotNull(request.walletTransactionId)
        db.withTransaction {
            val row = transactions.findById(id)?.toDomain() ?: return@withTransaction
            if (!request.matchesIncome(row)) throw IncomeChanged()
            check(transactions.softDelete(id) == 1 && transactions.deleteIfDeleted(id) == 1)
        }
    }
}

internal class AlreadyPosted : Exception()
internal class IncomeChanged : Exception()
internal class CashEditCompensationFailed(cause: Throwable) : Exception(cause)
private class StaleCashEdit : Exception()

/** Serializes the latest-state check and posting across all open Scanner screens. */
internal class DebtPayments(
    private val store: DebtStore,
    private val wallet: DebtWallet,
    val inbox: PaymentNoticeInbox = PaymentNoticeInbox.Disabled,
    val server: PaymentServer = PaymentServer.Disabled,
) {
    private val mutex = Mutex()

    fun observe(id: Long) = wallet.observe(id)

    suspend fun editForCash(
        original: RepaymentRequest,
        remainder: RepaymentRequest?,
        cash: RepaymentRequest,
        at: Long,
    ): Boolean = mutex.withLock {
        if (original.isPaid || original !in store.data.first().requests) return false

        val paid = cash.copy(paidAtEpochMillis = at, notificationId = null, serverVersion = null)
        val replacements = listOfNotNull(remainder, paid)
        val ids = replacements.mapTo(mutableSetOf()) { it.id }
        val codes = replacements.mapNotNullTo(mutableSetOf()) { it.paymentCode }
        suspend fun save(transactionId: Long?): List<RepaymentRequest> {
            val saved = listOfNotNull(remainder, paid.copy(walletTransactionId = transactionId))
            store.update { data ->
                if (data.requests.firstOrNull { it.id == original.id } != original ||
                    data.requests.any { it.id in ids || it.paymentCode in codes } ||
                    ids.size != replacements.size || codes.size != replacements.size
                ) throw StaleCashEdit()
                data.replace(original.id, saved)
            }
            return saved
        }

        currentCoroutineContext().ensureActive()
        val committed = try {
            withContext(NonCancellable) {
                if (cash.recordInWallet && cash.amount in 1..TransactionDrafts.MAX_AMOUNT) {
                    var linked: List<RepaymentRequest>? = null
                    try {
                        wallet.post(cash.copy(notificationId = null), at) { linked = save(it) }
                    } catch (error: Throwable) {
                        val saved = linked ?: throw error
                        try {
                            // Room rolled back after the link was saved. Only replace our exact rows.
                            store.update { data ->
                                check(data.requests.filter { it.id in ids } == saved &&
                                    data.requests.none { it.id == original.id ||
                                        original.paymentCode != null && it.paymentCode == original.paymentCode }
                                ) { "Cash edit rows changed before rollback" }
                                val restored = data.replace(saved.first().id, listOf(original))
                                restored.copy(requests = restored.requests.filterNot { it.id in ids })
                            }
                        } catch (restore: Exception) {
                            if (error is CancellationException) {
                                error.addSuppressed(restore)
                                throw error
                            }
                            if (restore is CancellationException) {
                                restore.addSuppressed(error)
                                throw restore
                            }
                            throw CashEditCompensationFailed(error).apply { addSuppressed(restore) }
                        }
                        throw error
                    }
                } else {
                    save(null)
                }
            }
            true
        } catch (_: StaleCashEdit) {
            false
        }
        currentCoroutineContext().ensureActive()
        committed
    }

    suspend fun setPaid(intent: DebtIntent.SetPaid, at: Long): Boolean {
        val server = if (intent.paid && intent.seenServer != null) latestServer(intent) else null
        if (server != intent.seenServer.takeIf { intent.paid }) return false
        return apply(intent, at, server?.takeIf { it.status == ServerStatus.MATCHED }?.version)
    }

    /** A new result blocks this confirmation. Without a connection the user decides on what they saw. */
    private suspend fun latestServer(intent: DebtIntent.SetPaid): ServerPayment? {
        val request = store.data.first().requests.firstOrNull { it.id == intent.id } ?: return null
        return try {
            server.check(request)
        } catch (_: ServerException) {
            intent.seenServer
        }
    }

    private suspend fun apply(intent: DebtIntent.SetPaid, at: Long, serverVersion: Int?): Boolean = mutex.withLock {
        val request = store.data.first().requests.firstOrNull { it.id == intent.id } ?: return false
        if (request.isPaid == intent.paid || request.walletTransactionId != intent.expectedTransactionId) return false

        val noticeId = intent.notificationId
        if (!intent.paid && noticeId != null) return false
        if (intent.paid) {
            // A notification can arrive or disappear while the confirmation sheet is open.
            val current = request.review(inbox.state.first())
            if (current.exact?.fingerprint != noticeId) return false
            val manual = if (current.noticesNeedCheck) current.candidates.mapTo(mutableSetOf()) { it.fingerprint }
                else emptySet()
            if (manual != intent.manuallyReviewed) return false
        }

        suspend fun save(transactionId: Long?) {
            store.update { data ->
                val current = data.requests.firstOrNull { it.id == request.id }
                check(current != null && current == request.copy(receiptPath = current.receiptPath))
                data.updateRequest(request.id) {
                    it.copy(
                        paidAtEpochMillis = at.takeIf { intent.paid },
                        walletTransactionId = transactionId,
                        notificationId = noticeId,
                        serverVersion = serverVersion,
                        // Taken back means the money never came, so it is owed like any other.
                        byCash = it.byCash && intent.paid,
                    )
                }
            }
        }

        if (intent.paid && intent.recordInWallet) {
            require(request.amount in 1..TransactionDrafts.MAX_AMOUNT)
            var linked = false
            withContext(NonCancellable) {
                try {
                    wallet.post(request.copy(notificationId = noticeId), at) { txId ->
                        save(txId)
                        linked = true
                    }
                } catch (error: Throwable) {
                    if (linked) {
                        // Room rolled back after DataStore saved the link; restore the prior request state.
                        runCatching {
                            store.update { data ->
                                data.updateRequest(request.id) { current ->
                                    current.copy(
                                        paidAtEpochMillis = request.paidAtEpochMillis,
                                        walletTransactionId = request.walletTransactionId,
                                        notificationId = request.notificationId,
                                        serverVersion = request.serverVersion,
                                    )
                                }
                            }
                        }
                    }
                    throw error
                }
            }
        } else {
            withContext(NonCancellable) {
                // Remove the income first. A retry after interruption can clear a missing link safely.
                if (request.walletTransactionId != null) wallet.reverse(request)
                save(null)
            }
        }
        if (noticeId != null) {
            withContext(NonCancellable) {
                try {
                    inbox.finish(noticeId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The payment is committed. The directory and Room claim still block a second import.
                }
            }
        }
        true
    }
}

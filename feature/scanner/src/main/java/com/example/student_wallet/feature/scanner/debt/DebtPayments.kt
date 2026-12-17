package com.example.student_wallet.feature.scanner.debt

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
    paymentMethod = PaymentMethod.BANK_TRANSFER,
    timestampEpochMillis = at,
)

internal fun RepaymentRequest.matchesIncome(row: Transaction): Boolean =
    walletTransactionId == row.id && paidAtEpochMillis != null &&
        row == income(paidAtEpochMillis, row.categoryId, row.categoryEmoji).copy(id = row.id)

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

internal class IncomeChanged : Exception()

/** Serializes the latest-state check and posting across all open Scanner screens. */
internal class DebtPayments(private val store: DebtStore, private val wallet: DebtWallet) {
    private val mutex = Mutex()

    fun observe(id: Long) = wallet.observe(id)

    suspend fun setPaid(intent: DebtIntent.SetPaid, at: Long): Boolean = mutex.withLock {
        val request = store.data.first().requests.firstOrNull { it.id == intent.id } ?: return false
        if (request.isPaid == intent.paid || request.walletTransactionId != intent.expectedTransactionId) return false

        suspend fun save(transactionId: Long?) {
            store.update { data ->
                val current = data.requests.firstOrNull { it.id == request.id }
                check(current != null && current == request.copy(receiptPath = current.receiptPath))
                data.updateRequest(request.id) {
                    it.copy(paidAtEpochMillis = at.takeIf { intent.paid }, walletTransactionId = transactionId)
                }
            }
        }

        if (intent.paid && intent.recordInWallet) {
            require(request.amount in 1..TransactionDrafts.MAX_AMOUNT)
            wallet.post(request, at) { save(it) }
        } else {
            // Remove the income first. A retry after interruption can clear a missing link safely.
            if (request.walletTransactionId != null) wallet.reverse(request)
            save(null)
        }
        true
    }
}

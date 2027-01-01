package com.example.student_wallet.core.data.repository

import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.data.local.entity.TransactionEntity
import com.example.student_wallet.core.data.local.entity.WalletMovementEntity
import com.example.student_wallet.core.data.local.entity.entity
import com.example.student_wallet.core.domain.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*

class WalletRepository(private val db: AppDatabase) {
    private val dao = db.walletDao()

    val wallets = dao.observeWallets().map { rows -> rows.map { it.domain() } }
    val history = dao.history().map { rows -> rows.map { it.domain() } }

    // Re-query all wallets in one snapshot, including future-dated rows as they become due.
    val balances = combine(
        db.invalidationTracker.createFlow("wallets", "wallet_movements", "transactions"),
        flow { while (true) { emit(Unit); delay(60_000) } },
    ) { _, _ -> dao.balances(System.currentTimeMillis()).map { it.domain() } }.distinctUntilChanged()

    suspend fun save(wallet: Wallet) = db.withTransaction {
        val list = dao.wallets()
        val name = wallet.name.trim()
        if (name.isBlank() || name.length > 40 || wallet.color !in 0..5 ||
            wallet.opening !in 0..WalletRules.MAX_BALANCE) throw WalletException(WalletProblem.INVALID)
        if (list.any { it.id != wallet.id && it.name.equals(name, ignoreCase = true) }) {
            throw WalletException(WalletProblem.DUPLICATE)
        }
        if (wallet.id == 0L) {
            dao.create(wallet.copy(name = name, position = list.size, archived = false, isDefault = list.isEmpty()).entity())
        } else {
            val current = list.single { it.id == wallet.id }
            dao.update(current.copy(name = name, color = wallet.color, kind = wallet.kind.name))
        }
        Unit
    }

    suspend fun makeDefault(id: Long) = db.withTransaction {
        val wallets = dao.wallets()
        require(wallets.any { it.id == id && !it.archived })
        wallets.filter { it.isDefault != (it.id == id) }.forEach { dao.update(it.copy(isDefault = it.id == id)) }
    }

    suspend fun move(id: Long, step: Int) = db.withTransaction {
        val list = dao.wallets().filterNot { it.archived }
        val index = list.indexOfFirst { it.id == id }
        require(index >= 0 && step in listOf(-1, 1))
        val other = list[index + step]
        dao.update(list[index].copy(position = other.position))
        dao.update(other.copy(position = list[index].position))
    }

    // Archive only. Historical links must survive, even after an undo or a backup restore.
    suspend fun archive(id: Long, archived: Boolean) = db.withTransaction {
        val wallet = dao.wallets().single { it.id == id }
        if (wallet.isDefault) throw WalletException(WalletProblem.IN_USE)
        dao.update(wallet.copy(archived = archived))
    }

    private suspend fun activeBalances(now: Long) =
        dao.balances(now).map { it.domain() }.filterNot { it.wallet.archived }.associateBy { it.wallet.id }

    suspend fun transfer(source: Long, target: Long, amount: Long, fee: Long, note: String): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val rows = activeBalances(now)
        val previous = rows[source]?.balance ?: throw WalletException(WalletProblem.CHANGED)
        if (target !in rows) throw WalletException(WalletProblem.CHANGED)
        WalletRules.checkTransfer(source, target, previous, amount, fee)
        val feeId = if (fee == 0L) null else {
            val feeName = "Phí chuyển tiền"
            val categories = db.categoryDao()
            val categoryId = categories.findByName("EXPENSE", feeName)?.id ?: categories.insert(
                CategoryEntity(name = feeName, emoji = "↔", type = "EXPENSE", colorHex = 0xFF406376L),
            )
            db.transactionDao().insert(TransactionEntity(
                amount = fee, type = "EXPENSE", categoryId = categoryId, categoryName = feeName,
                categoryEmoji = "↔", note = note.trim(), paymentMethod = PaymentMethod.BANK_TRANSFER.name,
                timestampEpochMillis = now, walletId = source, isWalletFee = true,
            ))
        }
        dao.record(WalletMovementEntity(source = source, target = target, amount = amount, fee = fee,
            feeTransactionId = feeId, note = note.trim(), timestamp = now, previous = previous))
    }

    suspend fun adjust(id: Long, expected: Long, actual: Long, reason: String): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val previous = activeBalances(now)[id]?.balance ?: throw WalletException(WalletProblem.CHANGED)
        val delta = WalletRules.adjustment(previous, expected, actual, reason)
        dao.record(WalletMovementEntity(source = id, target = null, amount = delta, fee = 0,
            feeTransactionId = null, note = reason.trim(), timestamp = now, previous = previous))
    }

    suspend fun undo(id: Long) = db.withTransaction {
        val now = System.currentTimeMillis()
        val event = dao.event(id)?.domain() ?: throw WalletException(WalletProblem.CHANGED)
        val wallets = activeBalances(now)
        if (event.source !in wallets) throw WalletException(WalletProblem.CHANGED)
        val destination = wallets[event.target]?.balance ?: throw WalletException(WalletProblem.CHANGED)
        WalletRules.checkUndo(event, destination)
        check(dao.reverse(id, now) == 1)
        event.feeTransactionId?.let { check(dao.removeFee(it) == 1) }
        Unit
    }
}

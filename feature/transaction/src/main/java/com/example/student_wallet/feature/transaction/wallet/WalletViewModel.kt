package com.example.student_wallet.feature.transaction.wallet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.data.repository.WalletRepository
import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.transaction.recurring.RecurringStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

internal data class WalletState(
    val rows: List<WalletBalance> = emptyList(),
    val history: List<WalletMovement> = emptyList(),
    val trend: List<Long> = emptyList(),
    val loaded: Boolean = false,
    val failed: Boolean = false,
)

// End-of-day totals for the last seven local days. Transfers conserve the total. A fee
// is already in the ledger; adjustments are the only other flows that change assets.
internal fun assetTrend(
    total: Long, transactions: List<Transaction>, history: List<WalletMovement>,
    now: Instant, zone: ZoneId,
): List<Long> {
    val today = now.atZone(zone).toLocalDate()
    val cutoff = now.toEpochMilli()
    val first = today.minusDays(5).atStartOfDay(zone).toInstant().toEpochMilli()
    val change = LongArray(7)
    fun add(timestamp: Long, amount: Long) {
        if (timestamp !in first..cutoff) return
        val days = today.toEpochDay() - Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate().toEpochDay()
        change[days.toInt()] += amount
    }
    transactions.forEach {
        if (it.isDeleted) return@forEach
        add(it.timestampEpochMillis, if (it.type == TransactionType.INCOME) it.amount else -it.amount)
    }
    history.forEach { if (it.target == null && it.reversedAt == null) add(it.timestamp, it.amount) }
    var end = total
    return List(7) { day -> end.also { end -= change[day] } }.reversed()
}

internal class WalletViewModel(
    private val repository: WalletRepository,
    private val schedules: RecurringStore,
    transactions: TransactionRepository,
) : ViewModel() {
    private val refresh = MutableStateFlow(0)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val state = refresh.flatMapLatest {
        combine(repository.balances, repository.history, transactions.observeTransactions()) { rows, history, entries ->
            WalletState(rows, history,
                assetTrend(rows.sumOf { it.balance }, entries, history, Instant.now(), ZoneId.systemDefault()), true)
        }.flowOn(Dispatchers.Default).catch { emit(WalletState(failed = true)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WalletState())

    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<WalletProblem?>(null)
    val completed = MutableStateFlow(0)

    fun retry() { refresh.value++ }

    private fun runAction(block: suspend WalletRepository.() -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        error.value = null
        viewModelScope.launch {
            try {
                repository.block()
                completed.value++
            } catch (e: CancellationException) {
                throw e
            } catch (e: WalletException) {
                error.value = e.problem
            } catch (_: Exception) {
                error.value = WalletProblem.CHANGED
            } finally {
                busy.value = false
            }
        }
    }

    fun saveWallet(wallet: Wallet) = runAction { save(wallet) }
    fun setDefault(id: Long) = runAction { makeDefault(id) }
    fun reorder(id: Long, step: Int) = runAction { move(id, step) }
    fun setArchived(wallet: Wallet) = runAction {
        schedules.locked {
            if (!wallet.archived && schedules.readRawLocked().values.any {
                org.json.JSONObject(it).optLong("walletId", 1L) == wallet.id
            }) throw WalletException(WalletProblem.IN_USE)
            archive(wallet.id, !wallet.archived)
        }
    }
    fun send(from: Long, to: Long, amount: Long, fee: Long, note: String) =
        runAction { transfer(from, to, amount, fee, note) }

    fun reconcile(id: Long, expected: Long, actual: Long, reason: String) =
        runAction { adjust(id, expected, actual, reason) }

    fun reverse(id: Long) = runAction { undo(id) }
}

package com.example.student_wallet.feature.assistant

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.core.domain.repository.*
import com.example.student_wallet.feature.assistant.data.DataStoreAssistantPreferences
import com.example.student_wallet.feature.assistant.data.cloud.CloudReply
import com.example.student_wallet.feature.assistant.data.cloud.GeminiIntentProvider
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.domain.CloudLimits
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.answer.LocalAnswerEngine
import com.example.student_wallet.feature.assistant.ui.AssistantViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** What stays on the phone when the app is closed: the same [state] can be opened again by a new instance. */
internal class MemoryStore(val state: MutableStateFlow<Preferences> = MutableStateFlow(emptyPreferences())) : DataStore<Preferences> {
    var readFails = false
    var writeFails = false
    private val mutex = Mutex()

    override val data: Flow<Preferences> = flow {
        if (readFails) throw IOException("read")
        state.collect { emit(it) }
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = mutex.withLock {
        if (readFails) throw IOException("read")
        val next = transform(state.value)
        if (writeFails) throw IOException("write")
        next.also { state.value = it }
    }
}

/** Every real part of the assistant, from the ViewModel to the reservation on disk; only Google and the clock are made up. */
internal class CloudWorld(
    val store: MemoryStore = MemoryStore(),
    var now: Long = Instant.parse("2026-11-28T03:00:00Z").toEpochMilli(),
    categoryNames: List<String> = STANDARD,
    rows: List<Transaction> = emptyList(),
    private val monthlyLimit: Long? = null,
    private val language: AppLanguage = AppLanguage.SYSTEM,
) {
    var online = true
    var enabled = true
    var limits = CloudLimits()
    val payloads = mutableListOf<String>()
    val instructions = mutableListOf<String>()
    var reply: suspend () -> CloudReply = { CloudReply("""{"intent":"UNKNOWN"}""") }

    val preferences = DataStoreAssistantPreferences(store) { now }
    val provider = GeminiIntentProvider(
        modelNameProvider = { "fake" },
        isOnline = { online },
        reserveCloudCall = { preferences.reserveCloudCall(it, limits) },
        recordCloudRateLimit = preferences::recordCloudRateLimit,
        settleCloudCall = preferences::settleCloudCall,
        limits = { limits },
        transport = { _, instruction, payload, _ ->
            instructions += instruction
            payloads += payload
            reply()
        },
    )
    val categories = categoryNames.mapIndexed { i, name -> Category(i + 1L, name, "", if (name == STANDARD.last()) TransactionType.INCOME else TransactionType.EXPENSE, 0) }
    val ledger = Ledger(rows, categories)

    fun viewModel() = AssistantViewModel(
        transactionRepository = ledger, transactionEditor = ledger, settingsRepository = Settings(language),
        router = IntentRouter(RuleBasedIntentParser(), provider, cloudEnabled = { enabled }),
        answerEngine = LocalAnswerEngine(), preferences = preferences, clock = { now }, zoneId = ZoneId.of("Asia/Ho_Chi_Minh"), limits = { limits }, ledger = ledger,
        insights = FinancialInsightEngine(ledger, Budgets(monthlyLimit), Goals) { _, _ -> error("Nothing may be written") },
        cloudConfigured = { enabled }, online = { online },
    )

    class Ledger(seed: List<Transaction>, private val categories: List<Category>) : TransactionRepository, TransactionEditor, LedgerOperations {
        val rows = MutableStateFlow(seed)
        var writes = 0
        override fun observeTransactions(): Flow<List<Transaction>> = rows
        override fun observeCategories(): Flow<List<Category>> = flowOf(categories)
        override suspend fun addTransaction(transaction: Transaction): Long {
            writes++
            val id = 100L + rows.value.size
            rows.value += transaction.copy(id = id)
            return id
        }
        override suspend fun addTransactions(rows: List<Transaction>) = rows.map { addTransaction(it) }
        override suspend fun between(start: Long, endExclusive: Long) = rows.value.filter { it.timestampEpochMillis in start until endExclusive }
        override suspend fun categoryTotals(start: Long, endExclusive: Long) = between(start, endExclusive).groupBy { it.type to it.categoryName }
            .map { (key, group) -> CategoryTotal(key.first.name, key.second, group.sumOf { it.amount }, group.size) }
        override suspend fun balanceBefore(endExclusive: Long) = rows.value.filter { it.timestampEpochMillis < endExclusive }.sumOf { if (it.type == TransactionType.INCOME) it.amount else -it.amount }
        override suspend fun update(transaction: Transaction) = true.also { writes++ }
        override suspend fun softDelete(id: Long) = true.also { writes++ }
        override suspend fun restore(id: Long) = true.also { writes++ }
        override suspend fun deletePermanently(id: Long) = true.also { writes++ }
    }

    private class Settings(language: AppLanguage) : SettingsRepository {
        private val flow = MutableStateFlow(UserSettings(language = language))
        override fun observeSettings() = flow.map { it }
        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
        override suspend fun setCurrency(currency: CurrencyOption) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
        override suspend fun setLanguage(language: AppLanguage) { flow.value = flow.value.copy(language = language) }
    }

    private class Budgets(private val limit: Long?) : BudgetRepository {
        override fun observePlans() = flowOf(emptyList<BudgetPlan>())
        override fun observeBudgets() = flowOf(emptyList<BudgetLimit>())
        override fun observeMoves() = flowOf(emptyList<BudgetMove>())
        override fun observeMonthlyTotalLimit(yearMonth: YearMonth) = flowOf(limit)
        override suspend fun savePlan(plan: BudgetPlan) = error("Not used")
        override suspend fun setLimit(limit: BudgetLimit) = error("Not used")
        override suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit? = error("Not used")
        override suspend fun toggleAlerts(periodKey: String, categoryId: Long) = error("Not used")
        override suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long) = error("Not used")
        override suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int) = error("Not used")
    }

    private object Goals : SavingGoalRepository {
        override fun observeGoals() = flowOf(emptyList<WalletSavingGoal>())
        override fun observeTotalSavedAmount() = flowOf(0L)
        override suspend fun createGoal(name: String, target: Long, daily: Long) = error("Not used")
        override suspend fun updateGoal(id: Long, name: String, target: Long, daily: Long) = error("Not used")
        override suspend fun contribute(id: Long, amount: Long, note: String) = error("Not used")
    }

    companion object {
        val STANDARD = listOf("Ăn uống", "Tiền trọ & điện nước", "Di chuyển", "Đi chợ / Mua sắm", "Giải trí", "Học tập", "Trợ cấp / Lương")

        fun row(id: Long, category: Int, amount: Long, note: String, at: Long) = Transaction(id, amount, if (category == 6) TransactionType.INCOME else TransactionType.EXPENSE,
            category + 1L, STANDARD[category], "", note, PaymentMethod.CASH, at)
    }
}

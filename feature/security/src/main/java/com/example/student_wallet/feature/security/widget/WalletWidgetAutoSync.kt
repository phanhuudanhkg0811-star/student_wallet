package com.example.student_wallet.feature.security.widget

import android.content.Context
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.conflate

import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Observes Room transactions and DataStore user settings while the app process is alive
 * so pinned Glance widgets stay synchronized regardless of which feature module writes data.
 */
internal class WalletWidgetAutoSync(
    private val context: Context,
    private val transactionRepository: TransactionRepository,
    private val settingsRepository: SettingsRepository,
    private val budgetRepository: BudgetRepository,
    private val savingGoalRepository: SavingGoalRepository,
    private val scope: CoroutineScope,
) {
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            observeWidgetSummary(transactionRepository, settingsRepository, budgetRepository, savingGoalRepository)
                .distinctUntilChanged()
                .conflate()
                .collect {
                    WalletWidgetUpdater.refreshAll(context)
                }
        }
    }
}

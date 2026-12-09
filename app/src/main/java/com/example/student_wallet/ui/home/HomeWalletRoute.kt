package com.example.student_wallet.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.budget.WalletTotals
import com.example.student_wallet.core.domain.budget.observeCurrentMonthlyBudget
import com.example.student_wallet.core.domain.budget.walletTotals
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.combine
import org.koin.compose.koinInject

data class HomeWalletState(
    val today: LocalDate = LocalDate.now(),
    val zone: ZoneId = ZoneId.systemDefault(),
    val totals: WalletTotals = WalletTotals(0, 0, 0, 0, emptyMap(), emptyList()),
    val limit: Long? = null,
    val limits: List<BudgetLimit> = emptyList(),
    val goals: List<WalletSavingGoal> = emptyList(),
)

@Composable
fun HomeWalletRoute(
    onOpenScanner: () -> Unit,
    onOpenGroup: () -> Unit,
    onOpenBudget: () -> Unit,
    onOpenTransaction: () -> Unit,
    currency: CurrencyOption,
) {
    val transactions: TransactionRepository = koinInject()
    val budgets: BudgetRepository = koinInject()
    val savings: SavingGoalRepository = koinInject()
    val state by remember(transactions, budgets, savings) {
        combine(
            transactions.observeTransactions(),
            budgets.observeCurrentMonthlyBudget(),
            budgets.observeBudgets(),
            savings.observeGoals(),
        ) { rows, monthlyBudget, limits, goals ->
            val (date, zone) = monthlyBudget.day
            val month = YearMonth.from(date)
            val key = "${month.atDay(1)}/${month.atEndOfMonth()}"
            HomeWalletState(
                today = date,
                zone = zone,
                totals = walletTotals(rows, goals.sumOf { it.saved }, date, zone),
                limit = monthlyBudget.limit,
                limits = limits.filter { it.periodKey == key },
                goals = goals,
            )
        }
    }.collectAsStateWithLifecycle(HomeWalletState())

    HomeScreen(onOpenScanner, onOpenGroup, onOpenBudget, onOpenTransaction, currency = currency, wallet = state)
}

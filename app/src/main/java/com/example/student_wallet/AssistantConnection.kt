package com.example.student_wallet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation.NavHostController
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.DailySafe
import com.example.student_wallet.feature.budget.BudgetEngine
import com.example.student_wallet.feature.budget.BudgetPeriod
import com.example.student_wallet.feature.budget.Spending
import com.example.student_wallet.feature.scanner.ScannerRoutes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

/** Leads the assistant to the other features. It only opens their screens; what happens there is up to the user. */
@Composable
internal fun rememberAssistantHost(navController: NavHostController, openTab: (AppPlace) -> Unit): AssistantHost {
    val budgets: BudgetRepository = koinInject()
    val transactions: TransactionRepository = koinInject()
    val latestOpenTab by rememberUpdatedState(openTab)
    return remember(navController, budgets, transactions) {
        AssistantHost(
            places = AppPlace.entries.toSet(),
            open = { destination ->
                val route = when (destination.place) {
                    AppPlace.SCANNER -> ScannerRoutes.HUB
                    AppPlace.RECEIPT_CAPTURE -> ScannerRoutes.CAPTURE
                    AppPlace.QR_SCAN -> ScannerRoutes.QR
                    AppPlace.RECEIPT_LIBRARY -> ScannerRoutes.LIBRARY
                    AppPlace.PAYMENT_REQUEST -> ScannerRoutes.debtRequest(destination.amount, destination.note)
                    AppPlace.BUDGET, AppPlace.GROUP, AppPlace.TRANSACTIONS -> null
                }
                if (route == null) latestOpenTab(destination.place) else navController.navigate(route) { launchSingleTop = true }
            },
            dailySafe = { dailySafe(budgets, transactions) },
        )
    }
}

/** The same plan and the same calculation as the budget screen. Null when no budget covers today. */
private suspend fun dailySafe(budgets: BudgetRepository, transactions: TransactionRepository): DailySafe? {
    val today = LocalDate.now()
    val plan = budgets.observePlans().first().find { !today.isBefore(it.start) && !today.isAfter(it.end) } ?: return null
    val limit = budgets.observeBudgets().first().filter { it.periodKey == plan.key }.sumOf { it.amount }
    if (limit <= 0) return null
    val spending = transactions.observeTransactions().first().filter { !it.isDeleted && it.type == TransactionType.EXPENSE }.map {
        Spending(it.id, it.categoryId, it.categoryName, it.amount, Instant.ofEpochMilli(it.timestampEpochMillis).atZone(ZoneId.systemDefault()).toLocalDate())
    }
    val summary = BudgetEngine.summary(BudgetPeriod(plan.start, plan.end), limit, spending, today)
    return DailySafe(summary.dailySafe, summary.remaining, summary.daysLeft)
}

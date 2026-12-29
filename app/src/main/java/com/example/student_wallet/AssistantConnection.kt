package com.example.student_wallet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation.NavHostController
import com.example.student_wallet.core.domain.budget.BudgetAllowanceSnapshotReader
import com.example.student_wallet.core.domain.budget.RecurringCommitmentObserver
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.DailyAllowanceAfterBills
import com.example.student_wallet.feature.assistant.DailySafe
import com.example.student_wallet.feature.budget.BudgetEngine
import com.example.student_wallet.feature.budget.BudgetPeriod
import com.example.student_wallet.feature.budget.Spending
import com.example.student_wallet.feature.scanner.ScannerRoutes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import org.koin.compose.getKoin
import org.koin.compose.koinInject

/** Leads the assistant to the other features. It only opens their screens; what happens there is up to the user. */
@Composable
internal fun rememberAssistantHost(navController: NavHostController, openTab: (AppPlace) -> Unit): AssistantHost {
    val budgets: BudgetRepository = koinInject()
    val transactions: TransactionRepository = koinInject()
    val koin = getKoin()
    val commitments = remember(koin) { koin.getOrNull<RecurringCommitmentObserver>() }
    val latestOpenTab by rememberUpdatedState(openTab)
    return remember(navController, budgets, transactions, commitments) {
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
            dailySafeAfterBills = { dailySafeAfterBills(budgets, transactions, commitments) },
        )
    }
}

/** The same plan and the same calculation as the budget screen. Null when no budget covers today. */
internal suspend fun dailySafe(
    budgets: BudgetRepository,
    transactions: TransactionRepository,
    zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
    todayProvider: (ZoneId) -> LocalDate = { LocalDate.now(it) },
): DailySafe? {
    val zone = zoneProvider()
    val today = todayProvider(zone)
    val plan = budgets.observePlans().first().find { !today.isBefore(it.start) && !today.isAfter(it.end) } ?: return null
    val limit = budgets.observeBudgets().first().filter { it.periodKey == plan.key }.sumOf { it.amount }
    if (limit <= 0) return null
    val spending = transactions.observeTransactions().first().filter { !it.isDeleted && it.type == TransactionType.EXPENSE }.map {
        Spending(it.id, it.categoryId, it.categoryName, it.amount, Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone).toLocalDate())
    }
    val summary = BudgetEngine.summary(BudgetPeriod(plan.start, plan.end), limit, spending, today)
    return DailySafe(summary.dailySafe, summary.remaining, summary.daysLeft)
}

/** Coherent posted-only and after-recurring-bills snapshot for today's covering plan (ADR-009). */
internal suspend fun dailySafeAfterBills(
    budgets: BudgetRepository,
    transactions: TransactionRepository,
    commitments: RecurringCommitmentObserver?,
    zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
    todayProvider: (ZoneId) -> LocalDate = { LocalDate.now(it) },
): DailyAllowanceAfterBills? {
    val snapshot = BudgetAllowanceSnapshotReader.readForToday(
        budgets = budgets,
        transactions = transactions,
        commitments = commitments,
        zoneProvider = zoneProvider,
        todayProvider = todayProvider,
    ) ?: return null
    return DailyAllowanceAfterBills(
        planKey = snapshot.planKey,
        periodStart = snapshot.periodStart,
        periodEnd = snapshot.periodEnd,
        asOfDate = snapshot.asOfDate,
        zoneId = snapshot.zoneId,
        base = DailySafe(
            perDay = snapshot.base.dailySafe,
            remaining = snapshot.base.remaining,
            daysLeft = snapshot.base.daysLeft,
        ),
        commitments = snapshot.commitmentForecast,
        todaySpent = snapshot.base.todaySpent,
    )
}

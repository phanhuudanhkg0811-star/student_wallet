package com.example.student_wallet.feature.budget

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.student_wallet.core.data.locale.AppLocaleManager
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.ui.locale.CategoryLocalizer
import com.example.student_wallet.feature.budget.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

internal object BudgetAlertEvaluator {
    fun evaluate(
        budgets: List<BudgetLimit>, transactions: List<Transaction>, now: Instant, zone: ZoneId,
    ): List<Pair<BudgetLimit, Int>> {
        val today = now.atZone(zone).toLocalDate()
        val expenses = transactions.filter {
            !it.isDeleted && it.type == TransactionType.EXPENSE && it.timestampEpochMillis <= now.toEpochMilli()
        }.groupBy { it.categoryId }
        return budgets.mapNotNull { budget ->
            if (!budget.alerts || budget.amount <= 0) return@mapNotNull null
            val start = runCatching { LocalDate.parse(budget.periodKey.substringBefore('/')) }.getOrNull() ?: return@mapNotNull null
            val end = runCatching { LocalDate.parse(budget.periodKey.substringAfter('/')) }.getOrNull() ?: return@mapNotNull null
            if (end.isBefore(start) || today !in start..end) return@mapNotNull null
            val spent = expenses[budget.categoryId].orEmpty().filter {
                Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone).toLocalDate() in start..end
            }.sumOf { it.amount }
            val tier = listOf(100, 90, 80).firstOrNull { spent >= (budget.amount * it + 99) / 100 }
            tier?.takeIf { it > budget.lastNotifiedTier }?.let { budget to it }
        }
    }

    internal fun nextEvaluationDelayMillis(
        budgets: List<BudgetLimit>,
        transactions: List<Transaction>,
        now: Instant,
        zone: ZoneId,
        maxDelayMillis: Long = 60 * 60_000L,
    ): Long {
        val nowMs = now.toEpochMilli()
        val nextMidnightMs = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val activeCategoryIds = budgets.asSequence().filter { it.alerts && it.amount > 0 }.map { it.categoryId }.toSet()
        val nextFutureExpenseMs = transactions.asSequence()
            .filter { !it.isDeleted && it.type == TransactionType.EXPENSE && it.categoryId in activeCategoryIds && it.timestampEpochMillis > nowMs }
            .minOfOrNull { it.timestampEpochMillis }
        val nextBoundaryMs = listOfNotNull(nextMidnightMs, nextFutureExpenseMs).min()
        return (nextBoundaryMs - nowMs).coerceIn(1_000L, maxDelayMillis)
    }
}

class BudgetAlertMonitor(
    private val context: Context?,
    private val budgets: BudgetRepository,
    private val transactions: TransactionRepository,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val sendNotification: ((BudgetLimit, Int) -> Boolean)? = null,
    private val nowProvider: () -> Instant = { Instant.now() },
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val refresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(
                transactions.observeTransactions(),
                budgets.observeBudgets(),
                refresh.onStart { emit(Unit) },
            ) { rows, limits, _ ->
                rows to limits
            }.flatMapLatest { (rows, limits) ->
                flow {
                    while (true) {
                        val now = nowProvider()
                        val zone = zoneProvider()
                        emit(BudgetAlertEvaluator.evaluate(limits, rows, now, zone))
                        delay(BudgetAlertEvaluator.nextEvaluationDelayMillis(limits, rows, now, zone))
                    }
                }
            }.catch { err ->
                if (err is CancellationException) throw err
                Log.w("BudgetAlertMonitor", "Budget alert stream error", err)
            }.collect { events ->
                for ((budget, tier) in events) {
                    try {
                        val delivered = sendNotification?.invoke(budget, tier) ?: send(budget, tier)
                        if (delivered) budgets.markNotified(budget.periodKey, budget.categoryId, tier)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w("BudgetAlertMonitor", "Could not deliver budget alert", error)
                    }
                }
            }
        }
    }

    fun checkNow() { refresh.tryEmit(Unit) }

    internal fun stop() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    private fun send(budget: BudgetLimit, tier: Int): Boolean {
        val ctx = context ?: return false
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return false
        val channel = "budget_threshold_alerts"
        val localizedContext = AppLocaleManager.wrapContext(ctx)
        val title = localizedContext.getString(R.string.budget_alert_notification_title)
        val categoryName = CategoryLocalizer.localize(localizedContext, budget.name)
        val body = localizedContext.getString(R.string.budget_alert_notification_body, categoryName, tier)
        manager.createNotificationChannel(NotificationChannel(channel, title, NotificationManager.IMPORTANCE_DEFAULT))
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val notification = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        manager.notify("${budget.periodKey}/${budget.categoryId}/$tier", 0, notification)
        return true
    }

    private var started = false
}

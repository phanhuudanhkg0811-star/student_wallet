package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.data.locale.AppLocaleRuntime
import com.example.student_wallet.core.domain.budget.CommitmentForecastResult
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.DailyAllowanceAfterBills
import com.example.student_wallet.feature.assistant.DailySafe
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.Turn
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.domain.comparedRanges
import com.example.student_wallet.feature.assistant.domain.toDateRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.ZoneId

internal class AssistantLedgerAnswerRunner(
    private val transactionRepository: TransactionRepository,
    private val settingsRepository: SettingsRepository,
    private val answerEngine: AnswerEngine,
    private val ledger: LedgerOperations?,
    private val insights: FinancialInsightEngine?,
    private val zoneId: ZoneId,
    private val allowanceStrings: AllowanceStrings = DefaultAllowanceStrings,
) {
    suspend fun buildAnswer(
        intent: AssistantIntent,
        categories: List<Category>,
        now: Long,
        fallbackCurrency: CurrencyOption,
    ): AssistantAnswer {
        val needsData = intent !is AssistantIntent.Unknown && intent != AssistantIntent.Help
        val period = when (intent) {
            is AssistantIntent.SpendingQuery -> intent.period
            is AssistantIntent.TopCategories -> intent.period
            is AssistantIntent.TopTransactions -> intent.period
            is AssistantIntent.CountTransactions -> intent.period
            AssistantIntent.ForecastTop -> Period.ThisMonth
            else -> null
        }
        val transactions = when {
            !needsData || intent is AssistantIntent.AddTransaction -> emptyList()
            ledger != null && period != null -> period.toDateRange(now, zoneId).let { ledger.between(it.startInclusive, it.endExclusive) }
            ledger != null && intent is AssistantIntent.ComparePeriods -> {
                val pairs = listOf(Period.ThisMonth to Period.LastMonth, Period.ThisWeek to Period.LastWeek)
                val aligned = (intent.current to intent.previous).takeIf { it in pairs }
                    ?.let { comparedRanges(intent.current, now, zoneId, intent.throughDay, intent.wholePrevious) }
                val curRange = aligned?.current ?: intent.current.toDateRange(now, zoneId)
                val prevRange = aligned?.previous ?: intent.previous.toDateRange(now, zoneId)
                (ledger.between(curRange.startInclusive, curRange.endExclusive) +
                    ledger.between(prevRange.startInclusive, prevRange.endExclusive))
                    .distinctBy { it.id }
            }
            ledger != null && intent is AssistantIntent.TopChange -> {
                val ranges = comparedRanges(intent.current, now, zoneId, intent.throughDay)
                (ledger.between(ranges.current.startInclusive, ranges.current.endExclusive) +
                    ledger.between(ranges.previous.startInclusive, ranges.previous.endExclusive))
                    .distinctBy { it.id }
            }
            ledger != null && intent is AssistantIntent.RecentTransactions ->
                ledger.recentActive(intent.limit.coerceIn(1, 50)) ?: transactionRepository.observeTransactions().first()
            else -> transactionRepository.observeTransactions().first()
        }
        val currency = if (needsData) settingsRepository.observeSettings().first().currency else fallbackCurrency
        return answerEngine.answer(
            intent = intent,
            transactions = transactions,
            categories = categories,
            nowEpochMillis = now,
            zoneId = zoneId,
            formatMoney = { MoneyFormatter.format(it, currency) },
        )
    }

    /** Safe to spend is the budget feature's own figure. What was spent today and what the budget has left are said apart from it. */
    suspend fun allowance(
        turn: Turn.Analysis,
        now: Long,
        money: (Long) -> String,
        places: Set<AppPlace>,
        dailySafe: (suspend () -> DailySafe?)?,
    ): AssistantAnswer? {
        val safe = if (turn.period != Period.Today) null else try {
            dailySafe?.invoke()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val button = listOf(AnswerCard.OpenPlace(AppDestination(AppPlace.BUDGET))).filter { AppPlace.BUDGET in places }
        if (safe == null) return if (button.isEmpty()) null else insights?.answer(turn, emptyList(), now, zoneId, money)?.let { it.copy(cards = it.cards + button) }
        val today = readTodaySpent(now)
        val spent = if (today == 0L) "Hôm nay bạn chưa ghi khoản chi nào." else "Hôm nay bạn đã chi ${money(today)}."
        val text = if (safe.remaining <= 0) "Ngân sách kỳ này đã dùng hết" + (if (safe.remaining < 0) " và vượt ${money(-safe.remaining)}" else "") + ", nên mức chi an toàn là 0 đ. $spent"
            else "Mức chi an toàn theo Ngân sách là ${money(safe.perDay)} mỗi ngày, tính từ hôm nay. Ngân sách còn ${money(safe.remaining)} cho ${safe.daysLeft} ngày. $spent"
        return AssistantAnswer(text, button)
    }

    /**
     * Explicit after-bills daily allowance reply (ADR-009): shows the adjusted after-bills figure
     * first, then the posted-only base allowance, with localized sentences across all 10 languages.
     * Today's spend is context only and is never subtracted again from either daily figure.
     */
    suspend fun allowanceAfterBills(
        now: Long,
        money: (Long) -> String,
        places: Set<AppPlace>,
        dailySafe: (suspend () -> DailySafe?)?,
        dailySafeAfterBills: (suspend () -> DailyAllowanceAfterBills?)?,
    ): AssistantAnswer {
        val settings = settingsRepository.observeSettings().first()
        val language = if (settings.language == AppLanguage.SYSTEM) {
            AppLocaleRuntime.currentLanguage
        } else {
            settings.language
        }
        val button = listOf(AnswerCard.OpenPlace(AppDestination(AppPlace.BUDGET))).filter { AppPlace.BUDGET in places }

        val snapshot = try {
            dailySafeAfterBills?.invoke()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        // Closed-period engine sentinels (daysLeft <= 0) must never be displayed as live daily figures.
        val usableSnapshot = snapshot?.takeIf { it.base.daysLeft > 0L }
        if (usableSnapshot != null) {
            val periodLabel = LocalizedDateRangeFormatter.format(
                usableSnapshot.periodStart,
                usableSnapshot.periodEnd,
                language,
            )
            val base = usableSnapshot.base
            val body = when (val commitments = usableSnapshot.commitments) {
                is CommitmentForecastResult.Available -> {
                    val forecast = commitments.forecast
                    when {
                        forecast.committedUpcoming == 0L -> if (base.remaining <= 0L) {
                            allowanceStrings.format(
                                language,
                                R.string.assistant_allowance_after_bills_none_pending_depleted,
                                periodLabel,
                                money(0L),
                            )
                        } else {
                            allowanceStrings.format(
                                language,
                                R.string.assistant_allowance_after_bills_none_pending,
                                periodLabel,
                                money(base.perDay),
                            )
                        }
                        forecast.discretionaryRemaining < 0L -> allowanceStrings.format(
                            language,
                            R.string.assistant_allowance_after_bills_overcommitted,
                            periodLabel,
                            money(0L),
                            money(forecast.committedUpcoming),
                            money(-forecast.discretionaryRemaining),
                            money(base.perDay),
                        )
                        else -> allowanceStrings.format(
                            language,
                            R.string.assistant_allowance_after_bills_dual,
                            periodLabel,
                            money(forecast.discretionaryDailySafe),
                            money(forecast.committedUpcoming),
                            money(base.perDay),
                        )
                    }
                }
                CommitmentForecastResult.Unavailable -> allowanceStrings.format(
                    language,
                    R.string.assistant_allowance_after_bills_unavailable_with_period,
                    periodLabel,
                    money(base.perDay),
                )
            }
            val todaySpent = usableSnapshot.todaySpent ?: readTodaySpent(now)
            val text = if (todaySpent > 0L) {
                "$body ${allowanceStrings.format(language, R.string.assistant_allowance_after_bills_today_included, money(todaySpent))}"
            } else {
                body
            }
            return AssistantAnswer(text, button)
        }

        val baseFallback = if (snapshot != null && snapshot.base.daysLeft <= 0L) {
            null
        } else {
            try {
                dailySafe?.invoke()?.takeIf { it.daysLeft > 0L }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        if (baseFallback != null) {
            val body = allowanceStrings.format(
                language,
                R.string.assistant_allowance_after_bills_unavailable,
                money(baseFallback.perDay),
            )
            val todaySpent = readTodaySpent(now)
            val text = if (todaySpent > 0L) {
                "$body ${allowanceStrings.format(language, R.string.assistant_allowance_after_bills_today_included, money(todaySpent))}"
            } else {
                body
            }
            return AssistantAnswer(text, button)
        }

        return AssistantAnswer(
            text = allowanceStrings.format(language, R.string.assistant_allowance_after_bills_no_budget),
            cards = button,
            status = ReplyStatus.NO_DATA,
        )
    }

    private suspend fun readTodaySpent(now: Long): Long =
        Period.Today.toDateRange(now, zoneId)
            .let { range -> ledger?.between(range.startInclusive, range.endExclusive).orEmpty() }
            .filter { it.type == TransactionType.EXPENSE && !it.isDeleted }
            .sumOf { it.amount }
}

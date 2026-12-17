package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType

/** Structured meaning of one user sentence. Produced by an [AiProvider], consumed by the answer engine. */
sealed interface AssistantIntent {

    /** "bún bò 35k", "nhận lương 3tr hôm qua". Never saved without user confirmation. */
    data class AddTransaction(
        val amount: Long,
        val type: TransactionType = TransactionType.EXPENSE,
        val categoryName: String? = null,
        val note: String = "",
        val paymentMethod: PaymentMethod = PaymentMethod.CASH,
        /** 0 = today, -1 = yesterday, ... */
        val dayOffset: Int = 0,
    ) : AssistantIntent

    /** "tháng này ăn uống hết bao nhiêu", "tuần trước thu được bao nhiêu". */
    data class SpendingQuery(
        val period: Period,
        val type: TransactionType = TransactionType.EXPENSE,
        val categoryName: String? = null,
    ) : AssistantIntent

    /** "tháng này tiêu nhiều nhất vào gì". */
    data class TopCategories(
        val period: Period,
        val limit: Int = 3,
    ) : AssistantIntent

    /** "tháng này so với tháng trước". */
    data class ComparePeriods(
        val current: Period,
        val previous: Period,
        val categoryName: String? = null,
    ) : AssistantIntent

    /** "mấy giao dịch gần đây". */
    data class RecentTransactions(
        val limit: Int = 5,
    ) : AssistantIntent

    /** A classification only. The device supplies the date, amounts and ledger data. */
    data class Report(val kind: AnalysisKind, val period: Period = Period.ThisMonth) : AssistantIntent
    data object PlanBudget : AssistantIntent

    /** "giúp", "bạn làm được gì". */
    data object Help : AssistantIntent

    data class Unknown(
        val rawText: String,
    ) : AssistantIntent
}

/** Time window a query refers to. Conversion to epoch ranges lives in `PeriodRanges`. */
sealed interface Period {
    data object Today : Period
    data object Yesterday : Period
    data object ThisWeek : Period
    data object LastWeek : Period
    data object ThisMonth : Period
    data object LastMonth : Period
    data class LastNDays(val days: Int) : Period
}

/** Half-open epoch-millis interval `[startInclusive, endExclusive)`. */
data class DateRange(
    val startInclusive: Long,
    val endExclusive: Long,
)

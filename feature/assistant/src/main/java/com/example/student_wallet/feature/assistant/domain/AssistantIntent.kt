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
        val assumedPeriod: Boolean = false,
    ) : AssistantIntent

    /** "tháng này tiêu nhiều nhất vào gì". */
    data class TopCategories(
        val period: Period,
        val limit: Int = 3,
        /** The question named no period, so the reply has to say which one was used. */
        val assumedPeriod: Boolean = false,
        /** "có nhóm nào đồng hạng không": the reply says so when there is none. */
        val tieAsked: Boolean = false,
    ) : AssistantIntent

    /** "giao dịch chi lớn nhất tháng này". */
    data class TopTransactions(
        val period: Period,
        val type: TransactionType = TransactionType.EXPENSE,
        val categoryName: String? = null,
        val limit: Int = 1,
        val assumedPeriod: Boolean = false,
    ) : AssistantIntent

    /** "tháng này có mấy giao dịch ăn uống". */
    data class CountTransactions(
        val period: Period,
        val type: TransactionType = TransactionType.EXPENSE,
        val categoryName: String? = null,
        val assumedPeriod: Boolean = false,
    ) : AssistantIntent

    /** "nhóm nào tăng nhiều nhất so với cùng kỳ". [current] is compared with the period before it. */
    data class TopChange(
        val current: Period = Period.ThisMonth,
        val increase: Boolean = true,
        val throughDay: Int? = null,
    ) : AssistantIntent

    /** "cuối tháng nhóm nào sẽ tốn nhất". Answered with the current leader only. */
    data object ForecastTop : AssistantIntent

    /** "tháng này so với tháng trước". */
    data class ComparePeriods(
        val current: Period,
        val previous: Period,
        val categoryName: String? = null,
        val type: TransactionType = TransactionType.EXPENSE,
        /** False compares the same number of days; true uses the whole previous period, only when asked. */
        val wholePrevious: Boolean = false,
        /** "đến ngày 15" narrows both sides to that day. */
        val throughDay: Int? = null,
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
    /** Whole days counted back from today, both ends included: [from] 6 and [to] 5 is a weekend. [name] is how a reply calls it. */
    data class Days(val from: Int, val to: Int, val name: String) : Period
}

/** Half-open epoch-millis interval `[startInclusive, endExclusive)`. */
data class DateRange(
    val startInclusive: Long,
    val endExclusive: Long,
)

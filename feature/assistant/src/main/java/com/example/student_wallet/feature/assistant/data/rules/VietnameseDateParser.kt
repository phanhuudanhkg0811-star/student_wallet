package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.feature.assistant.domain.Period

/** Relative day of a quick entry ("hôm qua" = -1). Indices refer to the NFC form of the input. */
data class DayOffsetMatch(
    val dayOffset: Int,
    val start: Int,
    val endExclusive: Int,
)

/** A query period mention ("tuần trước"). Indices refer to the NFC form of the input. */
data class PeriodMatch(
    val period: Period,
    val start: Int,
    val endExclusive: Int,
)

/** Relative dates in Vietnamese, with or without diacritics. Works on the folded form of the text. */
object VietnameseDateParser {

    private const val MAX_DAYS = 366

    private val PARTS_OF_DAY = "(?:sang|trua|chieu|toi|dem|khuya)"

    private val OFFSET_RULES: List<Pair<Regex, (MatchResult) -> Int?>> = listOf(
        Regex("""\b(\d{1,3})\s*(?:ngay|hom|bua)\s*(?:truoc|trc)\b""") to { m ->
            m.groupValues[1].toInt().takeIf { it in 1..MAX_DAYS }?.let { -it }
        },
        Regex("""\b(?:hom kia|bua kia|hkia|hom truoc nua)\b""") to { _ -> -2 },
        Regex("""\b(?:hom qua|bua qua|ngay hom qua|hqua|$PARTS_OF_DAY qua)\b""") to { _ -> -1 },
        Regex("""\b(?:hom nay|bua nay|hnay|$PARTS_OF_DAY nay)\b""") to { _ -> 0 },
    )

    private val PERIOD_RULES: List<Pair<Regex, (MatchResult) -> Period?>> = listOf(
        Regex("""\b(?:trong\s+)?(\d{1,3})\s*ngay(?:\s*(?:qua|gan day|gan nhat|vua qua|truoc|lai day|vua roi|nay))?\b""") to { m ->
            m.groupValues[1].toInt().takeIf { it in 1..MAX_DAYS }?.let { Period.LastNDays(it) }
        },
        Regex("""\b(?:hom nay|bua nay|hnay|$PARTS_OF_DAY nay)\b""") to { _ -> Period.Today },
        Regex("""\b(?:hom qua|bua qua|ngay hom qua|hqua|$PARTS_OF_DAY qua)\b""") to { _ -> Period.Yesterday },
        Regex("""\btuan\s*(?:nay|hien tai)\b""") to { _ -> Period.ThisWeek },
        Regex("""\btuan\s*(?:truoc|roi|trc)\b""") to { _ -> Period.LastWeek },
        Regex("""\btuan\s*(?:qua|vua qua)\b""") to { _ -> Period.LastNDays(7) },
        Regex("""\bthang\s*(?:nay|hien tai)\b""") to { _ -> Period.ThisMonth },
        Regex("""\bthang\s*(?:truoc|roi|trc)\b""") to { _ -> Period.LastMonth },
        Regex("""\bthang\s*(?:qua|vua qua)\b""") to { _ -> Period.LastNDays(30) },
    )

    fun dayOffset(text: String): Int? = findDayOffset(text)?.dayOffset

    fun findDayOffset(text: String): DayOffsetMatch? = findDayOffset(FoldedText(text))

    internal fun findDayOffset(text: FoldedText): DayOffsetMatch? {
        val hits = OFFSET_RULES.flatMap { (regex, convert) ->
            regex.findAll(text.folded).mapNotNull { m ->
                convert(m)?.let { offset ->
                    val r = text.originalRange(m.range.first, m.range.last + 1)
                    DayOffsetMatch(offset, r.first, r.last + 1)
                }
            }.toList()
        }
        return hits.minByOrNull { it.start }
    }

    fun period(text: String): Period? = findPeriods(text).firstOrNull()?.period

    fun findPeriods(text: String): List<PeriodMatch> = findPeriods(FoldedText(text))

    /** Non-overlapping period mentions in reading order. */
    internal fun findPeriods(text: FoldedText): List<PeriodMatch> {
        val all = PERIOD_RULES.flatMap { (regex, convert) ->
            regex.findAll(text.folded).mapNotNull { m ->
                convert(m)?.let { period ->
                    val r = text.originalRange(m.range.first, m.range.last + 1)
                    PeriodMatch(period, r.first, r.last + 1)
                }
            }.toList()
        }.sortedWith(compareBy<PeriodMatch> { it.start }.thenByDescending { it.endExclusive - it.start })
        val kept = mutableListOf<PeriodMatch>()
        for (p in all) {
            if (kept.none { it.start < p.endExclusive && p.start < it.endExclusive }) kept += p
        }
        return kept
    }
}

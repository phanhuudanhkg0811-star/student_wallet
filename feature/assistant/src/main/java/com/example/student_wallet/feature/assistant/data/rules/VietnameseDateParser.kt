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

    /** "từ đầu tháng tới nay" is a range up to now, not "tối nay". */
    private const val NOT_UNTIL_NOW = """(?<!\b(?:thang|tuan|nam|truoc|gio) )"""

    /** Southern short forms, only next to the speaker: "qua tui ăn phở", "nay mình chi...". */
    private const val SPEAKER = "(?= (?:tui|toi|minh|em|tao)\\b)"

    /**
     * "ví nay", "bún nay 30k": today said with "nay" alone, wherever it stands. Not when the word before gives it another
     * meaning ("tháng nay", "xưa nay", "từ đầu tháng tới nay"), and not a name ("trả Nay 50k").
     */
    private val NAY = Regex("""\bnay\b(?! mai\b)""")
    private val OTHER_NAY = ("thang tuan nam hom bua ngay dao tu den toi truoc xua lau hoi gio khi ky ki quy hoc mua dot hien sau cho he tet vu doi bay may " +
        "sang trua chieu dem khuya cai mon khoan dong nhom muc kia nhu the do luc ban vua loai so").split(' ').toSet()
    /** Typed without marks it may as well be "này" or "nãy", so only next to words that leave no doubt. */
    private val PLAIN_NAY = Regex("""(?<!\b(?:khoan|muc|nhom) chi )(?<=\b(?:vi|tieu|xai|ket) )nay\b(?! mai\b)|^nay(?= (?:tong ket|vi)\b)""")

    private fun bareToday(text: FoldedText): List<IntRange> {
        if (text.lower.all { it.code < 128 }) return PLAIN_NAY.findAll(text.folded).map { text.originalRange(it.range.first, it.range.last + 1) }.toList()
        return NAY.findAll(text.folded).mapNotNull { hit ->
            val range = text.originalRange(hit.range.first, hit.range.last + 1)
            val before = text.folded.substring(0, hit.range.first).trimEnd().takeLastWhile(Char::isLetterOrDigit)
            range.takeIf { text.lower.substring(it) == "nay" && before !in OTHER_NAY && (before.isEmpty() || text.original[it.first].isLowerCase()) }
        }.toList()
    }

    private val OFFSET_RULES: List<Pair<Regex, (MatchResult) -> Int?>> = listOf(
        Regex("""\b(\d{1,3})\s*(?:ngay|hom|bua)\s*(?:truoc|trc)\b""") to { m ->
            m.groupValues[1].toInt().takeIf { it in 1..MAX_DAYS }?.let { -it }
        },
        Regex("""\b(?:hom kia|bua kia|hkia|hom truoc nua)\b""") to { _ -> -2 },
        Regex("""\b(?:hom qua|bua qua|ngay hom qua|hqua|$PARTS_OF_DAY qua)\b|^qua\b$SPEAKER""") to { _ -> -1 },
        Regex("""\b$NOT_UNTIL_NOW(?:hom nay|bua nay|hnay|$PARTS_OF_DAY nay)\b|(?:^|\bthi )nay\b$SPEAKER|^nay(?= (?:tieu|chi|xai|ton|het)\b)""") to { _ -> 0 },
    )

    private val PERIOD_RULES: List<Pair<Regex, (MatchResult) -> Period?>> = listOf(
        // A few days have no fixed number; the reply says "7 ngày qua".
        Regex("""\b(?:may|vai) (?:ngay|hom|bua) (?:nay|qua|gan day|vua qua|roi|ray)\b""") to { _ -> Period.LastNDays(7) },
        Regex("""\btu (?:hom|bua) qua (?:den|toi) (?:nay|gio|bay gio|hom nay)\b""") to { _ -> Period.LastNDays(2) },
        Regex("""\btu (?:hom|bua) kia (?:den|toi) (?:nay|gio|bay gio|hom nay)\b""") to { _ -> Period.LastNDays(3) },
        Regex("""\b(?:hom kia|bua kia|hkia)\b""") to { _ -> Period.Days(2, 2, "hôm kia") },
        Regex("""\b(?:trong\s+)?(\d{1,3})\s*ngay(?:\s*(?:qua|gan day|gan nhat|vua qua|truoc|lai day|vua roi|nay))?\b(?! (?:dau|toi|nua|sau)\b)""") to { m ->
            m.groupValues[1].toInt().takeIf { it in 1..MAX_DAYS }?.let { Period.LastNDays(it) }
        },
        Regex("""\b(?:(?<!\b(?:thang|tuan|nam|truoc) )(?:hom nay|bua nay|hnay)|$NOT_UNTIL_NOW$PARTS_OF_DAY nay)\b|(?:^|\bthi )nay\b$SPEAKER|^nay(?= (?:tieu|chi|xai|ton|het)\b)""") to { _ -> Period.Today },
        Regex("""\b(?:hom qua|bua qua|ngay hom qua|hqua|$PARTS_OF_DAY qua)\b|^qua\b$SPEAKER""") to { _ -> Period.Yesterday },
        Regex("""\btuan\s*(?:nay|hien tai)\b|\btu dau tuan\b(?! (?:nay|truoc|roi))""") to { _ -> Period.ThisWeek },
        Regex("""\btuan\s*(?:truoc|roi|trc|vua roi|lien truoc|ke truoc)\b""") to { _ -> Period.LastWeek },
        Regex("""\btuan\s*(?:qua|vua qua)\b""") to { _ -> Period.LastNDays(7) },
        Regex("""\btu (?:mung|mong|ngay) (?:1|mot) (?:den|toi) (?:nay|gio|bay gio|hom nay)\b|\bthang\s*(?:nay|hien tai)\b|\b(?:tu dau|trong) thang\b(?! (?:nay|truoc|roi|trc|qua|vua|sau|toi (?!nay|gio|bay gio|hom nay|ngay)|hien|\d))""") to { _ -> Period.ThisMonth },
        Regex("""\bthang\s*(?:truoc|roi|trc|vua roi|vua qua|lien truoc|ke truoc|hoi truoc)\b|\blui (?:lai )?(?:mot|1|ve) thang\b(?! (?:truoc|roi))""") to { _ -> Period.LastMonth },
        Regex("""\bthang\s*qua\b""") to { _ -> Period.LastNDays(30) },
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
        } + bareToday(text).map { DayOffsetMatch(0, it.first, it.last + 1) }
        return hits.minByOrNull { it.start }
    }

    fun period(text: String): Period? = findPeriods(text).firstOrNull()?.period

    fun findPeriods(text: String): List<PeriodMatch> = findPeriods(FoldedText(text))

    /** Non-overlapping period mentions in reading order. */
    internal fun findPeriods(text: FoldedText): List<PeriodMatch> {
        val all = (PERIOD_RULES.flatMap { (regex, convert) ->
            regex.findAll(text.folded).mapNotNull { m ->
                convert(m)?.let { period ->
                    val r = text.originalRange(m.range.first, m.range.last + 1)
                    PeriodMatch(period, r.first, r.last + 1)
                }
            }.toList()
        } + bareToday(text).map { PeriodMatch(Period.Today, it.first, it.last + 1) }).sortedWith(compareBy<PeriodMatch> { it.start }.thenByDescending { it.endExclusive - it.start })
        val kept = mutableListOf<PeriodMatch>()
        for (p in all) {
            if (kept.none { it.start < p.endExclusive && p.start < it.endExclusive }) kept += p
        }
        return kept
    }
}

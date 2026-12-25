package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Days said by their name or number: "thứ hai", "chủ nhật tuần trước", "ngày 25", "từ ngày 10 đến ngày 15", "cuối tuần rồi".
 * They need to know what today is. A day without a month or a week is the last one that has been.
 */
internal object NamedDays {
    /** [range] is the place in the original text. [period] is null for a day that has not come yet or does not exist. */
    data class Hit(val range: IntRange, val period: Period?)

    /** The days [raw] names, for the rules that otherwise read only "hôm nay", "tuần trước" and the like. */
    fun period(raw: String, now: Long, zone: java.time.ZoneId): Period? = if (now <= 0) null else
        find(FoldedText(raw), java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()).firstNotNullOfOrNull { it.period }

    fun find(text: FoldedText, today: LocalDate): List<Hit> {
        val hits = mutableListOf<Hit>()
        fun add(match: MatchResult, period: Period?) {
            val range = text.originalRange(match.range.first, match.range.last + 1)
            if (hits.none { it.range.first <= range.last && range.first <= it.range.last }) hits += Hit(range, period)
        }
        val s = text.folded
        for (match in SPAN.findAll(s)) {
            val (day, month, year, endDay, endMonth, endYear) = match.destructured
            val end = if (endDay.isEmpty()) today else date(endDay, endMonth, endYear, "", today)
            // "từ ngày 10 đến ngày 15 tháng 11": the month is said once, for both.
            val start = if (month.isEmpty() && endMonth.isNotEmpty()) date(day, endMonth, endYear, "", today) else date(day, month, year, "", end ?: today)
            add(match, if (start == null || end == null || start > end) null else span(start, end, today))
        }
        for (match in DAY.findAll(s)) {
            // "ngày 17 đóng tiền trọ" is a day, "bữa 17 đồng" is a price.
            val rest = text.lower.substring(text.originalRange(match.range.first, match.range.last + 1).last + 1).trimStart()
            if (rest.startsWith("đồng") || rest.startsWith("dong") && !rest.startsWith("dong tien")) continue
            val (day, month, year, which) = match.destructured
            add(match, date(day, month, year, which, today)?.let { span(it, it, today) })
        }
        for (match in SHORT.findAll(s)) {
            val (day, month, year) = match.destructured
            add(match, date(day, month, year, "", today)?.let { span(it, it, today) })
        }
        for (match in WEEKDAY.findAll(s)) {
            // Without marks "thu ba" may be money coming in, and "khoản thứ hai" is a row, not a day.
            val typed = text.lower.substring(text.originalRange(match.range.first, match.range.last + 1))
            if (match.groupValues[1].isNotEmpty() && "thứ" !in typed && s != text.lower) continue
            val (name, digit, sunday, week) = match.destructured
            // "thu nam nay" is this year's income.
            if (s == text.lower && name == "nam" && week.isNotEmpty()) continue
            val day = if (sunday.isNotEmpty()) DayOfWeek.SUNDAY else DayOfWeek.of((digit.toIntOrNull() ?: name.toIntOrNull() ?: (WEEKDAYS.indexOf(name) + 2)) - 1)
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val inWeek = { start: LocalDate -> start.plusDays(day.value - 1L) }
            val date = when (week) {
                "tuan truoc", "tuan roi", "truoc" -> inWeek(monday.minusWeeks(1))
                "tuan nay", "nay" -> inWeek(monday)
                "roi", "vua roi", "vua qua" -> today.with(TemporalAdjusters.previous(day))
                else -> today.with(TemporalAdjusters.previousOrSame(day))
            }
            add(match, span(date, date, today))
        }
        for (match in WEEKEND.findAll(s)) {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val which = match.groupValues[1]
            val started = today.dayOfWeek >= DayOfWeek.SATURDAY
            val saturday = if (which == "nay" || which.isEmpty() && started) monday.plusDays(5) else monday.minusDays(2)
            add(match, if (saturday > today) null else span(saturday, minOf(saturday.plusDays(1), today), today, "cuối tuần "))
        }
        return hits
    }

    private fun date(day: String, month: String, year: String, which: String, today: LocalDate): LocalDate? = runCatching {
        val d = day.toInt()
        when {
            year.isNotEmpty() -> LocalDate.of(year.toInt(), month.toInt(), d)
            month.isNotEmpty() -> LocalDate.of(today.year, month.toInt(), d).let { if (it > today) LocalDate.of(today.year - 1, month.toInt(), d) else it }
            which == "nay" -> today.withDayOfMonth(d)
            which.isNotEmpty() || d > today.dayOfMonth -> today.minusMonths(1).withDayOfMonth(d)
            else -> today.withDayOfMonth(d)
        }
    }.getOrNull()

    private fun span(start: LocalDate, end: LocalDate, today: LocalDate, before: String? = null): Period? {
        val from = ChronoUnit.DAYS.between(start, today).toInt()
        val to = ChronoUnit.DAYS.between(end, today).toInt()
        if (to < 0 || from > MAX_DAYS) return null
        fun LocalDate.short() = "$dayOfMonth/$monthValue" + if (year == today.year) "" else "/$year"
        return when {
            from == 0 && to == 0 && before == null -> Period.Today
            to == 0 && start == today.withDayOfMonth(1) -> Period.ThisMonth
            from == 1 && to == 1 && before == null -> Period.Yesterday
            start == end -> Period.Days(from, to, if (before != null) "$before${start.short()}" else "${weekday(start)} ${start.short()}")
            else -> Period.Days(from, to, if (before != null) "${before}từ ${start.short()} đến ${end.short()}" else "từ ${start.short()} đến ${end.short()}")
        }
    }

    fun weekday(date: LocalDate) = if (date.dayOfWeek == DayOfWeek.SUNDAY) "chủ nhật" else "thứ ${NAMES[date.dayOfWeek.value - 1]}"

    private const val MAX_DAYS = 366
    private val NAMES = listOf("hai", "ba", "tư", "năm", "sáu", "bảy")
    private val WEEKDAYS = listOf("hai", "ba", "tu", "nam", "sau", "bay")
    private const val DATE = """(\d{1,2})(?: ?(?:/|-| thang ) ?(\d{1,2})(?: ?(?:/|-| nam ) ?(\d{4}))?)?"""
    /** "thứ hai 22/12", "cuối tuần 20/12": the date decides, the name in front of it only repeats it. */
    private const val NAMED = """(?:(?:thu (?:hai|ba|tu|nam|sau|bay|[2-7])|t[2-7]|chu nhat|cn|cuoi tuan),? )?"""
    private val SPAN = Regex("""(?:\bcuoi tuan )?\btu (?:ngay |hom |mung |mong )?$DATE (?:den|toi) (?:nay|gio|bay gio|hom nay|(?:ngay |hom |mung |mong )?$DATE)(?![\d/-]| (?:ngay|lan|k|tr|trieu|nghin|ngan)\b)""")
    /** "ngày 2 bữa" and "đến ngày 15" are no days of their own. */
    private val DAY = Regex("""(?<!\b(?:moi|mot|trong|may|den|toi|het|tu) )\b$NAMED(?:ngay|hom|bua|mung|mong) ?$DATE(?: thang (truoc|roi|nay))?(?![\d/-]| (?:lan|bua|ly|buoi|mon|goi|chuyen|cu|k|tr|trieu|nghin|ngan|nguoi)\b)""")
    private val SHORT = Regex("""(?<![\d/.,-])\b$NAMED(?!1/[234]\b)(\d{1,2})(?:/| thang |[.](?=\d{1,2}[.]\d{4}))(\d{1,2})(?:(?:/| nam |[.])(\d{4}))?(?![\d/]| (?:lan|ngay)\b)""")
    private val WEEKDAY = Regex("""(?<!\b(?:khoan|mon|dong|cai|nhom|muc|hang|lan|dung|nhieu|lon|cao|tong|khoang|nguon|ngay thu|muon) )\b(?:(?:hom|bua|vao) )?(?:thu (hai|ba|tu|nam|sau|bay|[2-7])|t([2-7])|(chu nhat|cn))\b(?: (tuan truoc|tuan roi|tuan nay|truoc|roi|vua roi|vua qua|nay)\b)?(?! (?:thang|ngay|tuan|khoan|trieu|tr|cu|k|nghin|ngan|tram|nam|nhat)\b)""")
    private val WEEKEND = Regex("""\bcuoi tuan\b(?: (truoc|roi|vua roi|vua qua|qua|nay)\b)?""")
}

package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.Words
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * "ngày 17 đóng tiền trọ 2tr", "thứ hai đi chợ 50k": the day an entry belongs to, written out as "9 ngày trước" before the
 * rules for entries read the sentence. They know such words already, so none of them has to learn the calendar.
 */
internal object EntryDay {
    /** [raw] unchanged when it is no entry, names no single day that has been, or names one that may still be meant to come. */
    fun expand(raw: String, now: Long, zone: ZoneId, categoryNames: List<String>, editing: Boolean): String {
        if (now <= 0) return raw
        val text = FoldedText(raw)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val hit = NamedDays.find(text, today).singleOrNull() ?: return raw
        val daysAgo = when (val period = hit.period) {
            Period.Today -> 0
            Period.Yesterday -> 1
            is Period.Days -> period.from.takeIf { it == period.to } ?: return raw
            else -> return raw
        }
        val said = text.original.substring(hit.range)
        // On the 26th "ngày 30 đóng tiền trọ" is a plan, not something paid last month. With the month it is a date.
        val day = today.minus(daysAgo.toLong(), ChronoUnit.DAYS)
        if (daysAgo > WEEK && day.month != today.month && MONTH.none { it in FoldedText.fold(said) }) return raw
        val written = text.original.replaceRange(hit.range, when (daysAgo) { 0 -> "hôm nay"; 1 -> "hôm qua"; else -> "$daysAgo ngày trước" })
        val entry = if (VietnameseAmountParser.findAllAmounts(raw).isEmpty()) editing && Words(raw).items.size <= SHORT && !SemanticFrame(raw, categoryNames).let { it.asksAmount || it.spending && it.summary }
            else SentencePurpose(written, categoryNames).purpose.let { it == Purpose.ENTRY || it == Purpose.LENT || it == Purpose.EDITING }
        return if (entry) written else raw
    }

    private const val WEEK = 7
    /** Longer than this it is no longer just "sửa ngày thành 17/12". */
    private const val SHORT = 9
    private val MONTH = listOf("/", "-", "thang")
}

package com.example.student_wallet.feature.transaction.search

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.TransactionFilter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class LedgerSearchTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val date = LocalDate.of(2026, 12, 1)
    private val row = Transaction(
        1, 45_000, TransactionType.EXPENSE, 1, "Ăn uống", "🍜", "Cơm trưa", PaymentMethod.CASH,
        Instant.parse("2026-11-30T17:00:00Z").toEpochMilli(),
    )

    @Test fun foldedSearchKeepsOriginalOffsetsIncludingEmojiAndCombiningAccents() {
        val text = "🍜 ĐIỆN, đie\u0323\u0302n và điện thoại"
        val tokens = SearchWords.tokens("Die")
        val ranges = SearchWords.matches(text, tokens)
        assertEquals(listOf("ĐIỆN", "đie\u0323\u0302n", "điện"), ranges.map { text.substring(it) })
        assertEquals(listOf("dien", "dien", "va", "dien", "thoai"), SearchWords.tokens(text))
        assertTrue(SearchWords.matches("tiền", listOf("ien")).isEmpty())
    }

    @Test fun operatorsAndPunctuationCannotChangeMatchSyntax() {
        val tokens = SearchWords.tokens("CƠM* \"trưa\" OR (NEAR/2) -x:com")
        assertEquals("com* trua* or* near* 2* x*", SearchWords.expression(tokens))
        assertTrue(SearchWords.tokens("\"' + - : * ()").isEmpty())
    }

    @Test fun allFiltersIntersectWhilePaymentSelectionIsInclusive() {
        val query = LedgerSearch(
            type = TransactionFilter.EXPENSE, minimum = 45_000, maximum = 50_000,
            from = date, through = date, payments = setOf(PaymentMethod.CASH, PaymentMethod.MOMO),
        )
        val second = row.copy(id = 2, amount = 50_000, paymentMethod = PaymentMethod.MOMO)
        val rows = listOf(
            second, row, row.copy(id = 3, amount = 44_999), row.copy(id = 4, amount = 50_001),
            row.copy(id = 5, paymentMethod = PaymentMethod.OTHER), row.copy(id = 6, type = TransactionType.INCOME),
            row.copy(id = 7, isDeleted = true), row.copy(id = 8),
        )
        assertEquals(listOf(second, row), query.select(rows, (1L..7L).toSet(), zone))
        assertTrue(query.select(rows, emptySet(), zone).isEmpty())
        assertEquals(rows.filterNot { it.isDeleted }, LedgerSearch().select(rows, null, zone))
    }

    @Test fun categoryUsesIdAndIntersectsWithSearchAndDateFilters() {
        val category = LedgerSearch(categoryId = row.categoryId)
        assertTrue(category.active && category.hasFilters)
        val sameName = row.copy(id = 2, categoryId = 2)
        val rows = listOf(row, sameName)
        assertEquals(listOf(row), category.select(rows, null, zone))
        assertTrue(category.select(rows, setOf(2L), zone).isEmpty())
        assertTrue(category.copy(from = date.plusDays(1)).select(rows, null, zone).isEmpty())
        assertEquals(rows, category.copy(categoryId = null).select(rows, null, zone))
    }

    @Test fun inclusiveDayRangeUsesTheDevicesLocalMidnight() {
        val start = row.timestampEpochMillis
        val end = Instant.parse("2026-12-01T17:00:00Z").toEpochMilli()
        val before = row.copy(timestampEpochMillis = start - 1)
        val last = row.copy(timestampEpochMillis = end - 1)
        val after = row.copy(timestampEpochMillis = end)
        val rows = listOf(before, row, last, after)
        assertEquals(listOf(row, last), LedgerSearch(from = date, through = date).select(rows, null, zone))
        assertEquals(rows.drop(1), LedgerSearch(from = date).select(rows, null, zone))
        assertEquals(rows.dropLast(1), LedgerSearch(through = date).select(rows, null, zone))
    }

    @Test fun dateBoundariesAlsoHandleShortDays() {
        val day = LocalDate.of(2026, 3, 8)
        val nextDay = Instant.parse("2026-03-09T04:00:00Z").toEpochMilli()
        val last = row.copy(timestampEpochMillis = nextDay - 1)
        val rows = listOf(last, row.copy(timestampEpochMillis = nextDay))
        assertEquals(listOf(last), LedgerSearch(from = day, through = day).select(rows, null, ZoneId.of("America/New_York")))
    }
}

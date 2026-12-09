package com.example.student_wallet.feature.scanner.common.form

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class TransactionDraftsTest {

    private val food = Category(1L, "Ăn uống", "🍜", TransactionType.EXPENSE, 0L)
    private val salary = Category(7L, "Trợ cấp / Lương", "💸", TransactionType.INCOME, 0L)
    private val categories = listOf(food, salary)
    private val draft = TransactionDraft(amountText = "45000", categoryId = 1L, note = "  Phở  ")

    @Test
    fun `amount keeps digits only`() {
        assertEquals("1250000", TransactionDrafts.sanitizeAmountText("1.250.000 đ"))
        assertEquals("", TransactionDrafts.sanitizeAmountText("000"))
    }

    @Test
    fun `amount must be positive and within the limit`() {
        assertEquals(999_000_000L, TransactionDrafts.parseAmount("999000000"))
        assertNull(TransactionDrafts.parseAmount("999000001"))
        assertNull(TransactionDrafts.parseAmount(""))
        assertNull(TransactionDrafts.parseAmount("0"))
    }

    @Test
    fun `category must match the transaction type`() {
        val mismatched = draft.copy(categoryId = salary.id)

        assertEquals(DraftError.MISSING_CATEGORY, TransactionDrafts.validate(mismatched, categories))
        assertNull(TransactionDrafts.toTransaction(mismatched, categories))
    }

    @Test
    fun `valid draft becomes a transaction`() {
        val transaction = TransactionDrafts.toTransaction(draft, categories, "/files/receipts/a.webp")!!

        assertNull(TransactionDrafts.validate(draft, categories))
        assertEquals(45_000L, transaction.amount)
        assertEquals("Ăn uống", transaction.categoryName)
        assertEquals("Phở", transaction.note)
        assertEquals("/files/receipts/a.webp", transaction.receiptImagePath)
    }

    @Test
    fun `picking a date keeps the time of day`() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val original = LocalDateTime.of(2026, 11, 28, 1, 30).atZone(zone).toInstant().toEpochMilli()
        val picked = LocalDateTime.of(2026, 11, 2, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        val moved = DraftDates.withPickedDate(original, picked, zone)

        assertEquals(
            LocalDateTime.of(2026, 11, 2, 1, 30).atZone(zone).toInstant().toEpochMilli(),
            moved,
        )
        assertEquals("02/11/2026", DraftDates.format(moved, zone))
        assertEquals(picked, DraftDates.toPickerMillis(moved, zone))
    }
}

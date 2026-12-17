package com.example.student_wallet.feature.transaction

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.transaction.entry.*
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class TransactionDraftTest {
    private val categories = listOf(
        Category(41, "Ăn uống", "🍜", TransactionType.EXPENSE, 0),
        Category(72, "Di chuyển", "🚌", TransactionType.EXPENSE, 0),
        Category(93, "Trợ cấp / Lương", "💸", TransactionType.INCOME, 0),
    )

    @Test fun editingPreservesIdentityAndReceiptAndTrimsNote() {
        val original = Transaction(19, 50_000, TransactionType.EXPENSE, 41, "Ăn uống", "🍜", "Cũ", PaymentMethod.MOMO, 123, "/receipts/original.webp")
        val edited = TransactionDraft.from(original).copy(expression = "20000+15000", note = "  Bữa trưa  ").transaction(categories)
        assertEquals(19L, edited.id)
        assertEquals(35_000L, edited.amount)
        assertEquals("Bữa trưa", edited.note)
        assertEquals(original.receiptImagePath, edited.receiptImagePath)
        assertEquals(original.paymentMethod, edited.paymentMethod)
        assertEquals(original.timestampEpochMillis, edited.timestampEpochMillis)
    }

    @Test fun categoryMustExistAndMatchIncomeOrExpense() {
        val draft = TransactionDraft(expression = "100", timestamp = 1)
        assertThrows(MissingCategoryException::class.java) { draft.transaction(categories) }
        assertThrows(MissingCategoryException::class.java) { draft.copy(categoryId = 93).transaction(categories) }
        assertThrows(MissingCategoryException::class.java) { draft.copy(categoryId = 999).transaction(categories) }
    }

    @Test fun suggestionsUseWholeWordsAndSharedCategoryIds() {
        assertEquals(41L, CategorySuggester.suggest("Cơm trưa", TransactionType.EXPENSE, categories)?.id)
        assertEquals(72L, CategorySuggester.suggest("Grab về nhà", TransactionType.EXPENSE, categories)?.id)
        assertEquals(93L, CategorySuggester.suggest("Lương tháng 12", TransactionType.INCOME, categories)?.id)
        assertNull(CategorySuggester.suggest("photo", TransactionType.EXPENSE, categories))
        assertNull(CategorySuggester.suggest("Cơm trưa", TransactionType.INCOME, categories))
    }

    @Test fun pickerUsesUtcDayAndPreservesLocalTime() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val original = Instant.parse("2026-12-09T18:30:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-12-10T00:00:00Z").toEpochMilli(), EntryDates.pickerMillis(original, zone))
        val picked = Instant.parse("2026-11-02T00:00:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-11-01T18:30:00Z").toEpochMilli(), EntryDates.withDate(original, picked, zone))
    }

    @Test fun hasUnsavedChangesTracksNewEditAndRevert() {
        val emptyNew = TransactionDraft(timestamp = 100L)
        assertFalse(emptyNew.hasUnsavedChanges)
        assertTrue(emptyNew.copy(categoryId = 41).hasUnsavedChanges)
        assertTrue(emptyNew.copy(type = TransactionType.INCOME).hasUnsavedChanges)
        assertTrue(emptyNew.copy(paymentMethod = PaymentMethod.MOMO).hasUnsavedChanges)
        assertTrue(emptyNew.copy(timestamp = 200L).hasUnsavedChanges)
        assertFalse(emptyNew.copy(timestamp = 200L).copy(timestamp = 100L).hasUnsavedChanges)
        assertTrue(emptyNew.copy(expression = "50000").hasUnsavedChanges)
        assertTrue(emptyNew.copy(note = "Cà phê").hasUnsavedChanges)

        val original = Transaction(19, 50_000, TransactionType.EXPENSE, 41, "Ăn uống", "🍜", "Cũ", PaymentMethod.MOMO, 123, null)
        val editDraft = TransactionDraft.from(original)
        assertFalse(editDraft.hasUnsavedChanges)
        assertTrue(editDraft.copy(categoryId = 72).hasUnsavedChanges)
        assertTrue(editDraft.copy(timestamp = 456).hasUnsavedChanges)
        assertTrue(editDraft.copy(paymentMethod = PaymentMethod.CASH).hasUnsavedChanges)

        val modified = editDraft.copy(expression = "60000")
        assertTrue(modified.hasUnsavedChanges)
        assertFalse(modified.copy(expression = "50000").hasUnsavedChanges)
    }
}

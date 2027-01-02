package com.example.student_wallet.feature.transaction

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.transaction.entry.frequentCategories
import com.example.student_wallet.feature.transaction.search.withQuery
import org.junit.Assert.assertEquals
import org.junit.Test

class LedgerActionsTest {
    @Test fun recentQueriesAreTrimmedDeduplicatedAndBounded() {
        val previous = (1..8).fold(emptyList<String>()) { terms, i -> terms.withQuery("Book $i") }
        assertEquals(listOf("book 4", "Book 8", "Book 7", "Book 6", "Book 5", "Book 3"),
            previous.withQuery(" book 4 ").withQuery("   "))
    }

    @Test fun frequentCategoriesOnlyUsePostedRowsOfTheSelectedWalletAndType() {
        val food = Category(1, "Meals", "A", TransactionType.EXPENSE, 0)
        val rent = food.copy(id = 2)
        val row = Transaction(1, 1000, food.type, 1, food.name, food.emoji, "", PaymentMethod.CASH, 1, walletId = 1)
        val other = row.copy(categoryId = 2)
        val rows = listOf(row, row.copy(id = 2), other, other.copy(walletId = 2), other.copy(isDeleted = true),
            other.copy(isWalletFee = true), other.copy(type = TransactionType.INCOME), other.copy(timestampEpochMillis = 10))
        assertEquals(listOf(food), frequentCategories(rows, listOf(food, rent), food.type, 1, 2))
    }
}

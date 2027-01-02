package com.example.student_wallet.core.domain.budget

import com.example.student_wallet.core.domain.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PostedTransactionsTest {
    @Test fun futureEntryAppearsAtTheCutoffWithoutAnotherDatabaseWrite() = runTest {
        val row = Transaction(1, 10, TransactionType.EXPENSE, 1, "Food", "", "", PaymentMethod.CASH, 100)
        val future = row.copy(id = 3, timestampEpochMillis = 101)
        val result = flowOf(listOf(row, row.copy(id = 2, isDeleted = true), future))
            .postingSnapshots { testScheduler.currentTime + 99 }.toList()
        assertEquals(listOf(PostingSnapshot(emptyList(), 2), PostingSnapshot(listOf(row), 2),
            PostingSnapshot(listOf(row, future), 2)), result)
    }
}

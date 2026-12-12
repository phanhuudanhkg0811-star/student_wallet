package com.example.student_wallet.feature.transaction.search

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomLedgerIndexTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val row = Transaction(1, 45_000, TransactionType.EXPENSE, 1, "Ăn uống", "🍜", "Cơm trưa", PaymentMethod.CASH, 0)

    @Test fun existingRowsEditsDeleteAndUndoAreSearchableByTheirCurrentText() {
        RoomLedgerIndex(context).use { index ->
            val original = listOf(row, row.copy(id = 2, note = "Cơm tối"))
            assertEquals(setOf(1L), index.find(original, SearchWords.tokens("com tr uo")))
            assertEquals(setOf(1L, 2L), index.find(original, SearchWords.tokens("ĂN")))
            assertTrue(index.find(original, SearchWords.tokens("() **")).isEmpty())
            val changed = listOf(row.copy(note = "Trả tiền", categoryName = "Điện nước"))
            assertTrue(index.find(changed, SearchWords.tokens("com")).isEmpty())
            val tokens = SearchWords.tokens("dien tra")
            assertEquals(setOf(1L), index.find(changed, tokens))
            assertTrue(index.find(listOf(changed.single().copy(isDeleted = true)), tokens).isEmpty())
            assertEquals(setOf(1L), index.find(changed, tokens))
            assertTrue(index.find(emptyList(), tokens).isEmpty())
        }
    }

    @Test fun measureWarmSearchAcrossTenThousandRows() {
        val rows = List(10_000) { i ->
            row.copy(id = i + 1L, note = if (i % 10 == 0) "Cơm trưa $i" else "Cà phê $i")
        }
        val query = LedgerSearch(text = "com tr", minimum = 40_000, payments = setOf(PaymentMethod.CASH))
        val zone = ZoneId.systemDefault()
        RoomLedgerIndex(context).use { index ->
            fun search() = query.select(rows, index.find(rows, SearchWords.tokens(query.text)), zone)
            repeat(10) { assertEquals(1_000, search().size) }
            val times = List(100) {
                val start = System.nanoTime()
                val result = search()
                val elapsed = System.nanoTime() - start
                assertEquals(1_000, result.size)
                elapsed / 1_000_000.0
            }.sorted()
            Log.i("LedgerSearch", "10k entries, warm query + filters, p50=${times[49]} ms, p95=${times[94]} ms")
            assertTrue(index.find(emptyList(), SearchWords.tokens(query.text)).isEmpty())
        }
    }
}

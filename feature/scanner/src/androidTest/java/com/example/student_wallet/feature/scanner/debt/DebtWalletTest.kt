package com.example.student_wallet.feature.scanner.debt

import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DebtWalletTest {
    @get:Rule val rule = createComposeRule()

    private val account = ReceivingAccount("970436", "DEMO0000", "MAU")
    private val request = RepaymentRequest("r", "An", 120_000L, "Chia tiền ăn tối", account, 10L)

    @Test fun walletOptionIsExplicitAndCanBeSwitchedOff() {
        val events = mutableListOf<DebtIntent>()
        rule.setContent {
            Student_walletTheme { DebtStatusAction(request, null, { events.add(it) }, false) }
        }
        rule.onNodeWithText("Đánh dấu đã nhận tiền").performClick()
        rule.onNodeWithText("Ghi vào Ví").assertIsOn().performClick()
        rule.onNodeWithText("Xác nhận").performClick()
        rule.runOnIdle { assertEquals(listOf(DebtIntent.SetPaid("r", true)), events) }
        rule.onNodeWithText("Đánh dấu đã nhận tiền").performClick()
        rule.onNodeWithText("Ghi vào Ví").assertIsOn()
        rule.onNodeWithText("Xác nhận").performClick()
        rule.runOnIdle { assertEquals(DebtIntent.SetPaid("r", true, recordInWallet = true), events.last()) }
    }

    @Test fun linkedEntryOpensAndUndoRequiresConfirmation() {
        val paid = request.copy(walletTransactionId = 17L, paidAtEpochMillis = 20L)
        val row = request.income(20L, 1L, "↩️").copy(id = 17L)
        val events = mutableListOf<DebtIntent>()
        rule.setContent {
            Student_walletTheme {
                androidx.compose.foundation.layout.Column {
                    WalletEntry(paid, row)
                    DebtStatusAction(paid, row, { events.add(it) }, false)
                }
            }
        }
        rule.onNodeWithText("Xem giao dịch").performClick()
        rule.onNodeWithText("An · Chia tiền ăn tối").assertExists()
        rule.onNodeWithText("Đóng").performClick()
        rule.onNodeWithText("Hoàn tác xác nhận").performClick()
        rule.onNodeWithText("Hủy").performClick()
        rule.runOnIdle { assertTrue(events.isEmpty()) }
        rule.onNodeWithText("Hoàn tác xác nhận").performClick()
        rule.onNodeWithText("Hoàn tác").performClick()
        rule.runOnIdle {
            assertEquals(DebtIntent.SetPaid("r", false, expectedTransactionId = 17L), events.single())
        }
    }

    @Test fun failedLinkRollsBackAndConcurrentConfirmationPostsOnce() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val wallet = RoomDebtWallet(db)
            val failure = runCatching { wallet.post(request, 100) { throw IOException() } }
            assertTrue(failure.exceptionOrNull() is IOException)
            assertTrue(db.transactionDao().observeAll().first().isEmpty())
            assertTrue(db.categoryDao().observeAll().first().isEmpty())

            val store = object : DebtStore {
                override val data = MutableStateFlow(DebtData(account, listOf(request)))
                override suspend fun update(transform: (DebtData) -> DebtData) {
                    data.value = transform(data.value)
                }
            }
            val service = DebtPayments(store, wallet)
            val pay = DebtIntent.SetPaid("r", true, recordInWallet = true)
            val results = List(3) { async { service.setPaid(pay, 100) } }.awaitAll()
            assertEquals(1, results.count { it })
            val id = requireNotNull(store.data.value.requests.single().walletTransactionId)
            assertEquals(id, db.transactionDao().observeAll().first().single().id)
            assertEquals(120_000L, wallet.observe(id).first()?.amount)
            val undo = DebtIntent.SetPaid("r", false, expectedTransactionId = id)
            db.transactionDao().softDelete(id)
            assertTrue(runCatching { service.setPaid(undo, 110) }.exceptionOrNull() is IncomeChanged)
            db.transactionDao().restore(id)
            assertTrue(service.setPaid(undo, 120))
            assertTrue(db.transactionDao().observeAll().first().isEmpty())
            assertTrue(service.setPaid(pay, 130))
            assertEquals("Thu hồi nợ", db.categoryDao().observeAll().first().single().name)
            assertEquals(1, db.transactionDao().observeAll().first().size)
        } finally {
            db.close()
        }
    }
}

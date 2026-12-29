package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.PaymentNotice
import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import com.example.student_wallet.core.data.local.entity.BankImportEntity
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.scanner.R
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DebtWalletTest {
    @get:Rule val rule = createComposeRule()

    /** Labels follow the device language, so look them up instead of assuming Vietnamese. */
    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private val account = ReceivingAccount("970436", "DEMO0000", "MAU")
    private val request = RepaymentRequest("r", "An", 120_000L, "Chia tiền ăn tối", account, 10L)

    @Test fun mismatchRequiresSeparateCheckAndDoesNotClaimNotice() {
        val events = mutableListOf<DebtIntent>()
        val review = DebtReview(listOf(PaymentNotice("SW12345678", 10_000, 11, "a")), request.amount)
        rule.setContent {
            Student_walletTheme { DebtStatusAction(request, null, { events.add(it) }, false, review) }
        }
        rule.onNodeWithText("Kiểm tra khoản thu").performClick()
        rule.onNodeWithText(text(R.string.scanner_action_confirm)).assertIsNotEnabled()
        rule.onNodeWithText("Tôi đã kiểm tra", substring = true).performClick()
        rule.onNodeWithText(text(R.string.scanner_action_confirm)).assertIsEnabled().performClick()
        rule.runOnIdle { assertEquals(DebtIntent.SetPaid("r", true, true, manuallyReviewed = setOf("a")), events.single()) }
    }

    @Test fun sepayMatchStillNeedsTheUserAndAShortPaymentNeedsACheck() {
        val events = mutableListOf<DebtIntent>()
        val matched = ServerPayment(ServerStatus.MATCHED, 2, false, request.amount)
        val short = ServerPayment(ServerStatus.SHORT, 2, true, 100_000)
        val shown = androidx.compose.runtime.mutableStateOf(matched)
        rule.setContent {
            Student_walletTheme {
                DebtStatusAction(request, null, { events.add(it) }, false, DebtReview(emptyList(), request.amount, shown.value))
            }
        }
        rule.onNodeWithText("Đối chiếu và xác nhận").performClick()
        rule.onNodeWithText("SePay đã báo nhận", substring = true).assertExists()
        rule.runOnIdle { assertTrue(events.isEmpty()) }
        rule.onNodeWithText(text(R.string.scanner_action_confirm)).performClick()
        rule.runOnIdle { assertEquals(DebtIntent.SetPaid("r", true, true, seenServer = matched), events.single()) }

        rule.runOnIdle { shown.value = short }
        rule.onNodeWithText("Kiểm tra khoản thu").performClick()
        rule.onNodeWithText(text(R.string.scanner_action_confirm)).assertIsNotEnabled()
        rule.onNodeWithText("Tôi đã kiểm tra", substring = true).performClick()
        rule.onNodeWithText(text(R.string.scanner_action_confirm)).assertIsEnabled()
    }

    @Test fun tickIsDrawnOnceAfterSavingAndNotWhenReopened() {
        val paid = androidx.compose.runtime.mutableStateOf(false)
        val shown = androidx.compose.runtime.mutableStateOf(true)
        rule.setContent {
            Student_walletTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.testTag("tick")) {
                    if (shown.value) PaidTick("r", paid.value)
                }
            }
        }
        fun pixels() = rule.onNodeWithTag("tick").captureToImage().toPixelMap().buffer
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { paid.value = true }
        rule.mainClock.advanceTimeBy(100)
        val early = pixels()
        rule.mainClock.advanceTimeBy(1_000)
        val done = pixels()
        assertFalse(early.contentEquals(done))

        rule.runOnUiThread { shown.value = false }
        rule.mainClock.advanceTimeBy(100)
        rule.runOnUiThread { shown.value = true }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertTrue(done.contentEquals(pixels()))
    }

    @Test fun noticeMustStillMatchAndRoomBlocksBudgetDoubleImport() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val code = "SW12345678"
            val credit = PaymentNotice(code, request.amount, 11, "one")
            val inbox = object : PaymentNoticeInbox {
                override val state = MutableStateFlow(PaymentInboxState(true, listOf(credit.copy(amount = 1))))
                override suspend fun finish(fingerprint: String) {
                    assertEquals("one", fingerprint)
                    state.value = PaymentInboxState(true)
                }
            }
            val store = object : DebtStore {
                override val data = MutableStateFlow(DebtData(account, listOf(request.copy(paymentCode = code))))
                override suspend fun update(transform: (DebtData) -> DebtData) { data.value = transform(data.value) }
            }
            val service = DebtPayments(store, RoomDebtWallet(db), inbox)
            val pay = DebtIntent.SetPaid("r", true, true, notificationId = "one")
            assertTrue(!service.setPaid(pay, 21))
            assertTrue(!service.setPaid(pay.copy(notificationId = null), 21))
            assertTrue(db.transactionDao().observeAll().first().isEmpty())
            inbox.state.value = PaymentInboxState(true, listOf(credit))
            assertTrue(!service.setPaid(pay.copy(notificationId = null, manuallyReviewed = setOf("one")), 22))
            assertTrue(service.setPaid(pay, 22))
            assertTrue(!service.setPaid(pay, 23))
            assertEquals(-1L, db.budgetDao().claimBankImport(BankImportEntity("one")))
            assertEquals(1, db.transactionDao().observeAll().first().size)
            assertTrue(inbox.state.value.credits.isEmpty())
            val paid = store.data.value.requests.single()
            assertEquals("one", paid.notificationId)
            assertTrue(service.setPaid(DebtIntent.SetPaid("r", false, expectedTransactionId = paid.walletTransactionId), 24))
            assertTrue(db.transactionDao().observeAll().first().isEmpty())
            assertEquals(null, store.data.value.requests.single().notificationId)
        } finally {
            db.close()
        }
    }

    @Test fun exportedQrKeepsEveryModuleAndQuietZone() {
        val payload = requireNotNull(DebtForms.payload(request.copy(paymentCode = "SW12345678")))
        val output = java.io.ByteArrayOutputStream()
        writeQrPng(payload, output)
        val image = android.graphics.BitmapFactory.decodeByteArray(output.toByteArray(), 0, output.size())
        val matrix = com.example.student_wallet.core.domain.payment.qr.QrEncoder.encode(payload)
        for (x in -4 until matrix.size + 4) for (y in -4 until matrix.size + 4) {
            val pixel = image.getPixel((x + 4) * 12 + 6, (y + 4) * 12 + 6)
            assertEquals(matrix.isDark(x, y), pixel == android.graphics.Color.BLACK)
        }
        image.recycle()
    }

    @Test fun walletOptionIsExplicitAndCanBeSwitchedOff() {
        val events = mutableListOf<DebtIntent>()
        rule.setContent {
            Student_walletTheme { DebtStatusAction(request, null, { events.add(it) }, false) }
        }
        rule.onNodeWithText(text(R.string.scanner_debt_action_mark_paid)).performClick()
        rule.onNodeWithText(text(R.string.scanner_debt_record_in_wallet)).assertIsOn().performClick()
        rule.onNodeWithText(text(R.string.scanner_action_confirm)).performClick()
        rule.runOnIdle { assertEquals(listOf(DebtIntent.SetPaid("r", true)), events) }
        rule.onNodeWithText(text(R.string.scanner_debt_action_mark_paid)).performClick()
        rule.onNodeWithText(text(R.string.scanner_debt_record_in_wallet)).assertIsOn()
        rule.onNodeWithText(text(R.string.scanner_action_confirm)).performClick()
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
        rule.onNodeWithText(text(R.string.scanner_debt_action_view_tx)).performClick()
        rule.onNodeWithText("An · Chia tiền ăn tối").assertExists()
        rule.onNodeWithText(text(R.string.scanner_action_close)).performClick()
        rule.onNodeWithText(text(R.string.scanner_debt_action_undo_confirm)).performClick()
        rule.onNodeWithText(text(R.string.scanner_action_cancel)).performClick()
        rule.runOnIdle { assertTrue(events.isEmpty()) }
        rule.onNodeWithText(text(R.string.scanner_debt_action_undo_confirm)).performClick()
        rule.onNodeWithText(text(R.string.scanner_action_undo)).performClick()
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

    @Test fun failedCashEditLinkRollsBackRoomAndKeepsTheOriginalDebt() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val original = request.copy(groupId = "g", paymentCode = "SW12345678", receiptPath = "old.webp")
            val other = request.copy(id = "other", groupId = "g", paymentCode = "SW12345679")
            val initial = DebtData(account, listOf(other, original))
            val remainder = original.copy(id = "remainder", amount = 100_000, paymentCode = "SW1234567A")
            val cash = original.copy(
                id = "cash", amount = 20_000, paymentCode = "SW1234567B", byCash = true, receiptPath = null,
            )
            val store = object : DebtStore {
                override val data = MutableStateFlow(initial)
                var refuseLink = true
                var attemptedLink: Long? = null

                override suspend fun update(transform: (DebtData) -> DebtData) {
                    val next = transform(data.value)
                    if (refuseLink) {
                        attemptedLink = next.requests.single { it.id == cash.id }.walletTransactionId
                        throw IOException("cash edit link failed")
                    }
                    data.value = next
                }
            }
            val payments = DebtPayments(store, RoomDebtWallet(db))

            val failure = runCatching { payments.editForCash(original, remainder, cash, at = 100) }

            assertEquals("cash edit link failed", failure.exceptionOrNull()?.message)
            assertTrue(requireNotNull(store.attemptedLink) > 0)
            assertEquals(initial, store.data.value)
            assertTrue(db.transactionDao().observeAll().first().isEmpty())
            assertTrue(db.categoryDao().observeAll().first().isEmpty())

            store.refuseLink = false
            assertTrue(payments.editForCash(original, remainder, cash, at = 110))
            val income = db.transactionDao().observeAll().first().single()
            assertEquals(cash.amount, income.amount)
            assertEquals(
                listOf(other, remainder, cash.copy(paidAtEpochMillis = 110, walletTransactionId = income.id)),
                store.data.value.requests,
            )
        } finally {
            db.close()
        }
    }
}

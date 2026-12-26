package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.ProvideAppLanguage
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PayUiTest {
    @get:Rule val rule = createComposeRule()

    private val draft = PaySession(
        id = "s1", bankBin = "970436", accountNumber = "0011001234567", recipientName = "QUAN COM", amount = 35_000,
        content = null, codeAllowed = true, categoryId = 1, categoryName = "Ăn uống", categoryEmoji = "🍜", note = "Cơm trưa",
        createdAt = 1_800_000_000_000, bankId = null,
    )
    private val waiting = draft.copy(
        bankId = "mb", code = "SX12AB34CD", status = PayStatus.WAITING, launch = LaunchKind.PREFILLED, registered = true,
    )
    private val mb = PayBanks.find("mb")
    private val signal = DebitSignal(SignalSource.SEPAY, "1", 35_000, 1_800_000_000_000, "SX12AB34CD", "mb")
    private val found = PayCheck(PayMatch.Found(listOf(signal), sure = true))
    private val events = mutableListOf<PayIntent>()

    private fun state(session: PaySession, check: PayCheck = PayCheck()) = PayUiState(
        loading = false, session = session, bank = PayBanks.find(session.bankId), hasEvidence = true,
        kinds = PayBanks.all.associate { it.id to if (it.prefill) LaunchKind.PREFILLED else LaunchKind.APP_ONLY },
        reconcilable = setOf("mb"), check = check,
    )

    @Composable
    private fun Phone(dark: Boolean = false, language: AppLanguage = AppLanguage.VI, content: @Composable () -> Unit) {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.3f)) {
            ProvideAppLanguage(language) {
                Student_walletTheme(darkTheme = dark) { Box(Modifier.requiredSize(360.dp, 640.dp)) { content() } }
            }
        }
    }

    @Test fun reviewShowsEverythingAndAsksForTheCode() {
        var ui by mutableStateOf(state(draft))
        rule.setContent { Phone { PayContent(ui, { events += it }, {}) } }
        rule.onNodeWithText("35.000", substring = true).assertExists()
        rule.onNodeWithText("QUAN COM").assertExists()
        rule.onNodeWithText("Vietcombank").assertExists()
        rule.onNodeWithText("Tên trên mã, chưa xác minh").assertExists()
        rule.onNodeWithText("0011001234567").assertDoesNotExist()
        rule.onNodeWithText("Cơm trưa").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Thêm mã đối chiếu").performScrollTo().performClick()
        assertEquals(PayIntent.AddCode(true), events.single())

        rule.onNodeWithText("Không có").assertExists()
        ui = ui.copy(bank = mb, addCode = true)
        rule.onNodeWithText("SX••••••••").assertExists()
        rule.onNodeWithText("Tự ghi chi").performScrollTo().performClick()
        assertEquals(PayIntent.AutoRecord(true), events.last())
        rule.onNodeWithText("Mở MB Bank").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(PayIntent.OpenBank, events.last())
        rule.onNodeWithText("Tự nhập, không dùng VietQR.io").assertIsDisplayed()
    }

    @Test fun merchantContentIsShownUnchangedWithoutTheCodeSwitch() {
        rule.setContent { Phone { PayContent(state(draft.copy(content = "DH 001", codeAllowed = false)), {}, {}) } }
        rule.onNodeWithText("DH 001").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Nội dung trong mã QR được giữ nguyên.").assertExists()
        rule.onNodeWithText("Thêm mã đối chiếu").assertDoesNotExist()
    }

    @Test fun bankListPutsTheLastBankFirstAndNamesEachAbility() {
        var chosen: String? = null
        rule.setContent { Phone { BankChoices(state(draft).copy(bank = PayBanks.find("icb"))) { chosen = it } } }
        val top = rule.onNodeWithText("VietinBank iPay").fetchSemanticsNode().boundsInRoot.top
        assertTrue(top < rule.onNodeWithText("MB Bank").fetchSemanticsNode().boundsInRoot.top)
        rule.onNodeWithText("Điền sẵn · Tự đối chiếu").assertExists()
        rule.onNodeWithText("VCB Digibank").performScrollTo().performClick()
        assertEquals("vcb", chosen)
    }

    @Test fun waitingOffersAnotherAppOrCash() {
        rule.setContent { Phone { PayContent(state(waiting).copy(installed = setOf("mb", "vcb")), { events += it }, {}) } }
        rule.onNodeWithText("Đổi cách trả").performScrollTo().performClick()
        // The app in use is not offered again.
        assertEquals(1, rule.onAllNodesWithText("MB Bank").fetchSemanticsNodes().size)
        rule.onNodeWithText("VCB Digibank").performClick()
        assertEquals(PayIntent.Ask(PayQuestion.Switch("vcb")), events.last())
        rule.onNodeWithText("Đổi cách trả").performScrollTo().performClick()
        rule.onNodeWithText("Tiền mặt").performClick()
        assertEquals(PayIntent.Ask(PayQuestion.Switch(null)), events.last())
    }

    @Test fun changingTheAppNamesTheOneThatMayHavePaid() {
        rule.setContent { Phone { PayContent(state(waiting).copy(question = PayQuestion.Switch(null)), { events += it }, {}) } }
        rule.onNodeWithText("Bạn chưa chuyển ở MB Bank đúng không?").assertIsDisplayed()
        rule.onNodeWithText("Chưa chuyển").performClick()
        assertEquals(PayIntent.Accept, events.last())
    }

    @Test fun appsOnThePhoneComeFirstAndTheRestIsOneTapAway() {
        var chosen: String? = null
        rule.setContent { Phone { BankChoices(state(draft).copy(installed = setOf("vcb", "momo"))) { chosen = it } } }
        rule.onNodeWithText("VCB Digibank").assertIsDisplayed()
        rule.onNodeWithText("MoMo").assertIsDisplayed()
        rule.onNodeWithText("Techcombank Mobile").assertDoesNotExist()
        rule.onNodeWithText("Xem tất cả ngân hàng và ví").performClick()
        rule.onNodeWithText("GPBank").performScrollTo().performClick()
        assertEquals("gpb", chosen)
    }

    @Test fun waitingNeverLooksPaid() {
        var ui by mutableStateOf(state(waiting))
        rule.setContent { Phone(dark = true) { PayContent(ui, { events += it }, {}) } }
        rule.onNodeWithText("Chưa phát hiện tiền ra").assertExists()
        rule.onNodeWithText("Chưa ghi vào Ví").assertExists()
        rule.onNodeWithText("Đã ghi chi").assertDoesNotExist()
        rule.onNodeWithText("Mở MB Bank").assertDoesNotExist()
        rule.onNodeWithText("đừng chuyển lần nữa", substring = true).assertExists()
        rule.onNodeWithText("Bạn đã trả 35.000 đ chưa?").assertIsDisplayed()

        ui = state(waiting, PayCheck(offline = true))
        rule.onNodeWithText("Mất kết nối").assertExists()
        rule.onNodeWithText("Đã trả, ghi vào Ví").assertIsDisplayed().assertIsEnabled()

        ui = state(waiting, PayCheck(PayMatch.Review(ReviewReason.AMOUNT, listOf(signal))))
        rule.onNodeWithText("Cần bạn kiểm tra").assertExists()
        rule.onNodeWithText("Ghi khoản chi này").assertDoesNotExist()

        ui = state(waiting).copy(hasEvidence = false)
        rule.onNodeWithText("Kiểm tra lại").assertDoesNotExist()
        rule.onNodeWithText("Chưa phát hiện tiền ra").assertDoesNotExist()
        rule.onNodeWithText("Đã trả, ghi vào Ví").assertIsDisplayed().performClick()
        assertEquals(PayIntent.Paid, events.last())
        rule.onNodeWithText("Chưa trả").assertIsDisplayed().performClick()
        assertEquals(PayIntent.NotPaid, events.last())

        ui = state(waiting.copy(bankId = "vcb", launch = LaunchKind.QR_IMAGE))
        rule.onNodeWithText("Trong VCB Digibank", substring = true).assertExists()
        rule.onNodeWithText("Mở lại VCB Digibank").assertIsDisplayed().performClick()
        assertEquals(PayIntent.Reopen, events.last())

        ui = state(waiting, found)
        rule.onNodeWithText("Đã phát hiện tiền ra").assertExists()
        rule.onNodeWithText("Chưa ghi vào Ví").assertExists()
        rule.onNodeWithText("Ghi khoản chi này").assertIsDisplayed().performClick()
        assertEquals(PayIntent.RecordFound, events.last())
    }

    @Test fun recordedSeparatesTheThreeFacts() {
        val row = Transaction(
            id = 5, amount = 35_000, type = TransactionType.EXPENSE, categoryId = 1, categoryName = "Ăn uống", categoryEmoji = "🍜",
            note = "Ghi chú riêng", paymentMethod = PaymentMethod.BANK_TRANSFER, timestampEpochMillis = 1_800_000_000_000,
        )
        val session = waiting.copy(status = PayStatus.RECORDED, transactionId = 5, recordedBy = RecordSource.SEPAY)
        var ui by mutableStateOf(state(session).copy(transaction = row, balance = 965_000))
        rule.setContent { Phone { PayContent(ui, {}, {}) } }
        rule.onNodeWithText("Đã ghi chi").assertIsDisplayed()
        rule.onNodeWithText("965.000", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("SePay báo, bạn xác nhận").assertExists()
        rule.onNodeWithText("Xem trong ứng dụng ngân hàng").assertExists()
        rule.onNodeWithText("Xem giao dịch").performClick()
        rule.onNodeWithText("Ghi chú riêng").assertIsDisplayed()
        rule.onNodeWithText("Đóng").performClick()

        ui = ui.copy(transaction = null)
        rule.onNodeWithText("Giao dịch này không còn trong Ví", substring = true).assertExists()
        rule.onNodeWithText("Xem giao dịch").assertDoesNotExist()
    }

    @Test fun repeatDialogOffersTheWaitingPaymentFirst() {
        var opened: String? = null
        val question = PayQuestion.Repeat("other", StartOptions("mb", addCode = false))
        rule.setContent { Phone { PayContent(state(draft).copy(question = question), { events += it }, {}, { opened = it }) } }
        rule.onNodeWithText("Xem khoản đang chờ").performClick()
        assertEquals("other", opened)
        assertEquals(listOf<PayIntent>(PayIntent.Dismiss), events)
    }

    @Test fun everyLanguageKeepsTheActionsReachable() {
        var language by mutableStateOf(AppLanguage.VI)
        rule.setContent { Phone(language = language) { PayContent(state(waiting, found), {}, {}) } }
        val seen = mutableSetOf<String>()
        for (next in AppLanguage.entries.filter { it != AppLanguage.SYSTEM }) {
            language = next
            rule.waitForIdle()
            val buttons = rule.onAllNodes(hasClickAction() and hasText("", substring = true)).fetchSemanticsNodes()
                .filter { it.config.contains(SemanticsProperties.Role) }
            assertTrue("$next", buttons.size >= 3)
            val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
            buttons.takeLast(3).forEach { assertTrue("$next", it.boundsInRoot.height > 0 && it.boundsInRoot.bottom <= screen.bottom + 1) }
            seen += buttons.takeLast(3).joinToString { it.config[SemanticsProperties.Text].joinToString() }
        }
        assertEquals(10, seen.size)
    }

    @Test fun listShowsStatesAndOpensAPayment() {
        var opened: String? = null
        val list = PayListState(false, listOf(waiting, waiting.copy(id = "s2", status = PayStatus.NOT_PAID)), mapOf("s1" to found))
        rule.setContent { Phone { PayListContent(list, {}, { opened = it }) } }
        rule.onNodeWithText("Chưa thanh toán").assertExists()
        rule.onNodeWithText("Đã phát hiện tiền ra").performClick()
        assertEquals("s1", opened)
    }
}

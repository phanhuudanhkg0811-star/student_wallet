package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.core.domain.payment.PaymentNotice
import com.example.student_wallet.core.ui.locale.ProvideAppLanguage
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AskUiTest {
    @get:Rule val rule = createComposeRule()

    private val account = ReceivingAccount("970436", "DEMO0000", "TAI KHOAN MAU")
    private val request = RepaymentRequest(
        "r", "An", 120_000L, "Lẩu tối", account, System.currentTimeMillis(), paymentCode = "SW12AB34CD",
    )
    private val events = mutableListOf<DebtIntent>()

    @Composable
    private fun Phone(language: AppLanguage = AppLanguage.VI, content: @Composable () -> Unit) {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.3f)) {
            ProvideAppLanguage(language) { Student_walletTheme { Box(Modifier.requiredSize(360.dp, 640.dp)) { content() } } }
        }
    }

    @Test fun everyoneIsListedWithTheirShareBeforeAnythingIsCreated() {
        rule.setContent { Phone { RequestFormPage(DebtForms.newForm, account, null, false, { events += it }, recent = listOf("Duy")) } }
        rule.onNodeWithText("Tổng đã trả (đ)").performTextInput("480000")
        rule.onNodeWithText("Thu của ai?").performScrollTo().performTextInput("An,Bình,")
        rule.onNodeWithText("+ Duy").performScrollTo().performClick()
        rule.onNodeWithText("Mình tự trả").performScrollTo().assertIsDisplayed()
        assertEquals(4, rule.onAllNodesWithText("120.000 đ").fetchSemanticsNodes().size)
        rule.onNodeWithText("Tính cả phần của mình").performScrollTo().performClick()
        assertEquals(3, rule.onAllNodesWithText("160.000 đ").fetchSemanticsNodes().size)
        rule.onNodeWithText("Tạo 3 mã QR").assertIsDisplayed().performClick()
        val form = (events.last { it is DebtIntent.ChangeRequestForm } as DebtIntent.ChangeRequestForm).form
        assertEquals(listOf("An", "Bình", "Duy"), form.names)
        assertEquals(DebtIntent.CreateRequest, events.last())
    }

    @Test fun theListAsksOneTapAndSendsOddEvidenceToACheck() {
        var asked: String? = null
        var ui by mutableStateOf(DebtUiState(isLoading = false, account = account, unpaid = listOf(request)))
        rule.setContent { Phone { DebtListPage(ui, { events += it }, { asked = it.id }) } }
        rule.onNodeWithText("Chưa gửi").assertExists()
        rule.onNodeWithText("Gửi mã").performScrollTo().performClick()
        assertEquals("r", asked)
        rule.onNodeWithText("Đã nhận").performClick()
        assertEquals(DebtIntent.Receive("r"), events.last())

        val at = request.createdAtEpochMillis + 1
        ui = ui.copy(inbox = PaymentInboxState(true, listOf(PaymentNotice("SW12AB34CD", 120_000, at, "a"))))
        rule.onNodeWithText("Đã thấy tiền vào, đúng mã").assertExists()
        rule.onNodeWithText("Gửi mã").assertDoesNotExist()
        ui = ui.copy(inbox = PaymentInboxState(true, listOf(PaymentNotice("SW12AB34CD", 20_000, at, "a"))))
        rule.onNodeWithText("Kiểm tra").assertExists()
        rule.onNodeWithText("Đã nhận").assertDoesNotExist()
    }

    @Test fun theMessageNamesTheAccountAndChangesWithTheTone() {
        rule.setContent { Phone { AskContent(request, DebtForms.payload(request)!!, true, {}, {}, {}, {}) } }
        fun message(text: String) = rule.onNode(hasSetTextAction() and hasText(text, substring = true)).assertExists()
        message("120.000 đ tiền lẩu tối")
        message("Vietcombank: DEMO0000")
        message("SW12AB34CD")
        rule.onNodeWithText("Vui vui").performClick()
        message("ví mình đang nhớ")
        rule.onNodeWithText("Khác").assertIsDisplayed()
        rule.onNodeWithText("Lưu ảnh QR").assertIsDisplayed().assertIsEnabled()
    }

    @Test fun myCodeOffersToRecordOnlyWithAnAmount() {
        rule.setContent { Phone { MyCodePage(account, MyCode(), false, { events += it }, {}) } }
        rule.onNodeWithText("Quét để chuyển tiền").assertExists()
        rule.onNodeWithText("Đã nhận, ghi vào Ví").assertDoesNotExist()
        rule.onNodeWithText("50k").performScrollTo().performClick()
        rule.onNodeWithText("Đã nhận, ghi vào Ví").assertIsDisplayed().performClick()
        assertEquals(DebtIntent.ReceiveMyCode("Quét tại chỗ"), events.last())
    }

    @Test fun everyLanguageBuildsItsMessages() {
        var language by mutableStateOf(AppLanguage.VI)
        rule.setContent { Phone(language) { AskContent(request, DebtForms.payload(request)!!, true, {}, {}, {}, {}) } }
        for (next in AppLanguage.entries.filter { it != AppLanguage.SYSTEM }) {
            language = next
            rule.waitForIdle()
            rule.onNode(hasSetTextAction() and hasText("SW12AB34CD", substring = true)).assertExists()
        }
    }
}

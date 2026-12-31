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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onNodeWithContentDescription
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

    private fun lastForm() = (events.last { it is DebtIntent.ChangeRequestForm } as DebtIntent.ChangeRequestForm).form

    @Test fun peopleAreAddedAndChangedWithoutMovingTheBill() {
        rule.setContent { Phone { RequestFormPage(DebtForms.newForm, account, null, false, { events += it }, recent = listOf("Duy")) } }
        rule.onNodeWithText("Tổng bill (đ)").performScrollTo().performTextInput("500000")
        rule.onNodeWithText("Thu của những ai?").performScrollTo().performTextInput("Huy, An")
        rule.onNodeWithText("Thêm").performScrollTo().performClick()
        assertEquals(listOf("Huy", "An"), lastForm().people.map { it.name })
        assertEquals("", lastForm().typing)
        rule.onNodeWithText("+ Duy").performScrollTo().performClick()

        // A name left in the field joins the list first. Nothing is created yet.
        rule.onNodeWithText("Thu của những ai?").performScrollTo().performTextInput("Chi")
        rule.onNodeWithText("Tạo 3 mã QR").performClick()
        rule.onNodeWithText("Vừa thêm Chi", substring = true).assertExists()
        assertEquals(listOf("Huy", "An", "Duy", "Chi"), lastForm().people.map { it.name })
        assertFalse(events.any { it == DebtIntent.CreateRequest })

        rule.onNodeWithContentDescription("Tiền của An").performScrollTo().performTextReplacement("50000")
        rule.onNodeWithText("Bớt 50.000 đ so với mức 100.000 đ").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Đã đưa tiền mặt, ghi 50.000 đ vào Ví").performScrollTo().performClick()
        rule.onNodeWithText("350.000 đ").performScrollTo().assertIsDisplayed()
        assertEquals(2, rule.onAllNodesWithText("500.000 đ").fetchSemanticsNodes().size)
        assertEquals(Payer("An", 50_000, inCash = true), lastForm().people[1])
        rule.onNodeWithContentDescription("Thêm 10.000 đ cho Huy").performScrollTo().performClick()
        assertEquals(110_000L, lastForm().people[0].amount)
        rule.onNodeWithText("Tạo 4 mã QR").assertIsDisplayed().performClick()
        assertEquals(DebtIntent.CreateRequest, events.last())
    }

    @Test fun theListAsksAndSendsOddEvidenceToACheck() {
        var asked: String? = null
        var ui by mutableStateOf(DebtUiState(isLoading = false, account = account, unpaid = listOf(request)))
        rule.setContent { Phone { DebtListPage(ui, { events += it }, { asked = it.id }, {}) } }
        rule.onNodeWithText("Chưa gửi", substring = true).assertExists()
        rule.onNodeWithText("0/1 người đã trả", substring = true).assertExists()
        rule.onNodeWithText("Gửi mã").performScrollTo().performClick()
        assertEquals("r", asked)
        rule.onNodeWithContentDescription("Đã nhận tiền của An").performClick()
        assertEquals(DebtIntent.Receive("r"), events.last())

        val at = request.createdAtEpochMillis + 1
        ui = ui.copy(inbox = PaymentInboxState(true, listOf(PaymentNotice("SW12AB34CD", 120_000, at, "a"))))
        rule.onNodeWithText("Đã thấy tiền vào, đúng mã", substring = true).assertExists()
        rule.onNodeWithText("Gửi mã").assertDoesNotExist()
        ui = ui.copy(inbox = PaymentInboxState(true, listOf(PaymentNotice("SW12AB34CD", 20_000, at, "a"))))
        rule.onNodeWithText("Kiểm tra").assertExists()
        rule.onNodeWithContentDescription("Đã nhận tiền của An").assertDoesNotExist()

        ui = ui.copy(tab = DebtTab.PAID, unpaid = emptyList(), paid = listOf(request.copy(paidAtEpochMillis = at)))
        rule.onNodeWithText("Thu lại đợt này").performScrollTo().performClick()
        assertEquals(DebtIntent.Repeat("reason:Lẩu tối"), events.last())
        rule.onNodeWithContentDescription("Bỏ đánh dấu An đã trả").performClick()
        assertEquals(DebtIntent.TakeBack("r"), events.last())
    }

    @Test fun receivingAsksWithAWayToStopAsking() {
        var answer: Boolean? = null
        rule.setContent { Phone { ReceiveDialog(request, true, { answer = it }) {} } }
        rule.onNodeWithText("Đã nhận 120.000 đ từ An?").assertIsDisplayed()
        rule.onNodeWithText("Không hỏi lại lần sau").performClick()
        rule.onNodeWithText("Đã nhận").performClick()
        assertEquals(true, answer)
    }

    @Test fun theMessageNamesTheAccountAndChangesWithTheTone() {
        rule.setContent { Phone { AskContent(request, DebtForms.payload(request)!!, true, {}, {}, {}, {}) } }
        fun message(text: String) = rule.onNode(hasSetTextAction() and hasText(text, substring = true)).assertExists()
        message("120.000 đ tiền lẩu tối")
        // The words are printed on the picture, next to the account that is always there.
        assertEquals(2, rule.onAllNodesWithText("120.000 đ tiền lẩu tối", substring = true).fetchSemanticsNodes().size)
        rule.onNodeWithText("Vietcombank · DEMO0000").assertExists()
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
            rule.onNode(hasSetTextAction() and hasText("120", substring = true)).assertExists()
        }
    }

    @Test fun theMessageNeverHurtsTheCodeInThePicture() {
        val payload = DebtForms.payload(request)!!
        val card = PayCard("120.000 đ", "Lẩu tối · An", payload, "TAI KHOAN MAU", "Vietcombank · DEMO0000", "Nội dung: SW12AB34CD")
        val heights = listOf(null, "An ơi, cho mình xin 120.000 đ tiền lẩu tối nha.", "Dài ".repeat(40)).map { message ->
            val bytes = java.io.ByteArrayOutputStream().also { writeCardPng(card.copy(message = message), it) }.toByteArray()
            val picture = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            val image = com.google.mlkit.vision.common.InputImage.fromBitmap(picture, 0)
            val found = com.google.android.gms.tasks.Tasks.await(com.google.mlkit.vision.barcode.BarcodeScanning.getClient().process(image))
            assertEquals(payload, found.single().rawValue)
            picture.height
        }
        assertTrue(heights[0] < heights[1] && heights[1] < heights[2])
    }

    @Test fun theSetupShowsWhatIsMissing() {
        var state by mutableStateOf(PaymentInboxState(connected = false))
        var allowed by mutableStateOf(false)
        val banks = listOf(com.example.student_wallet.feature.scanner.qr.pay.PayBanks.find("vcb")!!)
        val chosen = mutableListOf<Pair<String, Boolean>>()
        var auto: Boolean? = null
        var listenerSettingsOpened = 0
        var appSettingsOpened = 0
        rule.setContent {
            Phone {
                androidx.compose.foundation.layout.Column {
                    com.example.student_wallet.feature.scanner.notice.NoticeSteps(
                        state, allowed, banks,
                        onAllow = { listenerSettingsOpened++ },
                        onBank = { bank, on -> chosen += bank.app to on },
                        onAuto = { auto = it },
                        onPhone = { appSettingsOpened++ },
                    )
                }
            }
        }
        rule.onNodeWithText("Mở cài đặt").performScrollTo().performClick()
        assertEquals(1, listenerSettingsOpened)
        assertEquals(0, appSettingsOpened)
        assertEquals(null, auto)
        allowed = true
        rule.onNodeWithText("Máy chưa đưa thông báo cho Ví", substring = true).performScrollTo().assertIsDisplayed()
        state = state.copy(connected = true)
        rule.onNodeWithText("Máy chưa đưa thông báo cho Ví", substring = true).assertDoesNotExist()
        rule.onNodeWithText("VCB Digibank").performScrollTo().performClick()
        assertEquals(listOf("com.VCB" to true), chosen)
        rule.onNodeWithText("Tự ghi vào Ví").performScrollTo().performClick()
        assertEquals(true, auto)
    }

    @Test fun deniedPostingShowsSettings() {
        var auto: Boolean? = null
        var listenerSettingsOpened = 0
        var appSettingsOpened = 0
        rule.setContent {
            Phone {
                androidx.compose.foundation.layout.Column {
                    com.example.student_wallet.feature.scanner.notice.NoticeSteps(
                        state = PaymentInboxState(connected = true, autoRecord = false),
                        allowed = true,
                        banks = emptyList(),
                        onAllow = { listenerSettingsOpened++ },
                        onBank = { _, _ -> },
                        onAuto = { auto = it },
                        onPhone = { appSettingsOpened++ },
                        postingAvailable = false,
                        postingBlocked = true,
                    )
                }
            }
        }
        rule.onNodeWithText("Chưa bật tự ghi vì thông báo đang bị tắt", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Mở cài đặt ứng dụng").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, appSettingsOpened)
        assertEquals(0, listenerSettingsOpened)
        assertEquals(null, auto)
    }

    @Test fun revocationKeepsOffAction() {
        var auto: Boolean? = null
        var appSettingsOpened = 0
        rule.setContent {
            Phone {
                androidx.compose.foundation.layout.Column {
                    com.example.student_wallet.feature.scanner.notice.NoticeSteps(
                        state = PaymentInboxState(connected = true, autoRecord = true),
                        allowed = true,
                        banks = emptyList(),
                        onAllow = {},
                        onBank = { _, _ -> },
                        onAuto = { auto = it },
                        onPhone = { appSettingsOpened++ },
                        postingAvailable = false,
                        postingBlocked = false,
                    )
                }
            }
        }
        rule.onNodeWithText("Giao dịch khớp vẫn có thể tự ghi mà không hiện báo", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Tự ghi vào Ví").performScrollTo().performClick()
        assertEquals(false, auto)
        assertEquals(0, appSettingsOpened)
    }
}

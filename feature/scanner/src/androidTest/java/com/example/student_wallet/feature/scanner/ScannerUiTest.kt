package com.example.student_wallet.feature.scanner

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.scanner.common.form.TransactionDraft
import com.example.student_wallet.feature.scanner.common.form.TransactionFormFields
import com.example.student_wallet.feature.scanner.common.ui.PrivateAccount
import com.example.student_wallet.feature.scanner.debt.DebtIntent
import com.example.student_wallet.feature.scanner.debt.RequestForm
import com.example.student_wallet.feature.scanner.debt.RequestFormPage
import com.example.student_wallet.feature.scanner.library.ReceiptItem
import com.example.student_wallet.feature.scanner.library.ReceiptLibraryContent
import com.example.student_wallet.feature.scanner.library.ReceiptLibraryIntent
import com.example.student_wallet.feature.scanner.library.ReceiptLibraryUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScannerUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun changingFieldsBeforeStoreRefreshKeepsEarlierInput() {
        var saved = RequestForm()
        rule.setContent {
            Student_walletTheme {
                RequestFormPage(
                    initialForm = RequestForm(), account = null, error = null, isSaving = false,
                    onIntent = { if (it is DebtIntent.ChangeRequestForm) saved = it.form },
                )
            }
        }
        rule.onNodeWithText("Tên người nợ").performTextReplacement("Gia Huy")
        rule.onNodeWithText("Số tiền (đ)").performTextReplacement("95000")
        rule.onNodeWithText("Nội dung chuyển khoản").performTextReplacement("Chia tiền mua sách")
        rule.runOnIdle { assertEquals(RequestForm("Gia Huy", "95000", "Chia tiền mua sách"), saved) }
    }

    @Test fun revealAndHideAccount() {
        rule.setContent { Student_walletTheme { PrivateAccount("DEMO1234") } }
        rule.onNodeWithText("DEMO1234").assertDoesNotExist()
        rule.onNodeWithContentDescription("Hiện số trong 10 giây").performClick()
        rule.onNodeWithText("DEMO1234").assertExists()
        rule.onNodeWithContentDescription("Ẩn số").performClick()
        rule.onNodeWithText("•••• 1234").assertExists()
    }

    @Test fun editKeepsThePrintedTotalAvailable() {
        var inspections = 0
        rule.setContent {
            var draft by remember { mutableStateOf(TransactionDraft(amountText = "68000")) }
            Student_walletTheme {
                TransactionFormFields(
                    draft, emptyList(), { draft = it }, 0, "Ghi chú",
                    detectedTotal = 68000, inspectLabel = "Soi dòng tổng",
                    onInspectTotal = { inspections++ },
                )
            }
        }
        rule.onNodeWithText("Soi dòng tổng").performClick()
        rule.onNodeWithContentDescription("Sửa số tiền").performClick()
        rule.onNodeWithText("Số tiền ghi sổ").performTextReplacement("70000")
        rule.onNodeWithText("Ảnh gốc", substring = true).performClick()
        assertEquals(2, inspections)
    }

    @Test fun searchAcrossBothLibraryLayouts() {
        val items = List(36) { ReceiptItem("/sample/$it", 1, 1000L) }
        rule.setContent {
            var query by remember { mutableStateOf("") }
            var list by remember { mutableStateOf(false) }
            Student_walletTheme {
                ReceiptLibraryContent(
                    uiState = ReceiptLibraryUiState(
                        isLoading = false, query = query, receipts = if (query == "xyz") emptyList() else items,
                    ),
                    gridState = rememberLazyGridState(), searching = true, listMode = list,
                    shared = { Modifier }, onSwitch = { list = !list }, onReset = { query = "" },
                    onCapture = {}, onIntent = { if (it is ReceiptLibraryIntent.Search) query = it.query },
                )
            }
        }
        rule.onNodeWithContentDescription("Xem dạng danh sách").performClick()
        for (q in listOf("c", "ca", "ca phe", "", "xyz")) {
            rule.onNode(hasSetTextAction()).performTextReplacement(q)
        }
        rule.onNodeWithText("Không tìm thấy ảnh phù hợp").assertExists()
        rule.onNodeWithText("Xem tất cả ảnh").performClick()
        rule.onNodeWithContentDescription("Xem dạng lưới").performClick()
        rule.onNodeWithText("36 ảnh  ·", substring = true).assertExists()
    }
}

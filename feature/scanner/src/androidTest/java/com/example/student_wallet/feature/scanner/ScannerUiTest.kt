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
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScannerUiTest {
    @get:Rule val rule = createComposeRule()

    /** Labels follow the device language, so look them up instead of assuming Vietnamese. */
    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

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
        rule.onNodeWithText(text(R.string.scanner_debt_debtor_name_label)).performTextReplacement("Gia Huy")
        rule.onNodeWithText(text(R.string.scanner_debt_amount_label)).performTextReplacement("95000")
        rule.onNodeWithText(text(R.string.scanner_debt_transfer_content_label)).performTextReplacement("Chia tiền mua sách")
        rule.runOnIdle { assertEquals(RequestForm("Gia Huy", "95000", "Chia tiền mua sách"), saved) }
    }

    @Test fun revealAndHideAccount() {
        rule.setContent { Student_walletTheme { PrivateAccount("DEMO1234") } }
        rule.onNodeWithText("DEMO1234").assertDoesNotExist()
        rule.onNodeWithContentDescription(text(R.string.scanner_cd_show_account)).performClick()
        rule.onNodeWithText("DEMO1234").assertExists()
        rule.onNodeWithContentDescription(text(R.string.scanner_cd_hide_account)).performClick()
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
        rule.onNodeWithContentDescription(text(R.string.scanner_form_cd_edit_amount)).performClick()
        rule.onNodeWithText(text(R.string.scanner_form_amount_label)).performTextReplacement("70000")
        rule.onNodeWithText(text(R.string.scanner_form_original_image_amount).substringBefore(" ·"), substring = true).performClick()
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
        rule.onNodeWithContentDescription(text(R.string.scanner_library_cd_list_view)).performClick()
        for (q in listOf("c", "ca", "ca phe", "", "xyz")) {
            rule.onNode(hasSetTextAction()).performTextReplacement(q)
        }
        rule.onNodeWithText(text(R.string.scanner_library_empty_search)).assertExists()
        rule.onNodeWithText(text(R.string.scanner_library_view_all)).performClick()
        rule.onNodeWithContentDescription(text(R.string.scanner_library_cd_grid_view)).performClick()
        rule.onNodeWithText(text(R.string.scanner_library_multi_hint).format(36), substring = true).assertExists()
    }
}

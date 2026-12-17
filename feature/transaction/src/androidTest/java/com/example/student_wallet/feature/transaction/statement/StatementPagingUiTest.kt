package com.example.student_wallet.feature.transaction.statement

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import org.junit.Rule
import org.junit.Test

class StatementPagingUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pagingAndReviewKeepWholeFileTotals() {
        val data = buildString {
            append("Date,Amount,Note\n")
            repeat(4998) { append("1/1/2026,1000,Mục $it\n") }
            append("1/1/2026,1000,Mục 1\ninvalid,1,Test")
        }
        val file = readStatement(data.byteInputStream())
        val categories = listOf(Category(1, "Lương", "💸", TransactionType.INCOME, 0))
        val map = file.mapping(categories)
        val rows = file.preview(map, categories, emptyList(), java.time.ZoneId.systemDefault())
        val state = mutableStateOf(ImportState(file, categories, map, rows))
        compose.setContent {
            Student_walletTheme {
                ImportContent(state.value, CurrencyOption.VND, {}, {}, {}, {}, toggle = { number ->
                    val selected = state.value.overrides
                    state.value = state.value.copy(overrides = if (number in selected) selected - number else selected + number)
                })
            }
        }
        compose.onNodeWithText("Toàn tệp · 5000 dòng").assertExists()
        compose.onNodeWithText("4.998.000 đ").assertExists()
        compose.onNodeWithText("Trang 1 / 1000").assertExists()
        compose.onNodeWithContentDescription("Trang sau").performClick()
        compose.onNodeWithText("Mục 5").assertExists()
        compose.onNodeWithText("Trang 2 / 1000").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("1001")
        compose.onNodeWithText("Chọn").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("1000")
        compose.onNodeWithText("Chọn").performClick()
        compose.onNodeWithText("Trang 1000 / 1000").assertExists()
        compose.onNodeWithContentDescription("Trang sau").assertIsNotEnabled()
        compose.onNodeWithText("Nghi trùng").performClick()
        compose.onNodeWithText("Dòng 5000").assertExists()
        val keep = compose.onNodeWithText("Vẫn nhập dòng này")
        keep.performScrollTo().performClick()
        compose.onNodeWithText("Xác nhận nhập (4999)").assertExists()
        compose.onNodeWithText("4.999.000 đ").assertExists()
        keep.performScrollTo().performClick()
        compose.onNodeWithText("Lỗi").performClick()
        compose.onNodeWithText("Dòng 5001").assertExists()
        compose.onNodeWithText("Xác nhận nhập (4998)").assertExists()
        compose.onNodeWithText("Tất cả").performClick()
        compose.onNodeWithText("Trang 1 / 1000").assertExists()
    }
}

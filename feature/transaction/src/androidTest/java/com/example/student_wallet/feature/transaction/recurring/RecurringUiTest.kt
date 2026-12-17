package com.example.student_wallet.feature.transaction.recurring

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class RecurringUiTest {
    @get:Rule val compose = createComposeRule()
    private val categories = listOf(
        Category(1, "Nhà ở", "🏠", TransactionType.EXPENSE, 0),
        Category(2, "Tiền lương", "💸", TransactionType.INCOME, 0),
    )

    @Test fun formRequiresValidAmountAndExpenseCategory() {
        var added: MonthlyExpense? = null
        compose.setContent {
            Student_walletTheme {
                RecurringContent(emptyList(), categories, CurrencyOption.VND, ScheduleAction(), {}, { added = it }, {})
            }
        }
        val add = compose.onNodeWithText("Thêm lịch định kỳ")
        add.assertIsNotEnabled()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("Tiền phòng")
        fields[1].performTextInput("999000001")
        compose.onNodeWithText("Danh mục").performScrollTo().performClick()
        compose.onNodeWithText("Tiền lương").assertDoesNotExist()
        compose.onNodeWithText("Nhà ở").performClick()
        add.performScrollTo().assertIsNotEnabled()
        fields[1].performTextReplacement("3500000")
        add.performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(MonthlyExpense("Tiền phòng", 3500000, 1, 1, PaymentMethod.CASH), added) }
    }

    @Test fun pickersShowCurrentSelectionAndKeepItOnDismiss() {
        compose.setContent {
            Student_walletTheme {
                RecurringContent(emptyList(), categories, CurrencyOption.VND, ScheduleAction(), {}, {}, {})
            }
        }
        val payment = compose.onNodeWithText("Thanh toán")
        payment.performScrollTo().performClick()
        compose.onNode(hasText("Tiền mặt") and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("Chuyển khoản").performClick()
        payment.performScrollTo().performClick()
        compose.onNode(hasText("Chuyển khoản") and isSelected()).assertIsDisplayed()
        compose.onNode(hasContentDescription("Đóng") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Chuyển khoản").assertExists()

        val day = compose.onNodeWithText("Ngày hằng tháng")
        day.performScrollTo().performClick()
        compose.onNode(hasText("1") and isSelected()).assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToIndex(30)
        compose.onNodeWithText("31").assertIsDisplayed().performClick()
        day.performScrollTo().performClick()
        compose.onNode(hasText("31") and isSelected()).assertIsDisplayed()
    }

    @Test fun removalRequiresConfirmation() {
        val plan = MonthlyExpense("Tiền phòng", 3500000, 31, 1, PaymentMethod.CASH)
            .start(ZonedDateTime.parse("2028-02-01T12:00:00+07:00"))
        var removed: String? = null
        compose.setContent {
            Student_walletTheme {
                RecurringContent(listOf(plan), categories, CurrencyOption.VND, ScheduleAction(), {}, {}, { removed = it })
            }
        }
        compose.onNodeWithText("Kỳ tiếp theo · 29/02/2028").assertExists()
        val button = compose.onNodeWithContentDescription("Xóa lịch Tiền phòng")
        button.performClick()
        compose.onNodeWithText("Hủy").performClick()
        compose.runOnIdle { assertNull(removed) }
        button.performClick()
        compose.onNode(hasText("Xóa lịch") and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(plan.id, removed) }
    }

    @Test fun missingCategoryIsExplainedAndScheduleCanBeRemoved() {
        val plan = MonthlyExpense("Tiền phòng", 3500000, 31, 1, PaymentMethod.CASH)
            .start(ZonedDateTime.parse("2028-02-01T12:00:00+07:00"))
        var removed: String? = null
        compose.setContent {
            Student_walletTheme {
                RecurringContent(listOf(plan), emptyList(), CurrencyOption.VND, ScheduleAction(), {}, {}, { removed = it })
            }
        }

        compose.onNodeWithText("Thiếu danh mục chi. Hãy xóa lịch và tạo lại.").assertExists()
        compose.onNodeWithText("Kỳ tiếp theo", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Xóa lịch Tiền phòng").performClick()
        compose.onNode(hasText("Xóa lịch") and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(plan.id, removed) }
    }
}

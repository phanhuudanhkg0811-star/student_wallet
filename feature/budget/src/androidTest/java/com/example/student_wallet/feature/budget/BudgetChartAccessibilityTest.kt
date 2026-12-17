package com.example.student_wallet.feature.budget

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test

class BudgetChartAccessibilityTest {
    @get:Rule val compose = createComposeRule()
    private val today = LocalDate.parse("2026-01-07")
    private val period = BudgetPeriod(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-07"))

    @Test fun emptyPeriodHasAccessibleSummaryAndExpandableEmptyAnnouncement() {
        compose.setContent {
            Student_walletTheme {
                Column {
                    SpendingCharts(period, emptyList(), today, CurrencyOption.VND, emptyMap())
                }
            }
        }

        compose.onNode(hasContentDescription("Phân tích chi tiêu. Kỳ 2026-01-01 đến 2026-01-07. Danh mục Tất cả danh mục. Chưa có chi tiêu trong kỳ."))
            .assertExists()
        compose.onNodeWithText("Xem giá trị theo ngày").performClick()
        compose.onNodeWithText("Không có giá trị theo ngày cho kỳ này.").assertExists()
    }

    @Test fun everyDailyValueUpdatesWhenCategoryChanges() {
        val values = listOf(
            Spending(1, 8, "Food", 12_000, LocalDate.parse("2026-01-05")),
            Spending(2, 9, "Transit", 8_000, LocalDate.parse("2026-01-06")),
        )
        compose.setContent {
            Student_walletTheme {
                Column {
                    SpendingCharts(period, values, today, CurrencyOption.VND, emptyMap())
                }
            }
        }

        compose.onNodeWithText("Xem giá trị theo ngày").performClick()
        assertWeekValues(5 to "12.000 đ", 6 to "8.000 đ")

        compose.onNode(hasText("Food:", substring = true)).performClick()
        compose.onNode(hasContentDescription("Phân tích chi tiêu. Kỳ 2026-01-01 đến 2026-01-07. Danh mục Food. Tổng chi 12.000 đ."))
            .assertExists()
        compose.onNodeWithText("Xem giá trị theo ngày").performClick()
        assertWeekValues(5 to "12.000 đ")
        compose.onNode(hasContentDescription("2026-01-06, 0 đ")).assertExists()
    }

    private fun assertWeekValues(vararg nonZeroDays: Pair<Int, String>) {
        val nonZeroByDay = nonZeroDays.toMap()
        val list = compose.onNode(hasScrollToIndexAction())
        for (day in 1..7) {
            val amount = nonZeroByDay[day] ?: "0 đ"
            val date = "2026-01-${day.toString().padStart(2, '0')}"
            list.performScrollToIndex(day - 1)
            compose.onNode(hasContentDescription("$date, $amount")).assertExists()
        }
    }
}

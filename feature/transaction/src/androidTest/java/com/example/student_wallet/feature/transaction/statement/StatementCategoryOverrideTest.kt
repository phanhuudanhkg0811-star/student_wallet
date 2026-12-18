package com.example.student_wallet.feature.transaction.statement

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import androidx.compose.runtime.mutableStateOf
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StatementCategoryOverrideTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun selectorShowsOnlyTypeCompatibleCategoriesAndAccessibleCurrentChoice() {
        val categories = listOf(
            Category(1, "Nhà", "🏠", TransactionType.EXPENSE, 0),
            Category(2, "Ăn uống", "🍜", TransactionType.EXPENSE, 0),
            Category(3, "Lương", "💸", TransactionType.INCOME, 0),
        )
        var selected: Pair<Int, Long>? = null
        val dark = mutableStateOf(false)
        val row = PreviewRow(
            number = 7,
            transaction = Transaction(
                amount = 25_000,
                type = TransactionType.EXPENSE,
                categoryId = 1,
                categoryName = "Nhà",
                categoryEmoji = "🏠",
                note = "Mua đồ",
                paymentMethod = PaymentMethod.BANK_TRANSFER,
                timestampEpochMillis = 1_767_225_600_000,
            ),
        )
        compose.setContent {
            Student_walletTheme(darkTheme = dark.value) {
                StatementRow(
                    row = row,
                    currency = CurrencyOption.VND,
                    zone = ZoneId.of("UTC"),
                    kept = false,
                    enabled = true,
                    categories = categories,
                    toggle = {},
                    chooseCategory = { number, categoryId -> selected = number to categoryId },
                )
            }
        }

        compose.onNodeWithContentDescription("Chọn danh mục cho dòng này. Danh mục hiện tại: Nhà.")
            .assertExists().performClick()
        compose.onNodeWithText("🍜 Ăn uống").assertExists().performClick()

        assertEquals(7 to 2L, selected)
        compose.onNodeWithText("💸 Lương").assertDoesNotExist()

        dark.value = true
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Chọn danh mục cho dòng này. Danh mục hiện tại: Nhà.")
            .assertExists()
    }

    @Test
    fun unavailableCategoryShowsErrorInBothThemes() {
        val dark = mutableStateOf(false)
        compose.setContent {
            Student_walletTheme(darkTheme = dark.value) {
                StatementRow(
                        row = PreviewRow(
                            number = 8,
                            transaction = Transaction(
                                amount = 25_000,
                                type = TransactionType.EXPENSE,
                                categoryId = 1,
                                categoryName = "Nhà",
                                categoryEmoji = "🏠",
                                note = "Mua đồ",
                                paymentMethod = PaymentMethod.BANK_TRANSFER,
                                timestampEpochMillis = 1_767_225_600_000,
                            ),
                            issue = Issue.CATEGORY,
                        ),
                        currency = CurrencyOption.VND,
                        zone = ZoneId.of("UTC"),
                        kept = false,
                        enabled = true,
                        categories = emptyList(),
                        toggle = {},
                        chooseCategory = { _, _ -> },
                )
            }
        }
        compose.onNodeWithText("Hãy chọn danh mục phù hợp.").assertExists()
        dark.value = true
        compose.waitForIdle()
        compose.onNodeWithText("Hãy chọn danh mục phù hợp.").assertExists()
    }
}

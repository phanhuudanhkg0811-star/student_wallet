package com.example.student_wallet.feature.transaction

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import com.example.student_wallet.feature.transaction.entry.TransactionDraft
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import com.example.student_wallet.feature.transaction.search.SearchFilterSheet
import com.example.student_wallet.feature.transaction.ui.TransactionEntrySheet
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TransactionUiTest {
    @get:Rule val compose = createComposeRule()

    private val food = Category(1, "Ăn uống", "🍜", TransactionType.EXPENSE, 0xFF006C51L)

    @Test fun ledgerFiltersRowsAndUpdatesSignedTotals() {
        val lunch = Transaction(1, 35_000, TransactionType.EXPENSE, food.id, food.name, food.emoji,
            "Cơm trưa", PaymentMethod.CASH, System.currentTimeMillis())
        val rows = listOf(lunch, lunch.copy(id = 2, type = TransactionType.INCOME, amount = 90_000,
            categoryName = "Lương", note = "Làm thêm", categoryId = 2))
        var opened: Long? = null
        compose.setContent {
            Student_walletTheme {
                var query by remember { mutableStateOf(LedgerSearch()) }
                TransactionContent(
                    state = TransactionUiState(isLoading = false, transactions = rows, appliedSearch = query,
                        visibleTransactions = query.select(rows, null, ZoneId.systemDefault())),
                    onCreate = {}, onSelect = { opened = it }, query = query, onSearch = { query = it },
                    onFilters = {}, onRetry = {}, onTrends = {},
                )
            }
        }
        compose.onNodeWithText("Khoản chi").performScrollTo().performClick()
        compose.onNodeWithText("Khoản chi").assertIsSelected()
        compose.onNodeWithText("+0 đ").assertExists()
        compose.onNodeWithText("Cơm trưa").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1L, opened) }
    }

    @Test fun categoryAndQuickDateAreAppliedTogether() {
        var applied: LedgerSearch? = null
        val today = LocalDate.now()
        compose.setContent {
            Student_walletTheme(darkTheme = true) {
                SearchFilterSheet(LedgerSearch(), CurrencyOption.VND, 50_000, listOf(food), {}, { applied = it })
            }
        }
        compose.onNodeWithText("Tất cả").performClick()
        compose.onNodeWithText("🍜 Ăn uống").performClick()
        compose.onNodeWithText("Hôm nay").performScrollTo().performClick()
        compose.onNodeWithText("Áp dụng bộ lọc").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(LedgerSearch(categoryId = food.id, from = today, through = today), applied)
        }
    }

    @Test fun keypadEditsTheDraftAndSaveRemainsAccessible() {
        var saved: TransactionDraft? = null
        compose.setContent {
            Student_walletTheme {
                var draft by remember { mutableStateOf(TransactionDraft(timestamp = 0, categoryId = food.id)) }
                TransactionEntrySheet(
                    TransactionUiState(isLoading = false, categories = listOf(food), draft = draft),
                    onChange = { draft = it(draft) },
                    onKey = { draft = draft.copy(expression = FinancialCalculator.append(draft.expression, it)) },
                    onSave = { saved = draft }, onDismiss = {},
                )
            }
        }
        listOf("7", "8", "Xóa ký tự cuối", "00").forEach {
            compose.onNodeWithContentDescription(it).performScrollTo().performClick()
        }
        compose.onNodeWithText("Lưu giao dịch").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("700", saved?.expression) }
    }
}

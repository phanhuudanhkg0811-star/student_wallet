package com.example.student_wallet.feature.transaction

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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
import com.example.student_wallet.feature.transaction.ui.LedgerTotals
import com.example.student_wallet.feature.transaction.ui.TransactionEntrySheet
import com.example.student_wallet.feature.transaction.ui.TransactionDetails
import com.example.student_wallet.feature.transaction.ui.TransactionDateKeys
import com.example.student_wallet.feature.transaction.trends.ExpenseBar
import com.example.student_wallet.feature.transaction.trends.ExpenseChart
import com.example.student_wallet.feature.transaction.trends.MonthlyBreakdown
import com.example.student_wallet.feature.transaction.trends.MonthlyComparison
import com.example.student_wallet.feature.transaction.trends.MonthlySummary
import com.example.student_wallet.feature.transaction.trends.MonthlyTotals
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TransactionUiTest {
    @get:Rule val compose = createComposeRule()

    private val food = Category(1, "Ăn uống", "🍜", TransactionType.EXPENSE, 0xFF006C51L)

    @Test fun summaryHighlightsNetAndOnlyDefinedSavingsRates() {
        val month = YearMonth.of(2026, 12)
        var totals by mutableStateOf(MonthlyTotals(5_100_000, 2_200_000, 15))
        compose.setContent {
            Student_walletTheme {
                MonthlySummary(MonthlyComparison(month, totals, MonthlyTotals()), CurrencyOption.VND)
            }
        }
        compose.onNodeWithText("Thu vượt chi").assertIsDisplayed()
        compose.onNodeWithText("2.900.000 đ").assertIsDisplayed()
        compose.onNodeWithText("56,9%").assertIsDisplayed()
        compose.onNodeWithText("15 giao dịch").assertIsDisplayed()
        compose.runOnIdle { totals = MonthlyTotals(100, 150, 2) }
        compose.onNodeWithText("Chi vượt thu").assertExists()
        compose.onNodeWithText("-50,0%").assertExists()
        compose.runOnIdle { totals = MonthlyTotals(0, 150, 1) }
        compose.onNodeWithText("Chưa có thu nhập").assertExists()
        compose.onNodeWithText("%", substring = true).assertDoesNotExist()
        compose.runOnIdle { totals = MonthlyTotals() }
        compose.onNodeWithText("Tháng này chưa có giao dịch.").assertExists()
    }

    @Test fun changesOnlyShowPercentagesWithANonzeroBaseline() {
        val month = YearMonth.of(2026, 12)
        var previous by mutableStateOf(MonthlyTotals())
        compose.setContent {
            Student_walletTheme {
                MonthlyBreakdown(MonthlyComparison(month, MonthlyTotals(150, 50, 2), previous),
                    CurrencyOption.VND, month)
            }
        }
        compose.onNodeWithText("%", substring = true).assertDoesNotExist()
        compose.onAllNodesWithText("Tháng trước · 0 đ").assertCountEquals(2)
        compose.runOnIdle { previous = MonthlyTotals(100, 100, 2) }
        compose.onNodeWithText("Tăng 50 đ · 50,0%").assertExists()
        compose.onNodeWithText("Giảm 50 đ · 50,0%").assertExists()
    }

    @Test fun pendingUndoBlocksImportUntilResolved() {
        val row = Transaction(1, 5000, TransactionType.EXPENSE, 1, food.name, food.emoji,
            "Cafe", PaymentMethod.CASH, 0)
        var pending by mutableStateOf(listOf(PendingDeletion(row, Long.MAX_VALUE)))
        compose.setContent {
            Student_walletTheme {
                TransactionContent(TransactionUiState(isLoading = false, pendingDeletions = pending),
                    {}, {}, LedgerSearch(), {}, {}, {}, {})
            }
        }
        compose.onNodeWithText("Nhập sao kê").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { pending = emptyList() }
        compose.onNodeWithText("Nhập sao kê").assertIsEnabled()
    }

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
        compose.onNode(hasText("Ăn uống") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Hôm nay").performScrollTo().performClick()
        compose.onNodeWithText("Áp dụng bộ lọc").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(LedgerSearch(categoryId = food.id, from = today, through = today), applied)
        }
    }

    @Test fun largeFontKeepsTotalsOnOneLine() {
        val salary = Transaction(2, 2_500_000, TransactionType.INCOME, 2, "Lương", "💸",
            "Làm thêm", PaymentMethod.CASH, 0L)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                Student_walletTheme {
                    Box(Modifier.width(284.dp)) {
                        LedgerTotals(listOf(salary), CurrencyOption.VND, filtered = false, unavailable = false)
                    }
                }
            }
        }
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("+2.500.000 đ", useUnmergedTree = true)
            .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(1, results.single().lineCount)
    }

    @Test fun largeFontKeepsTheDateIntactAndAllKeysReachable() {
        var dateOpened = false
        val pressed = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                Student_walletTheme {
                    Box(Modifier.width(296.dp)) {
                        TransactionDateKeys("17/12/2026", true, { dateOpened = true }) { pressed.add(it) }
                    }
                }
            }
        }
        val layout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("17/12/2026", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        val text = layout.single()
        assertEquals(1, text.lineCount)
        assertEquals("17/12/2026".length, text.getLineEnd(0, visibleEnd = true))
        // Glyph metrics are fractional, while the placed size is rounded to pixels.
        assertTrue(text.getLineRight(0) <= text.size.width + 1f)
        assertTrue(text.getLineBottom(0) <= text.size.height + 1f)
        compose.onNodeWithText("17/12/2026").performTouchInput { click() }
        listOf("C", "00", ".").forEach { compose.onNodeWithText(it, useUnmergedTree = true).performTouchInput { click() } }
        compose.runOnIdle {
            assertEquals(true, dateOpened)
            assertEquals(listOf("C", "00", "."), pressed)
        }
    }

    @Test fun changingCurrencyDuringCountUpShowsTheNewTotalImmediately() {
        var total by mutableStateOf(100L)
        var currency by mutableStateOf(CurrencyOption.VND)
        compose.setContent {
            Student_walletTheme {
                LedgerTotals(emptyList(), currency, filtered = false, unavailable = false, totals = total to 0L)
            }
        }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { total = 1_000_000L }
        // Lay out the adaptive totals before advancing the animation clock.
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(96)
        compose.onNodeWithText("+1.000.000 đ").assertExists()
        compose.runOnIdle { currency = CurrencyOption.USD }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("+\$1,000,000").assertExists()
        compose.mainClock.autoAdvance = true
    }

    @Test fun selectingAnEmptyMonthKeepsTheBarSelectedAndClearsTheAmount() {
        val month = YearMonth.of(2026, 12)
        val bars = listOf(0L, 900_000L, 200_000L, 0L, 400_000L, 750_000L).mapIndexed { index, amount ->
            ExpenseBar(month.minusMonths(5L - index), amount, selectable = index != 0)
        }
        compose.setContent {
            Student_walletTheme {
                var selected by remember { mutableStateOf(bars.last()) }
                ExpenseChart(
                    bars,
                    MonthlyComparison(selected.month, MonthlyTotals(expense = selected.amount), MonthlyTotals()),
                    CurrencyOption.VND,
                ) { monthPicked -> selected = bars.first { it.month == monthPicked } }
            }
        }
        compose.onNodeWithText("07").assertIsNotEnabled()
        compose.onNodeWithText("08").performTouchInput { click() }
        compose.onNodeWithText("08").assertIsSelected()
        compose.onNodeWithText("900.000 đ").assertIsDisplayed()
        compose.onNodeWithText("10").performTouchInput { click() }
        compose.onNodeWithText("10").assertIsSelected()
        compose.onNodeWithText("0 đ").assertIsDisplayed()
    }

    @Test fun advancedPaymentsSurviveCollapse() {
        var applied: LedgerSearch? = null
        compose.setContent {
            Student_walletTheme {
                SearchFilterSheet(LedgerSearch(), CurrencyOption.VND, 50_000, listOf(food), {}, { applied = it })
            }
        }
        compose.onNodeWithText("Bộ lọc nâng cao").performClick()
        compose.onNodeWithText("MoMo").performScrollTo().performClick()
        compose.onNodeWithText("Bộ lọc nâng cao").performScrollTo().performClick()
        compose.onNodeWithText("Áp dụng bộ lọc").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(setOf(PaymentMethod.MOMO), applied?.payments) }
    }

    @Test fun detailsCreateSimilarCallsOnlyItsActionAndIsDisabledWhileBusy() {
        val row = Transaction(5, 35_000, TransactionType.EXPENSE, food.id, food.name, food.emoji,
            "Cơm trưa", PaymentMethod.CASH, 1000)
        var busy by mutableStateOf(false)
        var similar = 0
        var edits = 0
        var deletes = 0
        compose.setContent {
            Student_walletTheme {
                TransactionDetails(row, CurrencyOption.VND, busy,
                    onEdit = { edits++ }, onDelete = { deletes++ }, onDismiss = {},
                    onCreateSimilar = { similar++ })
            }
        }
        compose.onNodeWithText("Tạo giao dịch tương tự").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, similar)
            assertEquals(0, edits)
            assertEquals(0, deletes)
            busy = true
        }
        compose.onNodeWithText("Tạo giao dịch tương tự").assertIsNotEnabled()
    }

    @Test fun categoryOnlyChangeCanBeResumedOrDiscarded() {
        var closed = false
        compose.setContent {
            Student_walletTheme {
                var draft by remember { mutableStateOf(TransactionDraft(timestamp = 0)) }
                TransactionEntrySheet(
                    TransactionUiState(isLoading = false, categories = listOf(food), draft = draft),
                    onChange = { draft = it(draft) }, onKey = {}, onSave = {}, onDismiss = { closed = true },
                )
            }
        }
        compose.onNodeWithText("Danh mục").performScrollTo().performClick()
        compose.onNodeWithText("Ăn uống").performClick()
        compose.onNodeWithContentDescription("Đóng").performClick()
        compose.onNodeWithText("Tiếp tục sửa").performClick()
        compose.onNodeWithText("Ăn uống").assertExists()
        compose.runOnIdle { assertTrue(!closed) }
        compose.onNodeWithContentDescription("Đóng").performClick()
        compose.onNodeWithText("Bỏ thay đổi").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun amountWarningOnlyAppearsAboveTheLimit() {
        var expression by mutableStateOf("")
        compose.setContent {
            Student_walletTheme {
                TransactionEntrySheet(
                    TransactionUiState(isLoading = false, categories = listOf(food),
                        draft = TransactionDraft(timestamp = 0, categoryId = food.id, expression = expression)),
                    onChange = {}, onKey = {}, onSave = {}, onDismiss = {},
                )
            }
        }
        val warning = compose.onNodeWithText("Số tiền vượt mức tối đa 999.000.000 đồng.")
        val save = compose.onNodeWithText("Lưu giao dịch")
        compose.onNodeWithText("Nhập phép tính", substring = true).assertDoesNotExist()
        warning.assertDoesNotExist()
        for (input in listOf("999000001", "999000000+1")) {
            compose.runOnIdle { expression = input }
            warning.assertIsDisplayed()
            save.assertIsNotEnabled()
            compose.runOnIdle { expression = "999000000" }
            warning.assertDoesNotExist()
            save.assertIsEnabled()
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
            val key = compose.onNodeWithContentDescription(it)
            if (it == "00") key.performScrollTo()
            key.assertIsDisplayed().performClick()
        }
        compose.onNodeWithText("Lưu giao dịch").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("700", saved?.expression) }
    }
}

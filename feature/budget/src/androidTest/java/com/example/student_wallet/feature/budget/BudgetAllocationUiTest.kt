package com.example.student_wallet.feature.budget

import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BudgetAllocationUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun removalRequiresConfirmationAndCancelKeepsLimit() {
        var confirmed = false
        var dismissed = false
        val visible = mutableStateOf(true)
        compose.setContent {
            Student_walletTheme(darkTheme = true) {
                if (visible.value) {
                    BudgetRemovalConfirmation(
                        target = Allocation(categoryId = 1, name = "Ăn uống", limit = 300_000),
                        onConfirm = { confirmed = true },
                        onDismiss = { dismissed = true; visible.value = false },
                    )
                }
            }
        }

        compose.onNodeWithText("Bạn có chắc muốn xóa hạn mức của Ăn uống trong kỳ này không?").assertExists()
        compose.onNodeWithText("Hủy").performClick()

        assertEquals(false, confirmed)
        assertEquals(true, dismissed)
        compose.onNodeWithText("Xóa hạn mức?").assertDoesNotExist()
    }

    @Test
    fun confirmRequestsRemovalOfSelectedLimit() {
        var confirmed = false
        compose.setContent {
            Student_walletTheme {
                BudgetRemovalConfirmation(
                    target = Allocation(categoryId = 2, name = "Di chuyển", limit = 100_000),
                    onConfirm = { confirmed = true },
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("Xóa hạn mức").performClick()

        assertEquals(true, confirmed)
    }

    @Test
    fun editorPrefillsSelectedLimitAndSavesReplacement() {
        val periodKey = "2026-01-01/2026-01-31"
        val selected = mutableStateOf<Long?>(null)
        val value = mutableStateOf("")
        var saved: Triple<Long, String, String>? = null
        val category = Category(1, "Ăn uống", "🍜", TransactionType.EXPENSE, 0)
        val allocation = Allocation(1, "Ăn uống", 300_000)
        compose.setContent {
            Student_walletTheme {
                BudgetLimitEditor(
                    workspace = BudgetWorkspace(
                        period = BudgetPeriod(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-31")),
                        income = 1_000_000,
                        allocations = listOf(allocation),
                    ),
                    available = listOf(category),
                    currency = CurrencyOption.VND,
                    selectedCategory = selected.value,
                    limit = value.value,
                    periodKey = periodKey,
                    editPeriodKey = periodKey,
                    enabled = true,
                    onSelectCategory = { selected.value = it },
                    onLimitChange = { value.value = it },
                    onSave = { id, name, amount, _ -> saved = Triple(id, name, amount) },
                    onEdit = {
                        selected.value = it.categoryId
                        value.value = it.limit.toString()
                    },
                    onRemove = {},
                    spentFor = { 0L },
                    colorFor = { null },
                )
            }
        }

        compose.onNodeWithText("Sửa hạn mức").performClick()
        compose.onNode(hasText("300.000", substring = false)).assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("500000")
        compose.onNodeWithText("Cập nhật hạn mức danh mục").performClick()

        assertEquals(Triple(1L, "Ăn uống", "500000"), saved)
    }

    @Test
    fun undoSnackbarActionRestoresBeforeDeadlineAndExpiresAfterWindow() {
        var restored = false
        val pending = mutableStateOf<com.example.student_wallet.core.domain.repository.BudgetLimit?>(
            com.example.student_wallet.core.domain.repository.BudgetLimit("period", 1, "Ăn uống", 300),
        )
        val window = mutableStateOf(5_000L)
        compose.setContent {
            Student_walletTheme {
                val host = remember { SnackbarHostState() }
                BudgetRemovalUndoSnackbar(
                    pending = pending.value,
                    snackbar = host,
                    onUndo = { restored = true; pending.value = null },
                    undoWindowMillis = window.value,
                )
                SnackbarHost(host)
            }
        }
        compose.onNodeWithText("Hoàn tác").performClick()
        assertEquals(true, restored)

        pending.value = com.example.student_wallet.core.domain.repository.BudgetLimit("period", 2, "Di chuyển", 300)
        window.value = 50L
        compose.waitUntil(2_000) {
            compose.onAllNodesWithText("Hoàn tác").fetchSemanticsNodes().isEmpty()
        }
    }
}

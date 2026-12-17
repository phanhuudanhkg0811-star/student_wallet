package com.example.student_wallet

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.group.ExpenseComposerState
import com.example.student_wallet.feature.group.domain.ExpenseSplitCalculator
import com.example.student_wallet.feature.group.ui.AddGroupExpenseSheet
import org.junit.Rule
import org.junit.Test

class GroupExpenseAccessibilityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun validationStaysPoliteAcrossChangedErrorsAndCorrection() {
        val state = mutableStateOf(
            ExpenseComposerState(
                groupId = 1L,
                payerMemberId = 1L,
                amountInput = "50000",
                splitMode = SplitMode.FIXED,
                participantIds = listOf(1L),
                hasInteracted = true,
                validation = ExpenseSplitCalculator.calculateFixed(50_000L, listOf(1L to 0L)),
            ),
        )
        compose.setContent {
            Student_walletTheme {
                AddGroupExpenseSheet(
                    state = state.value,
                    members = listOf(
                        GroupMember(1L, "Long member alexandria", 0L),
                        GroupMember(2L, "A second member with a very long name", 0L),
                    ),
                    currency = CurrencyOption.VND,
                    onIntent = {},
                )
            }
        }
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.waitUntil(2_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasContentDescription("Còn thiếu 50000 đ", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Còn thiếu 50000 đ", substring = true).assert(polite)
        compose.onNodeWithContentDescription("Tổng số tiền khoản chi")
            .performScrollTo().assertExists()
        compose.onNodeWithContentDescription("Số tiền phải trả của Long member alexandria")
            .performScrollTo().assertExists()
        compose.runOnIdle {
            state.value = state.value.copy(
                splitMode = SplitMode.PERCENTAGE,
                participantIds = listOf(1L, 2L),
                percentageInputs = mapOf(1L to "50", 2L to "50"),
            )
        }
        compose.onNodeWithContentDescription("Phần trăm phải trả của Long member alexandria")
            .performScrollTo().assertExists()
        compose.onNodeWithContentDescription("Phần trăm phải trả của A second member with a very long name")
            .performScrollTo().assertExists()
        compose.runOnIdle {
            state.value = state.value.copy(
                splitMode = SplitMode.FIXED,
                validation = ExpenseSplitCalculator.calculateFixed(50_000L, listOf(1L to 10_000L)),
            )
        }
        compose.waitUntil(2_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasContentDescription("Còn thiếu 40000 đ", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Còn thiếu 40000 đ", substring = true).assert(polite)
        compose.runOnIdle {
            state.value = state.value.copy(title = "Unrelated title edit")
        }
        compose.onNodeWithContentDescription("Còn thiếu 40000 đ", substring = true).assert(polite)
        compose.runOnIdle {
            state.value = state.value.copy(
                title = "",
                validation = ExpenseSplitCalculator.calculateFixed(50_000L, listOf(1L to 50_000L)),
            )
        }
        compose.waitUntil(2_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasContentDescription("Nhập tiêu đề để lưu", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Khớp 0\u00A0đ · Nhập tiêu đề để lưu").assert(polite)
        compose.runOnIdle {
            state.value = state.value.copy(title = "Unrelated title edit")
        }
        compose.waitUntil(2_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasContentDescription("Sẵn sàng lưu", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Khớp 0\u00A0đ · Sẵn sàng lưu").assert(polite)
    }
}

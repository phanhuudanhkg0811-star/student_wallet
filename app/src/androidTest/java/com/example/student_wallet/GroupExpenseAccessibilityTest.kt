package com.example.student_wallet

import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.ExpenseSplitShare
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.GroupMembership
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberBalanceSummary
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.rememberReducedMotionEnabled
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.group.ExpenseComposerState
import com.example.student_wallet.feature.group.GroupDetailTab
import com.example.student_wallet.feature.group.GroupFormState
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupUiState
import com.example.student_wallet.feature.group.RemoveMemberConfirmState
import com.example.student_wallet.feature.group.domain.ExpenseSplitCalculator
import com.example.student_wallet.feature.group.ui.AddGroupExpenseSheet
import com.example.student_wallet.feature.group.ui.GroupDetailScreen
import com.example.student_wallet.feature.group.ui.GroupFormSheet
import com.example.student_wallet.feature.group.ui.GroupTimelineSection
import com.example.student_wallet.feature.group.ui.RemoveMemberDialog
import com.example.student_wallet.feature.group.ui.components.DebtFlowConnector
import com.example.student_wallet.feature.group.ui.components.GroupSettlementDial
import com.example.student_wallet.feature.group.ui.components.MemberAvatarStack
import org.junit.Assert.assertTrue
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
                    members = accessibilityWorstCaseMembers().take(2),
                    currency = CurrencyOption.VND,
                    onIntent = {},
                )
            }
        }
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.waitUntil(2_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasContentDescription("Còn thiếu 50.000\u00A0đ", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Còn thiếu 50.000\u00A0đ", substring = true).assert(polite)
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
                androidx.compose.ui.test.hasContentDescription("Còn thiếu 40.000\u00A0đ", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Còn thiếu 40.000\u00A0đ", substring = true).assert(polite)
        compose.runOnIdle {
            state.value = state.value.copy(title = "Unrelated title edit")
        }
        compose.onNodeWithContentDescription("Còn thiếu 40.000\u00A0đ", substring = true).assert(polite)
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
        compose.onNodeWithContentDescription("Đã khớp đủ · Nhập tiêu đề để lưu").assert(polite)
        compose.runOnIdle {
            state.value = state.value.copy(title = "Unrelated title edit")
        }
        compose.waitUntil(2_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasContentDescription("Sẵn sàng lưu", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Đã khớp đủ · Sẵn sàng lưu").assert(polite)
        compose.onNodeWithText("Lưu khoản chi").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun groupSummariesExposeMergedAccessibilityDescriptions() {
        compose.setContent {
            Student_walletTheme {
                androidx.compose.foundation.layout.Column {
                    MemberAvatarStack(
                        members = accessibilityWorstCaseMembers().take(3),
                    )
                    GroupSettlementDial(progress = 0.72f, displayPercent = 72)
                    DebtFlowConnector(
                        fromMember = accessibilityWorstCaseMembers()[0],
                        toMember = accessibilityWorstCaseMembers()[1],
                        amount = 100_000L,
                        currency = CurrencyOption.VND,
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("3 thành viên").assertExists()
        compose.onNodeWithContentDescription("72% đã tất toán").assertExists()
        compose.onNodeWithContentDescription("Long member alexandria chuyển cho A second member", substring = true).assertExists()
    }

    @Test
    fun groupFormExposesVietnameseSwatchNamesAndSelectedState() {
        compose.setContent {
            Student_walletTheme {
                GroupFormSheet(
                    formState = GroupFormState(),
                    onIntent = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Màu xanh lá")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        compose.onNodeWithContentDescription("Màu xanh dương").assertExists()
        compose.onNodeWithContentDescription("Màu hổ phách").assertExists()
    }

    @Test
    fun expenseComposerUsesSelectedCurrencyForGroupedMaximumAndBalancedZero() {
        val amount = 999_000_000L
        compose.setContent {
            Student_walletTheme {
                AddGroupExpenseSheet(
                    state = ExpenseComposerState(
                        groupId = 1L,
                        payerMemberId = 1L,
                        amountInput = amount.toString(),
                        splitMode = SplitMode.EQUAL,
                        participantIds = listOf(1L, 2L),
                        hasInteracted = true,
                        validation = ExpenseSplitCalculator.calculateEqual(
                            totalAmount = amount,
                            payerMemberId = 1L,
                            participantIds = listOf(1L, 2L),
                        ),
                    ),
                    members = accessibilityWorstCaseMembers().take(2),
                    currency = CurrencyOption.USD,
                    onIntent = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Tổng số tiền khoản chi")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$999,000,000"))
        compose.waitUntil(2_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasContentDescription("Đã khớp đủ · Nhập tiêu đề để lưu", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Đã khớp đủ · Nhập tiêu đề để lưu").assertExists()
    }

    @Test
    fun memberRemovalDialogNamesMemberAndKeepsConfirmationActionReachable() {
        compose.setContent {
            Student_walletTheme {
                RemoveMemberDialog(
                    state = RemoveMemberConfirmState(
                        groupId = 1L,
                        memberId = 2L,
                        displayName = "A second member with a very long name",
                    ),
                    onIntent = {},
                )
            }
        }

        compose.onNodeWithText("Gỡ thành viên khỏi nhóm?").assertExists()
        compose.onNodeWithText("A second member with a very long name", substring = true).assertExists()
        compose.onNodeWithText("Gỡ thành viên").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Hủy").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun expenseComposerUsesSelectedCurrencyForRemainderLabel() {
        val amount = 100_001L
        compose.setContent {
            Student_walletTheme {
                AddGroupExpenseSheet(
                    state = ExpenseComposerState(
                        groupId = 1L,
                        payerMemberId = 1L,
                        amountInput = amount.toString(),
                        splitMode = SplitMode.EQUAL,
                        participantIds = listOf(1L, 2L),
                        hasInteracted = true,
                        validation = ExpenseSplitCalculator.calculateEqual(
                            totalAmount = amount,
                            payerMemberId = 1L,
                            participantIds = listOf(1L, 2L),
                        ),
                    ),
                    members = accessibilityWorstCaseMembers().take(2),
                    currency = CurrencyOption.USD,
                    onIntent = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Tổng số tiền khoản chi")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$100,001"))
        compose.onNodeWithText("+$1 tiền lẻ", substring = true)
            .performScrollTo()
            .assertExists()
        compose.waitUntil(2_000) {
            compose.onAllNodes(
                hasContentDescription("Đã khớp đủ · Nhập tiêu đề để lưu", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun timelineChipsStayBoundedAndContinueHorizontally() {
        compose.setContent {
            Student_walletTheme {
                GroupTimelineSection(
                    uiState = detailFixture(
                        selectedTab = GroupDetailTab.TIMELINE,
                        members = accessibilityWorstCaseMembers(),
                    ),
                    onIntent = {},
                )
            }
        }

        compose.onNodeWithText("Tất cả · 0")
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Thành viên 15 có tên rất dài")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun recentExpenseIsClickableAndOpensExpenseDetail() {
        val intents = mutableListOf<GroupIntent>()
        compose.setContent {
            Student_walletTheme {
                GroupDetailScreen(
                    uiState = detailFixture(expenses = listOf(recentExpense())),
                    onIntent = { intents += it },
                )
            }
        }

        compose.onNode(hasScrollAction())
            .performScrollToNode(hasText("Cà phê sáng"))
        compose.onNodeWithText("Cà phê sáng")
            .assert(hasClickAction())
            .performClick()
        compose.runOnIdle {
            assertTrue(GroupIntent.OpenExpenseDetail(10L) in intents)
        }
    }

    @Test
    fun memberRemoveActionNamesMemberAndHas48dpTarget() {
        val intents = mutableListOf<GroupIntent>()
        compose.setContent {
            Student_walletTheme {
                GroupDetailScreen(
                    uiState = detailFixture(selectedTab = GroupDetailTab.MEMBERS),
                    onIntent = { intents += it },
                )
            }
        }

        compose.onNode(hasScrollAction())
            .performScrollToNode(
                hasContentDescription("Gỡ A second member with a very long name khỏi nhóm"),
            )
        compose.onNodeWithContentDescription("Gỡ A second member with a very long name khỏi nhóm")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle {
            assertTrue(GroupIntent.RequestRemoveMember(2L) in intents)
        }
    }

    @Test
    fun reducedMotionObserverTracksSystemAnimatorScaleWithoutRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val resolver = instrumentation.targetContext.contentResolver
        val originalScale = Settings.Global.getFloat(
            resolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        fun setScale(value: String) {
            val descriptor = instrumentation.uiAutomation.executeShellCommand(
                "settings put global animator_duration_scale $value",
            )
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        }
        try {
            setScale("1")
            compose.setContent {
                Student_walletTheme {
                    val reducedMotion = rememberReducedMotionEnabled()
                    AnimatedEntrance(reducedMotion = reducedMotion) {
                        Text(if (reducedMotion) "Giảm chuyển động" else "Đủ chuyển động")
                    }
                }
            }
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Đủ chuyển động")).fetchSemanticsNodes().isNotEmpty()
            }
            setScale("0")
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Giảm chuyển động")).fetchSemanticsNodes().isNotEmpty()
            }
            setScale("1")
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Đủ chuyển động")).fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            setScale(if (originalScale == 0f) "0" else originalScale.toString())
        }
    }

}

private fun detailFixture(
    selectedTab: GroupDetailTab = GroupDetailTab.OVERVIEW,
    members: List<GroupMember> = accessibilityWorstCaseMembers().take(2),
    expenses: List<GroupExpense> = emptyList(),
): GroupUiState {
    val memberships = members.mapIndexed { index, member ->
        GroupMembership(
            groupId = 1L,
            member = member,
            role = if (index == 0) GroupMemberRole.ADMIN else GroupMemberRole.MEMBER,
            status = GroupMemberStatus.ACTIVE,
            joinedAtMillis = 0L,
        )
    }
    return GroupUiState(
        isLoading = false,
        selectedGroupId = 1L,
        selectedTab = selectedTab,
        selectedGroup = ExpenseGroup(
            id = 1L,
            name = "Nhóm thử thách",
            groupType = GroupType.ROOMMATE,
            members = memberships,
        ),
        activeExpenses = expenses,
        allExpenses = expenses,
        memberBalances = members.map { member ->
            MemberBalanceSummary(
                member = member,
                totalPaid = 0L,
                totalOwed = 0L,
                settlementsPaid = 0L,
                settlementsReceived = 0L,
                netBalance = 0L,
            )
        },
        settlementCompletionRatio = 1f,
    )
}

private fun recentExpense(): GroupExpense = GroupExpense(
    id = 10L,
    groupId = 1L,
    title = "Cà phê sáng",
    payerMemberId = 1L,
    totalAmount = 55_000L,
    splitMode = SplitMode.EQUAL,
    expenseAtMillis = 1L,
    createdAtMillis = 1L,
    shares = listOf(
        ExpenseSplitShare(memberId = 1L, shareAmount = 27_500L),
        ExpenseSplitShare(memberId = 2L, shareAmount = 27_500L),
    ),
)

private fun accessibilityWorstCaseMembers(): List<GroupMember> =
    (0 until 15).map { index ->
        GroupMember(
            id = index.toLong() + 1L,
            displayName = when (index) {
                0 -> "Long member alexandria"
                1 -> "A second member with a very long name"
                2 -> "Linh"
                else -> "Thành viên ${index + 1} có tên rất dài"
            },
            avatarColorHex = 0xFF0A6847L,
            isCurrentUser = index == 0,
        )
    }

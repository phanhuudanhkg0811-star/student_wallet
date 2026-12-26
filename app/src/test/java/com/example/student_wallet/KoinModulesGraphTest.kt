package com.example.student_wallet

import com.example.student_wallet.core.data.local.dao.CategoryDao
import com.example.student_wallet.core.data.local.dao.GroupDao
import com.example.student_wallet.core.data.local.dao.TransactionDao
import com.example.student_wallet.core.di.coreModule
import com.example.student_wallet.core.domain.budget.RecurringCommitmentObserver
import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportExporter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.DebtSettlementDraft
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.GroupDeleteResult
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupExpenseDraft
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberDraft
import com.example.student_wallet.core.domain.model.MemberRemovalResult
import com.example.student_wallet.core.domain.model.SafeRevertResult
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetMove
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.CategoryRepository
import com.example.student_wallet.core.domain.repository.GroupRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import com.example.student_wallet.feature.assistant.di.assistantModule
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.budget.BudgetViewModel
import com.example.student_wallet.feature.budget.budgetModule
import com.example.student_wallet.feature.group.GroupViewModel
import com.example.student_wallet.feature.group.di.groupModule
import com.example.student_wallet.feature.scanner.di.scannerModule
import com.example.student_wallet.feature.security.audit.AuditJournalViewModel
import com.example.student_wallet.feature.security.crypto.PinHasher
import com.example.student_wallet.feature.security.di.securityModule
import com.example.student_wallet.feature.security.ui.CategoryColorsViewModel
import com.example.student_wallet.feature.security.widget.QuickAddWidgetViewModel
import com.example.student_wallet.feature.transaction.di.transactionModule
import com.example.student_wallet.feature.transaction.trends.MonthlyTrendsViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.error.InstanceCreationException
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.io.OutputStream
import java.time.YearMonth

/** Resolve the graph on the JVM without starting the Android bank notification collector. */
class KoinModulesGraphTest {

    @Test
    fun `all 7 application Koin modules load together without duplicate definitions`() {
        val koinApp = koinApplication(createEagerInstances = false) {
            allowOverride(false)
            modules(
                coreModule,
                securityModule,
                scannerModule,
                transactionModule,
                budgetModule,
                groupModule,
                assistantModule,
            )
        }
        try {
            assertNotNull(koinApp.koin)
        } finally {
            koinApp.close()
        }
    }

    @Test
    fun `key pure-Kotlin ViewModels and singletons resolve with fake Android leaf overrides`() {
        val fakeOverrides = module {
            single<TransactionRepository> { FakeTransactionRepository() }
            single<CategoryRepository> { FakeCategoryRepository() }
            single<SettingsRepository> { FakeSettingsRepository() }
            single<BudgetRepository> { FakeBudgetRepository() }
            single<SavingGoalRepository> { FakeSavingGoalRepository() }
            single<RecurringCommitmentObserver> { RecurringCommitmentObserver.Empty }
            single<GroupRepository> { FakeGroupRepository() }
            single<ReportExporter> { FakeReportExporter() }
        }
        val koinApp = koinApplication(createEagerInstances = false) {
            allowOverride(true)
            modules(
                coreModule,
                securityModule,
                scannerModule,
                transactionModule,
                budgetModule,
                groupModule,
                assistantModule,
                fakeOverrides,
            )
        }
        try {
            assertNotNull(koinApp.koin.get<BudgetViewModel>())
            assertNotNull(koinApp.koin.get<MonthlyTrendsViewModel>())
            assertNotNull(koinApp.koin.get<AuditJournalViewModel>())
            assertNotNull(koinApp.koin.get<QuickAddWidgetViewModel>())
            assertNotNull(koinApp.koin.get<CategoryColorsViewModel>())
            assertNotNull(koinApp.koin.get<PinHasher>())
            assertNotNull(koinApp.koin.get<AnswerEngine>())
            assertNull(koinApp.koin.getOrNull<TransactionDao>())
            assertNull(koinApp.koin.getOrNull<CategoryDao>())
            assertNull(koinApp.koin.getOrNull<GroupDao>())
            // GroupViewModel launches on viewModelScope (Dispatchers.Main) in init, and :app test
            // dependencies do not include kotlinx-coroutines-test; verify Koin resolves all its
            // dependencies and enters GroupViewModel.<init> rather than failing DI resolution.
            val groupError = runCatching { koinApp.koin.get<GroupViewModel>() }.exceptionOrNull()
            if (groupError != null) {
                assertTrue(
                    "Unexpected DI failure resolving GroupViewModel: $groupError",
                    groupError is InstanceCreationException &&
                        groupError.cause?.message?.contains("Main dispatcher") == true,
                )
            }
        } finally {
            koinApp.close()
        }
    }

    private class FakeTransactionRepository : TransactionRepository {
        override fun observeTransactions(): Flow<List<Transaction>> = MutableStateFlow(emptyList())
        override fun observeCategories(): Flow<List<Category>> = MutableStateFlow(emptyList())
        override suspend fun addTransaction(transaction: Transaction): Long = 1L
    }

    private class FakeCategoryRepository : CategoryRepository {
        override fun observeCategories(): Flow<List<Category>> = MutableStateFlow(emptyList())
        override suspend fun createCategory(
            name: String,
            emoji: String,
            type: TransactionType,
            colorHex: Long,
        ): Result<Long> = Result.success(1L)
        override suspend fun updateCategoryColor(categoryId: Long, colorHex: Long): Boolean = true
    }

    private class FakeSettingsRepository : SettingsRepository {
        override fun observeSettings(): Flow<UserSettings> = MutableStateFlow(UserSettings())
        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
        override suspend fun setCurrency(currency: CurrencyOption) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
    }

    private class FakeBudgetRepository : BudgetRepository {
        override fun observePlans(): Flow<List<BudgetPlan>> = MutableStateFlow(emptyList())
        override fun observeBudgets(): Flow<List<BudgetLimit>> = MutableStateFlow(emptyList())
        override fun observeMoves(): Flow<List<BudgetMove>> = MutableStateFlow(emptyList())
        override fun observeMonthlyTotalLimit(yearMonth: YearMonth): Flow<Long?> = MutableStateFlow(null)
        override suspend fun savePlan(plan: BudgetPlan) = Unit
        override suspend fun setLimit(limit: BudgetLimit) = Unit
        override suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit? = null
        override suspend fun toggleAlerts(periodKey: String, categoryId: Long) = Unit
        override suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long) = Unit
        override suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int) = Unit
    }

    private class FakeSavingGoalRepository : SavingGoalRepository {
        override fun observeGoals(): Flow<List<WalletSavingGoal>> = MutableStateFlow(emptyList())
        override fun observeTotalSavedAmount(): Flow<Long> = MutableStateFlow(0L)
        override suspend fun createGoal(name: String, target: Long, daily: Long) = Unit
        override suspend fun updateGoal(id: Long, name: String, target: Long, daily: Long) = Unit
        override suspend fun contribute(id: Long, amount: Long, note: String) = Unit
    }

    private class FakeGroupRepository : GroupRepository {
        override fun observeGroups(): Flow<List<ExpenseGroup>> = MutableStateFlow(emptyList())
        override fun observeGroupDetail(groupId: Long): Flow<GroupDetailSnapshot?> = MutableStateFlow(null)
        override fun observeGroupHubSnapshots(): Flow<List<GroupDetailSnapshot>> = MutableStateFlow(emptyList())
        override fun observeAllMembers(): Flow<List<GroupMember>> = MutableStateFlow(emptyList())
        override suspend fun createGroup(
            name: String,
            groupType: GroupType,
            description: String,
            defaultSplitMode: SplitMode,
            members: List<MemberDraft>,
        ): Result<Long> = Result.success(1L)
        override suspend fun updateGroup(
            groupId: Long,
            name: String,
            groupType: GroupType,
            description: String,
            defaultSplitMode: SplitMode,
        ): Result<Unit> = Result.success(Unit)
        override suspend fun addMemberToGroup(groupId: Long, member: MemberDraft): Result<Long> = Result.success(1L)
        override suspend fun removeMemberFromGroup(groupId: Long, memberId: Long): MemberRemovalResult =
            error("Unused in DI graph test")
        override suspend fun setGroupArchived(groupId: Long, archived: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun deleteGroupIfSettled(groupId: Long): GroupDeleteResult =
            error("Unused in DI graph test")
        override suspend fun recordExpense(draft: GroupExpenseDraft): Result<Long> = Result.success(1L)
        override suspend fun recordSettlement(draft: DebtSettlementDraft): Result<Long> = Result.success(1L)
        override suspend fun safeRevertExpense(expenseId: Long): SafeRevertResult =
            error("Unused in DI graph test")
        override suspend fun safeRevertSettlement(settlementId: Long): SafeRevertResult =
            error("Unused in DI graph test")
    }

    private class FakeReportExporter : ReportExporter {
        override suspend fun exportToStream(document: ReportDocument, format: ExportFormat, outputStream: OutputStream) = Unit
        override suspend fun exportToCacheFile(document: ReportDocument, format: ExportFormat, fileNamePrefix: String): File =
            error("Unused in DI graph test")
    }
}

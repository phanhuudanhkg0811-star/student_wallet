package com.example.student_wallet.core.data.repository

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.MIGRATION_2_3
import com.example.student_wallet.core.data.local.MIGRATION_3_4
import com.example.student_wallet.core.data.local.MIGRATION_4_5
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.domain.model.ExpenseSplitShare
import com.example.student_wallet.core.domain.model.ExpenseLineItem
import com.example.student_wallet.core.domain.model.DebtSettlementDraft
import com.example.student_wallet.core.domain.model.GroupDeleteResult
import com.example.student_wallet.core.domain.model.GroupExpenseDraft
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberDraft
import com.example.student_wallet.core.domain.model.SafeRevertResult
import com.example.student_wallet.core.domain.model.SplitMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies Room migration (`AutoMigration(1, 2)` + [MIGRATION_2_3] + [MIGRATION_3_4]) preserves existing personal ledger tables
 * while adding isolated Room N-N Group Expense Sharing tables and supporting Safe Revert operations.
 */
@RunWith(AndroidJUnit4::class)
class GroupDatabaseMigrationTest {

    private lateinit var databaseName: String
    private var migratedDb: AppDatabase? = null

    @Before
    fun setUp() {
        databaseName = "group-migration-test-${System.nanoTime()}.db"
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(databaseName)
    }

    @After
    fun tearDown() {
        migratedDb?.close()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(databaseName)
    }

    @Test
    fun migration_1_to_3_preservesPersonalDataAndSupportsNnGroupAndSafeRevert() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()

        // 1. Seed a genuine v1 SQLite database containing personal ledger tables & rows.
        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(databaseName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `categories` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `name` TEXT NOT NULL,
                                    `emoji` TEXT NOT NULL,
                                    `type` TEXT NOT NULL,
                                    `colorHex` INTEGER NOT NULL
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `transactions` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `amount` INTEGER NOT NULL,
                                    `type` TEXT NOT NULL,
                                    `categoryId` INTEGER NOT NULL,
                                    `categoryName` TEXT NOT NULL,
                                    `categoryEmoji` TEXT NOT NULL,
                                    `note` TEXT NOT NULL,
                                    `paymentMethod` TEXT NOT NULL,
                                    `timestampEpochMillis` INTEGER NOT NULL,
                                    `receiptImagePath` TEXT,
                                    `isDeleted` INTEGER NOT NULL
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                "INSERT INTO `categories` (`name`, `emoji`, `type`, `colorHex`) VALUES ('Ăn uống', 'U', 'EXPENSE', 4278217809)",
                            )
                            db.execSQL(
                                """
                                INSERT INTO `transactions`
                                (`amount`, `type`, `categoryId`, `categoryName`, `categoryEmoji`, `note`, `paymentMethod`, `timestampEpochMillis`, `receiptImagePath`, `isDeleted`)
                                VALUES (45000, 'EXPENSE', 1, 'Ăn uống', 'U', 'Cơm trưa', 'CASH', 1765000000000, NULL, 0)
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        v1Helper.writableDatabase.close()

        // 2. Open through Room AppDatabase v5 with AutoMigration(1, 2) + MIGRATION_2_3 + MIGRATION_3_4 + MIGRATION_4_5 applied.
        val db = Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, com.example.student_wallet.core.data.local.MIGRATION_5_6, com.example.student_wallet.core.data.local.MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()
        migratedDb = db

        val preservedTx = db.transactionDao().observeAll().first()
        assertEquals(1, preservedTx.size)
        assertEquals("Cơm trưa", preservedTx.first().note)
        assertEquals(45_000L, preservedTx.first().amount)

        // 3. Exercise N-N member reuse + expense + atomic Safe Revert + Delete Guard.
        val repo = OfflineGroupRepository(database = db, groupDao = db.groupDao())
        val group1Id = repo.createGroup(
            name = "Phòng trọ KTX",
            groupType = GroupType.ROOMMATE,
            description = "Phòng 402",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(
                MemberDraft.New(displayName = "Thái", avatarColorHex = 0xFF0A6847L, isCurrentUser = true),
                MemberDraft.New(displayName = "Minh", avatarColorHex = 0xFF285F75L),
            ),
        ).getOrThrow()

        val allMembers = repo.observeAllMembers().first()
        assertEquals(2, allMembers.size)
        val thaiId = allMembers.first { it.displayName == "Thái" }.id
        val minhId = allMembers.first { it.displayName == "Minh" }.id

        // Reuse the same MemberEntity records into a second group (N-N relationship).
        val group2Id = repo.createGroup(
            name = "Đà Lạt cuối tuần",
            groupType = GroupType.TRAVEL,
            description = "",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(
                MemberDraft.Existing(thaiId),
                MemberDraft.Existing(minhId),
            ),
        ).getOrThrow()

        assertEquals(2, repo.observeAllMembers().first().size)
        assertEquals(2, repo.observeGroups().first().size)

        // Record expense -> group cannot be deleted yet -> Safe Revert -> group becomes 0 VND & deletable.
        val expenseId = repo.recordExpense(
            GroupExpenseDraft(
                groupId = group1Id,
                title = "Tiền nước",
                payerMemberId = thaiId,
                totalAmount = 100_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(
                    ExpenseSplitShare(memberId = thaiId, shareAmount = 50_000L),
                    ExpenseSplitShare(memberId = minhId, shareAmount = 50_000L),
                ),
            ),
        ).getOrThrow()

        val blockedDelete = repo.deleteGroupIfSettled(group1Id)
        assertTrue(blockedDelete is GroupDeleteResult.BlockedUnsettledDebt)

        val revertResult = repo.safeRevertExpense(expenseId)
        assertTrue(revertResult is SafeRevertResult.Reverted)

        val detailAfterRevert = repo.observeGroupDetail(group1Id).first()!!
        assertTrue(detailAfterRevert.expenses.first { it.id == expenseId }.isReverted)

        val deleteResult = repo.deleteGroupIfSettled(group1Id)
        assertEquals(GroupDeleteResult.Deleted, deleteResult)
        assertEquals(1, repo.observeGroups().first().size)
        assertEquals(group2Id, repo.observeGroups().first().first().id)
    }

    @Test
    fun financialWritesRequireTargetGroupMembershipAndAllowFormerMemberSettlement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        migratedDb = db
        val repo = OfflineGroupRepository(database = db, groupDao = db.groupDao())

        val groupId = repo.createGroup(
            name = "Nhóm mục tiêu",
            groupType = GroupType.ROOMMATE,
            description = "",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(
                MemberDraft.New("An", 0xFF0A6847L, isCurrentUser = true),
                MemberDraft.New("Bình", 0xFF285F75L),
            ),
        ).getOrThrow()
        val otherGroupId = repo.createGroup(
            name = "Nhóm khác",
            groupType = GroupType.CUSTOM,
            description = "",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(MemberDraft.New("Chi", 0xFF8B5E3CL)),
        ).getOrThrow()
        val members = repo.observeGroupDetail(groupId).first()!!.group.members.map { it.member }
        val payerId = members[0].id
        val formerCandidateId = members[1].id
        val otherMemberId = repo.observeGroupDetail(otherGroupId).first()!!.group.members.single().member.id

        val originalExpense = repo.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Chi phí ban đầu",
                payerMemberId = payerId,
                totalAmount = 1_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(formerCandidateId, 500L)),
            ),
        ).getOrThrow()
        repo.recordSettlement(
            DebtSettlementDraft(groupId, formerCandidateId, payerId, 500L),
        ).getOrThrow()
        assertTrue(repo.removeMemberFromGroup(groupId, formerCandidateId) is com.example.student_wallet.core.domain.model.MemberRemovalResult.MarkedFormer)
        val baseline = repo.observeGroupDetail(groupId).first()!!

        val invalidExpenses = listOf(
            GroupExpenseDraft(groupId, "Người trả sai nhóm", otherMemberId, 100L, SplitMode.EQUAL, shares = listOf(ExpenseSplitShare(payerId, 100L))),
            GroupExpenseDraft(groupId, "Người chia sai nhóm", payerId, 100L, SplitMode.EQUAL, shares = listOf(ExpenseSplitShare(otherMemberId, 100L))),
            GroupExpenseDraft(groupId, "Người giao món sai nhóm", payerId, 100L, SplitMode.BY_ITEM,
                shares = listOf(ExpenseSplitShare(payerId, 100L)),
                items = listOf(ExpenseLineItem(itemName = "Món", itemAmount = 100L, assignedMemberIds = listOf(otherMemberId)))),
            GroupExpenseDraft(groupId, "Thành viên cũ không được chi", payerId, 100L, SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(formerCandidateId, 100L))),
        )
        invalidExpenses.forEach { draft ->
            assertTrue("${draft.title} should be rejected", repo.recordExpense(draft).isFailure)
            val after = repo.observeGroupDetail(groupId).first()!!
            assertEquals(baseline.expenses.size, after.expenses.size)
            assertEquals(baseline.activityEvents.size, after.activityEvents.size)
        }

        assertTrue(repo.recordSettlement(DebtSettlementDraft(groupId, otherMemberId, payerId, 100L)).isFailure)
        assertTrue(repo.recordSettlement(DebtSettlementDraft(groupId, payerId, otherMemberId, 100L)).isFailure)
        var afterInvalidSettlements = repo.observeGroupDetail(groupId).first()!!
        assertEquals(baseline.settlements.size, afterInvalidSettlements.settlements.size)
        assertEquals(baseline.activityEvents.size, afterInvalidSettlements.activityEvents.size)

        repo.recordSettlement(DebtSettlementDraft(groupId, formerCandidateId, payerId, 100L)).getOrThrow()
        afterInvalidSettlements = repo.observeGroupDetail(groupId).first()!!
        assertEquals(baseline.settlements.size + 1, afterInvalidSettlements.settlements.size)
        assertEquals(baseline.activityEvents.size + 1, afterInvalidSettlements.activityEvents.size)
        assertTrue(afterInvalidSettlements.expenses.any { it.id == originalExpense })
    }

    @Test
    fun recordSettlement_withSyncToPersonalLedger_insertsLinkedTxAndCascadesRevert() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        migratedDb = db
        val catId = db.categoryDao().insert(
            CategoryEntity(name = "Ăn uống", emoji = "🍜", type = "EXPENSE", colorHex = 0xFF0A6847L),
        )
        val repo = OfflineGroupRepository(database = db, groupDao = db.groupDao())
        val groupId = repo.createGroup(
            name = "Sync Trip",
            groupType = GroupType.TRAVEL,
            description = "",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(
                MemberDraft.New(displayName = "Thái", avatarColorHex = 0xFF0A6847L, isCurrentUser = true),
                MemberDraft.New(displayName = "Minh", avatarColorHex = 0xFF285F75L),
            ),
        ).getOrThrow()
        val members = repo.observeAllMembers().first()
        val thaiId = members.first { it.displayName == "Thái" }.id
        val minhId = members.first { it.displayName == "Minh" }.id

        val syncedId = repo.recordSettlement(
            DebtSettlementDraft(
                groupId = groupId,
                fromMemberId = thaiId,
                toMemberId = minhId,
                amount = 75_000L,
                note = "Trả tiền lẩu",
                syncToPersonalLedger = true,
                preferredCategoryId = catId,
            ),
        ).getOrThrow()
        val detail = repo.observeGroupDetail(groupId).first()!!
        val settlement = detail.settlements.first { it.id == syncedId }
        assertTrue(settlement.linkedTransactionId != null)
        val activeTx = db.transactionDao().observeAll().first()
        assertEquals(1, activeTx.size)
        assertEquals(75_000L, activeTx.single().amount)
        assertEquals("EXPENSE", activeTx.single().type)

        val revert = repo.safeRevertSettlement(syncedId)
        assertTrue(revert is SafeRevertResult.Reverted)
        assertTrue(db.transactionDao().observeAll().first().isEmpty())
    }
}

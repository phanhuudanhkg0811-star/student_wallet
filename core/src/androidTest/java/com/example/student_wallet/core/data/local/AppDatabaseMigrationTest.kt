package com.example.student_wallet.core.data.local

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies exported Room schema migrations (`1->2->3->4`) using [MigrationTestHelper].
 */
@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    private lateinit var databaseName: String
    private var roomDb: AppDatabase? = null

    @Before
    fun setUp() {
        databaseName = "app-migration-test-${System.nanoTime()}.db"
        ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase(databaseName)
    }

    @After
    fun tearDown() {
        roomDb?.close()
        roomDb = null
        ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase(databaseName)
    }

    @Test
    fun migrate3To4_createsAllSecondaryIndexesAndPreservesRows() {
        helper.createDatabase(databaseName, 3).apply {
            execSQL(
                "INSERT INTO `categories` (`id`, `name`, `emoji`, `type`, `colorHex`) " +
                    "VALUES (1, 'Ăn uống', '🍜', 'EXPENSE', 4278217809)",
            )
            execSQL(
                "INSERT INTO `transactions` " +
                    "(`id`, `amount`, `type`, `categoryId`, `categoryName`, `categoryEmoji`, `note`, `paymentMethod`, `timestampEpochMillis`, `receiptImagePath`, `isDeleted`) " +
                    "VALUES (10, 55000, 'EXPENSE', 1, 'Ăn uống', '🍜', 'Phở sáng', 'CASH', 1765000000000, '/receipts/10.jpg', 0)",
            )
            execSQL(
                "INSERT INTO `budget_reallocations` " +
                    "(`id`, `periodKey`, `fromCategoryId`, `toCategoryId`, `amount`, `at`) " +
                    "VALUES (20, '2026-12', 1, 2, 100000, 1765000001000)",
            )
            execSQL(
                "INSERT INTO `saving_contributions` " +
                    "(`id`, `goalId`, `amount`, `at`, `note`) " +
                    "VALUES (30, 5, 250000, 1765000002000, 'Tháng 12')",
            )
            execSQL(
                "INSERT INTO `groups` " +
                    "(`id`, `name`, `groupType`, `description`, `defaultSplitMode`, `adminMemberId`, `createdAtMillis`, `isArchived`) " +
                    "VALUES (100, 'Phòng trọ', 'ROOMMATE', 'KTX', 'EQUAL', 200, 1765000003000, 0)",
            )
            execSQL(
                "INSERT INTO `members` " +
                    "(`id`, `displayName`, `avatarColorHex`, `isCurrentUser`, `createdAtMillis`) " +
                    "VALUES (200, 'An', 4278872135, 1, 1765000003000), " +
                    "(201, 'Bình', 4280835957, 0, 1765000003000)",
            )
            execSQL(
                "INSERT INTO `group_settlements` " +
                    "(`id`, `groupId`, `fromMemberId`, `toMemberId`, `amount`, `note`, `settledAtMillis`, `isReverted`, `revertedAtMillis`) " +
                    "VALUES (300, 100, 201, 200, 150000, 'Trả tiền điện', 1765000004000, 0, NULL)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(databaseName, 4, true, MIGRATION_3_4)
        try {
            val indexes = mutableSetOf<String>()
            migrated.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { cursor ->
                while (cursor.moveToNext()) {
                    indexes.add(cursor.getString(0))
                }
            }
            val expectedIndexes = setOf(
                "index_transactions_isDeleted_timestampEpochMillis",
                "index_transactions_isDeleted_type_categoryId_timestampEpochMillis",
                "index_transactions_receiptImagePath",
                "index_categories_type_name",
                "index_budget_reallocations_periodKey",
                "index_saving_contributions_goalId",
                "index_group_settlements_groupId_settledAtMillis",
            )
            assertTrue(
                "Missing expected indexes: ${expectedIndexes - indexes}",
                indexes.containsAll(expectedIndexes),
            )

            migrated.query("SELECT name, type FROM categories WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Ăn uống", c.getString(0))
                assertEquals("EXPENSE", c.getString(1))
            }
            migrated.query("SELECT amount, note, receiptImagePath FROM transactions WHERE id = 10").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(55_000L, c.getLong(0))
                assertEquals("Phở sáng", c.getString(1))
                assertEquals("/receipts/10.jpg", c.getString(2))
            }
            migrated.query("SELECT periodKey, amount FROM budget_reallocations WHERE id = 20").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("2026-12", c.getString(0))
                assertEquals(100_000L, c.getLong(1))
            }
            migrated.query("SELECT goalId, amount, note FROM saving_contributions WHERE id = 30").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(5L, c.getLong(0))
                assertEquals(250_000L, c.getLong(1))
                assertEquals("Tháng 12", c.getString(2))
            }
            migrated.query("SELECT name FROM groups WHERE id = 100").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Phòng trọ", c.getString(0))
            }
            migrated.query("SELECT COUNT(*) FROM members WHERE id IN (200, 201)").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(2, c.getInt(0))
            }
            migrated.query("SELECT amount, note FROM group_settlements WHERE id = 300").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(150_000L, c.getLong(0))
                assertEquals("Trả tiền điện", c.getString(1))
            }
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migrate2To3_validatesGroupTablesAndPreservesBudgets() {
        helper.createDatabase(databaseName, 2).apply {
            execSQL(
                "INSERT INTO `budget_plans` (`periodKey`, `start`, `end`, `income`) " +
                    "VALUES ('2026-12', '2026-12-01', '2026-12-31', 5000000)",
            )
            execSQL(
                "INSERT INTO `budgets` (`periodKey`, `categoryId`, `name`, `amount`, `alerts`, `lastNotifiedTier`) " +
                    "VALUES ('2026-12', 1, 'Ăn uống', 2000000, 1, 0)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(databaseName, 3, true, MIGRATION_2_3)
        try {
            migrated.query(
                "SELECT name, amount FROM budgets WHERE periodKey = '2026-12' AND categoryId = 1",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Ăn uống", c.getString(0))
                assertEquals(2_000_000L, c.getLong(1))
            }
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migrate4To5_addsLinkedTransactionIdColumnAndIndex() {
        helper.createDatabase(databaseName, 4).apply {
            execSQL(
                "INSERT INTO `groups` (`id`, `name`, `groupType`, `description`, `defaultSplitMode`, `adminMemberId`, `createdAtMillis`, `isArchived`) " +
                    "VALUES (1, 'Trip', 'TRAVEL', '', 'EQUAL', NULL, 1765000000000, 0)",
            )
            execSQL(
                "INSERT INTO `members` (`id`, `displayName`, `avatarColorHex`, `isCurrentUser`, `createdAtMillis`) " +
                    "VALUES (1, 'Me', 0, 1, 1765000000000), (2, 'Friend', 0, 0, 1765000000000)",
            )
            execSQL(
                "INSERT INTO `group_settlements` (`id`, `groupId`, `fromMemberId`, `toMemberId`, `amount`, `note`, `settledAtMillis`, `isReverted`, `revertedAtMillis`) " +
                    "VALUES (1, 1, 1, 2, 50000, 'Paid', 1765000000000, 0, NULL)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(databaseName, 5, true, MIGRATION_4_5)
        try {
            migrated.query("SELECT linkedTransactionId FROM group_settlements WHERE id = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
            }
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migrateAll_1To6_validatesFullUpgradeChain() = runBlocking {
        helper.createDatabase(databaseName, 1).apply {
            execSQL(
                "INSERT INTO `categories` (`id`, `name`, `emoji`, `type`, `colorHex`) " +
                    "VALUES (1, 'Ăn uống', '🍜', 'EXPENSE', 4278217809)",
            )
            execSQL(
                "INSERT INTO `transactions` " +
                    "(`id`, `amount`, `type`, `categoryId`, `categoryName`, `categoryEmoji`, `note`, `paymentMethod`, `timestampEpochMillis`, `receiptImagePath`, `isDeleted`) " +
                    "VALUES (1, 45000, 'EXPENSE', 1, 'Ăn uống', '🍜', 'Cơm trưa', 'CASH', 1765000000000, NULL, 0)",
            )
            close()
        }

        helper.runMigrationsAndValidate(databaseName, 7, true, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7).close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()
        roomDb = db

        val rows = db.transactionDao().observeAll().first()
        assertEquals(1, rows.size)
        assertEquals("Cơm trưa", rows.first().note)
        assertEquals(45_000L, rows.first().amount)
        assertEquals(1L, rows.first().walletId)
        assertEquals(1L, db.walletDao().defaultId())
        assertEquals(-45_000L, db.walletDao().balances(Long.MAX_VALUE).single().domain().balance)
    }
}

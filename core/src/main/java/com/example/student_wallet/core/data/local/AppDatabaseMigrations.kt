package com.example.student_wallet.core.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Non-destructive schema migration from Room v2 to v3 adding isolated Group Expense Sharing tables (`19..24`)
 * while preserving all pre-existing personal (`transactions`, `categories`) and budget/saving tables.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `groups` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `groupType` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `defaultSplitMode` TEXT NOT NULL,
                `adminMemberId` INTEGER,
                `createdAtMillis` INTEGER NOT NULL,
                `isArchived` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `members` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `displayName` TEXT NOT NULL,
                `avatarColorHex` INTEGER NOT NULL,
                `isCurrentUser` INTEGER NOT NULL,
                `createdAtMillis` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `group_members` (
                `groupId` INTEGER NOT NULL,
                `memberId` INTEGER NOT NULL,
                `role` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `joinedAtMillis` INTEGER NOT NULL,
                PRIMARY KEY(`groupId`, `memberId`),
                FOREIGN KEY(`groupId`) REFERENCES `groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`memberId`) REFERENCES `members`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_members_memberId` ON `group_members` (`memberId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `group_expenses` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `groupId` INTEGER NOT NULL,
                `title` TEXT NOT NULL,
                `payerMemberId` INTEGER NOT NULL,
                `totalAmount` INTEGER NOT NULL,
                `splitMode` TEXT NOT NULL,
                `note` TEXT NOT NULL,
                `expenseAtMillis` INTEGER NOT NULL,
                `createdAtMillis` INTEGER NOT NULL,
                `isReverted` INTEGER NOT NULL,
                `revertedAtMillis` INTEGER,
                FOREIGN KEY(`groupId`) REFERENCES `groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`payerMemberId`) REFERENCES `members`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_expenses_groupId_expenseAtMillis` ON `group_expenses` (`groupId`, `expenseAtMillis`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_expenses_payerMemberId` ON `group_expenses` (`payerMemberId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `group_expense_splits` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `expenseId` INTEGER NOT NULL,
                `memberId` INTEGER NOT NULL,
                `shareAmount` INTEGER NOT NULL,
                `percentageBps` INTEGER,
                `remainderDelta` INTEGER NOT NULL,
                FOREIGN KEY(`expenseId`) REFERENCES `group_expenses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`memberId`) REFERENCES `members`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_expense_splits_expenseId` ON `group_expense_splits` (`expenseId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_expense_splits_memberId` ON `group_expense_splits` (`memberId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `group_expense_items` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `expenseId` INTEGER NOT NULL,
                `itemName` TEXT NOT NULL,
                `itemAmount` INTEGER NOT NULL,
                `assignedMemberIdsCsv` TEXT NOT NULL,
                FOREIGN KEY(`expenseId`) REFERENCES `group_expenses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_expense_items_expenseId` ON `group_expense_items` (`expenseId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `group_settlements` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `groupId` INTEGER NOT NULL,
                `fromMemberId` INTEGER NOT NULL,
                `toMemberId` INTEGER NOT NULL,
                `amount` INTEGER NOT NULL,
                `note` TEXT NOT NULL,
                `settledAtMillis` INTEGER NOT NULL,
                `isReverted` INTEGER NOT NULL,
                `revertedAtMillis` INTEGER,
                FOREIGN KEY(`groupId`) REFERENCES `groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`fromMemberId`) REFERENCES `members`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                FOREIGN KEY(`toMemberId`) REFERENCES `members`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_settlements_groupId` ON `group_settlements` (`groupId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_settlements_fromMemberId` ON `group_settlements` (`fromMemberId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_settlements_toMemberId` ON `group_settlements` (`toMemberId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `group_activity_events` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `groupId` INTEGER NOT NULL,
                `eventType` TEXT NOT NULL,
                `referenceId` INTEGER NOT NULL,
                `actorMemberId` INTEGER,
                `involvedMemberIdsCsv` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `amount` INTEGER NOT NULL,
                `createdAtMillis` INTEGER NOT NULL,
                FOREIGN KEY(`groupId`) REFERENCES `groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_activity_events_groupId_createdAtMillis` ON `group_activity_events` (`groupId`, `createdAtMillis`)",
        )
    }
}

/**
 * Non-destructive schema migration from Room v3 to v4 adding secondary indexes for hot
 * transaction, category, budget reallocation, saving contribution, and group settlement queries.
 */
val MIGRATION_3_4_INDEX_STATEMENTS: List<String> = listOf(
    "CREATE INDEX IF NOT EXISTS `index_transactions_isDeleted_timestampEpochMillis` ON `transactions` (`isDeleted`, `timestampEpochMillis`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_isDeleted_type_categoryId_timestampEpochMillis` ON `transactions` (`isDeleted`, `type`, `categoryId`, `timestampEpochMillis`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_receiptImagePath` ON `transactions` (`receiptImagePath`)",
    "CREATE INDEX IF NOT EXISTS `index_categories_type_name` ON `categories` (`type`, `name`)",
    "CREATE INDEX IF NOT EXISTS `index_budget_reallocations_periodKey` ON `budget_reallocations` (`periodKey`)",
    "CREATE INDEX IF NOT EXISTS `index_saving_contributions_goalId` ON `saving_contributions` (`goalId`)",
    "CREATE INDEX IF NOT EXISTS `index_group_settlements_groupId_settledAtMillis` ON `group_settlements` (`groupId`, `settledAtMillis`)",
)

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_3_4_INDEX_STATEMENTS.forEach(db::execSQL)
    }
}

// The empty primary name is localized at display time.
fun seedPrimaryWallet(db: SupportSQLiteDatabase) {
    db.execSQL("INSERT OR IGNORE INTO wallets (id, name, kind, color, opening, position, isDefault, archived) VALUES (1, '', 'CASH', 0, 0, 0, 1, 0)")
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE wallets (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, kind TEXT NOT NULL,
            color INTEGER NOT NULL, opening INTEGER NOT NULL, position INTEGER NOT NULL,
            isDefault INTEGER NOT NULL, archived INTEGER NOT NULL)""")
        seedPrimaryWallet(db)
        db.execSQL("ALTER TABLE transactions ADD COLUMN walletId INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE transactions ADD COLUMN isWalletFee INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE INDEX index_transactions_walletId ON transactions(walletId)")
        db.execSQL("""CREATE TABLE wallet_movements (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, source INTEGER NOT NULL, target INTEGER,
            amount INTEGER NOT NULL, fee INTEGER NOT NULL, feeTransactionId INTEGER, note TEXT NOT NULL,
            timestamp INTEGER NOT NULL, previous INTEGER NOT NULL, reversedAt INTEGER)""")
    }
}

/** Add the optional group settlement ledger link (ADR-001). */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `group_settlements` ADD COLUMN `linkedTransactionId` INTEGER DEFAULT NULL")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_group_settlements_linkedTransactionId` ON `group_settlements` (`linkedTransactionId`)",
        )
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS ledger_presets (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, kind TEXT NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("ALTER TABLE transactions ADD COLUMN importId INTEGER")
        db.execSQL("ALTER TABLE transactions ADD COLUMN scheduleId TEXT")
        db.execSQL("CREATE TABLE IF NOT EXISTS statement_batches (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, walletId INTEGER NOT NULL, created INTEGER NOT NULL, bank TEXT, size INTEGER NOT NULL, undone INTEGER NOT NULL)")
    }
}

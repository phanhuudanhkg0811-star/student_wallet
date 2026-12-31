package com.example.student_wallet.core.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.student_wallet.core.data.local.dao.BudgetDao
import com.example.student_wallet.core.data.local.dao.CategoryDao
import com.example.student_wallet.core.data.local.dao.GroupDao
import com.example.student_wallet.core.data.local.dao.RecoveryAwareTransactionDao
import com.example.student_wallet.core.data.local.dao.TransactionDao
import com.example.student_wallet.core.data.local.entity.*

@Database(
    entities = [
        TransactionEntity::class,
        CategoryEntity::class,
        BudgetPlanEntity::class,
        BudgetEntity::class,
        BudgetReallocationEntity::class,
        SavingGoalEntity::class,
        SavingContributionEntity::class,
        BankImportEntity::class,
        GroupEntity::class,
        MemberEntity::class,
        GroupMemberCrossRef::class,
        GroupExpenseEntity::class,
        GroupExpenseSplitEntity::class,
        GroupExpenseItemEntity::class,
        GroupSettlementEntity::class,
        GroupActivityEventEntity::class,
    ],
    version = 5,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun budgetDao(): BudgetDao
    protected abstract fun roomTransactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun groupDao(): GroupDao

    private val recoveryLedgerGate = RecoveryLedgerGate()
    private val guardedTransactionDao by lazy {
        RecoveryAwareTransactionDao(this, roomTransactionDao(), recoveryLedgerGate)
    }

    fun transactionDao(): TransactionDao = guardedTransactionDao

    fun bindLedgerRecovery(context: Context): AppDatabase = apply {
        recoveryLedgerGate.pendingDirectory = RecoveryLedgerGate.pendingDirectory(context)
    }

    suspend fun beginLedgerRecoveryBarrier() {
        try {
            withTransaction { recoveryLedgerGate.beginRecovery() }
        } catch (error: Throwable) {
            recoveryLedgerGate.endRecovery()
            throw error
        }
    }

    fun endLedgerRecoveryBarrier() {
        recoveryLedgerGate.endRecovery()
    }
}

class DatabaseSeedCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        val defaults: List<Array<Any>> = listOf(
            arrayOf("Ăn uống", "🍜", "EXPENSE", 0xFF006C51L),
            arrayOf("Tiền trọ & điện nước", "🏠", "EXPENSE", 0xFF406376L),
            arrayOf("Di chuyển", "🚌", "EXPENSE", 0xFF4C6359L),
            arrayOf("Đi chợ / Mua sắm", "🛒", "EXPENSE", 0xFFE08A00L),
            arrayOf("Giải trí", "🎮", "EXPENSE", 0xFFBA1A1AL),
            arrayOf("Học tập", "📚", "EXPENSE", 0xFF274B5DL),
            arrayOf("Trợ cấp / Lương", "💸", "INCOME", 0xFF00855FL),
        )
        defaults.forEach { row ->
            db.execSQL(
                "INSERT INTO categories (name, emoji, type, colorHex) VALUES (?, ?, ?, ?)",
                row,
            )
        }
    }
}

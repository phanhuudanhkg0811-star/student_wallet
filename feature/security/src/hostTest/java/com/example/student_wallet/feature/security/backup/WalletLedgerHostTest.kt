package com.example.student_wallet.feature.security.backup

import androidx.room.Room
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.repository.RoomBudgetRepository
import com.example.student_wallet.core.data.repository.WalletRepository
import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.core.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class WalletLedgerHostTest {
    @Test fun restoreKeepsBothWalletsFeesReconciliationAndSavings() = runBlocking(Dispatchers.IO) {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, "student_wallet.db")
            .addCallback(DatabaseSeedCallback()).build()
        val settings = object : SettingsRepository {
            val values = MutableStateFlow(UserSettings())
            override fun observeSettings() = values
            override suspend fun setThemeMode(themeMode: ThemeMode) { values.value = values.value.copy(themeMode = themeMode) }
            override suspend fun setCurrency(currency: CurrencyOption) { values.value = values.value.copy(currency = currency) }
            override suspend fun setDynamicColor(enabled: Boolean) { values.value = values.value.copy(dynamicColor = enabled) }
        }
        try {
            val wallets = WalletRepository(db)
            val savings = RoomBudgetRepository(db)
            wallets.save(Wallet(name = "Education", opening = 1_000_000))
            val wallet = db.walletDao().wallets().last().id
            wallets.makeDefault(wallet)
            val transfer = wallets.transfer(wallet, 1, 300_000, 2_000, "")
            wallets.adjust(wallet, 698_000, 690_000, "Recount")
            savings.createGoal("Books", 500_000, 0)
            val goal = db.budgetDao().observeGoals().first().single()
            savings.contribute(goal.id, 200_000, "")
            val manager = AndroidWalletBackupManager(context, db, settings)
            val passphrase = "local-example-only"
            val backup = manager.createBackupCacheFile(passphrase, "sample-wallet")
            wallets.undo(transfer)
            savings.contribute(goal.id, -50_000, "")
            wallets.makeDefault(1)
            manager.inspectBackupFile(backup.name, passphrase) { backup.inputStream() }
            manager.confirmStagedRestore()
            assertFalse(manager.hasPendingRecovery())
            assertEquals(wallet, db.walletDao().defaultId())
            val balances = db.walletDao().balances(System.currentTimeMillis()).associate { it.wallet.id to it.domain().balance }
            assertEquals(mapOf(1L to 300_000L, wallet to 690_000L), balances)
            assertEquals(200_000L, db.budgetDao().totalSaved())
            assertEquals(790_000L, db.budgetDao().walletBalance(System.currentTimeMillis()) - db.budgetDao().totalSaved())
            assertEquals(2_000L, db.transactionDao().observeAll().first().single().amount)
            wallets.undo(transfer)
            assertEquals(992_000L, db.transactionDao().balanceBefore(Long.MAX_VALUE))
        } finally { db.close() }
    }
}

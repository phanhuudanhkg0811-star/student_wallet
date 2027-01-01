package com.example.student_wallet.core.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.domain.model.Wallet
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WalletRepositoryDatabaseTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java,
    ).addCallback(DatabaseSeedCallback()).build()
    private val repo = WalletRepository(db)
    private suspend fun balances() = db.walletDao().balances(Long.MAX_VALUE).map { it.domain().balance }

    @After fun close() = db.close()

    @Test fun transferAndUndoAreAtomicAndFeesAreProtected() = runBlocking {
        repo.save(Wallet(name = "Bank", opening = 500))
        val id = repo.transfer(2, 1, 400, 10, "Top up")
        assertEquals(listOf(400L, 90L), balances())
        val fee = db.transactionDao().observeAll().first().single()
        assertEquals(0, db.transactionDao().softDelete(fee.id))
        repo.undo(id)
        assertEquals(listOf(0L, 500L), balances())
        assertTrue(db.transactionDao().observeAll().first().isEmpty())
        assertTrue(runCatching { repo.undo(id) }.isFailure)
    }

    @Test fun competingTransfersCannotOverdrawWallet() = runBlocking {
        repo.save(Wallet(name = "Bank", opening = 500))
        val attempts = List(2) { async(Dispatchers.IO) { runCatching { repo.transfer(2, 1, 300, 0, "") } } }
        assertEquals(1, attempts.awaitAll().count { it.isSuccess })
        assertEquals(listOf(300L, 200L), balances())
        assertTrue(runCatching { repo.adjust(2, 500, 100, "stale") }.isFailure)
        repo.adjust(2, 200, 100, "counted")
        assertEquals(400L, db.budgetDao().walletBalance(Long.MAX_VALUE))
        assertEquals(400L, db.transactionDao().balanceBefore(Long.MAX_VALUE))
    }
}

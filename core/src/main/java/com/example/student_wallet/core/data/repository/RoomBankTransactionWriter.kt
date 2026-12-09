package com.example.student_wallet.core.data.repository

import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.BankImportEntity
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.repository.BankTransactionWriter
import com.example.student_wallet.core.domain.repository.TransactionRepository

class RoomBankTransactionWriter(
    private val db: AppDatabase,
    private val transactions: TransactionRepository,
) : BankTransactionWriter {
    override suspend fun saveOnce(fingerprint: String, transaction: Transaction): Boolean = db.withTransaction {
        if (db.budgetDao().claimBankImport(BankImportEntity(fingerprint)) == -1L) return@withTransaction false
        transactions.addTransaction(transaction)
        true
    }
}

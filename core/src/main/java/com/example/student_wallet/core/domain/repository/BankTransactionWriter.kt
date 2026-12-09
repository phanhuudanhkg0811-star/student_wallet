package com.example.student_wallet.core.domain.repository

import com.example.student_wallet.core.domain.model.Transaction

interface BankTransactionWriter {
    /** Returns false when this notification has already been saved. */
    suspend fun saveOnce(fingerprint: String, transaction: Transaction): Boolean
}

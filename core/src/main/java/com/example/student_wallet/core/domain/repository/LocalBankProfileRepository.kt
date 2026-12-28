package com.example.student_wallet.core.domain.repository

import com.example.student_wallet.core.account.BankProfile
import kotlinx.coroutines.flow.Flow

interface LocalBankProfileRepository {
    fun observeBankProfile(): Flow<BankProfile>
    suspend fun getBankProfile(): BankProfile
    suspend fun saveBankProfile(profile: BankProfile)
    suspend fun clearBankProfile()
}

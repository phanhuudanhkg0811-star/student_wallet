package com.example.student_wallet.core.data.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.example.student_wallet.core.account.BankProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataStoreLocalBankProfileRepositoryTest {

    private class FakePreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val next = transform(state.value)
            state.value = next
            return next
        }
    }

    @Test
    fun `save reload and clear persist bank profile safely`() = runTest {
        val repo = DataStoreLocalBankProfileRepository(FakePreferencesDataStore())
        assertFalse(repo.getBankProfile().isConfigured)

        val profile = BankProfile(
            bankBin = " 970422 ",
            bankName = " MB Bank ",
            accountNumber = " 0123456789 ",
            accountName = " NGUYEN VAN A ",
        )
        repo.saveBankProfile(profile)
        val loaded = repo.observeBankProfile().first()
        assertTrue(loaded.isConfigured)
        assertEquals("970422", loaded.bankBin)
        assertEquals("MB Bank", loaded.bankName)
        assertEquals("0123456789", loaded.accountNumber)
        assertEquals("NGUYEN VAN A", loaded.accountName)

        repo.clearBankProfile()
        assertEquals(BankProfile(), repo.getBankProfile())
    }
}

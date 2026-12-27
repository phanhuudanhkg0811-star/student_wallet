package com.example.student_wallet.core.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.domain.repository.LocalBankProfileRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Local-first [LocalBankProfileRepository] backed by a Preferences DataStore stored in
 * `context.noBackupFilesDir`, keeping bank account numbers excluded from Android Auto Backup
 * and device-to-device transfer on all supported API levels.
 */
class DataStoreLocalBankProfileRepository(
    private val dataStore: DataStore<Preferences>,
) : LocalBankProfileRepository {

    constructor(context: Context) : this(
        dataStore = PreferenceDataStoreFactory.create {
            File(context.applicationContext.noBackupFilesDir, STORE_FILE_NAME)
        },
    )

    override fun observeBankProfile(): Flow<BankProfile> =
        dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .map { prefs ->
                BankProfile(
                    bankBin = prefs[KEY_BANK_BIN].orEmpty(),
                    bankName = prefs[KEY_BANK_NAME].orEmpty(),
                    accountNumber = prefs[KEY_ACCOUNT_NUMBER].orEmpty(),
                    accountName = prefs[KEY_ACCOUNT_NAME].orEmpty(),
                )
            }

    override suspend fun getBankProfile(): BankProfile = observeBankProfile().first()

    override suspend fun saveBankProfile(profile: BankProfile) {
        dataStore.edit { prefs ->
            prefs[KEY_BANK_BIN] = profile.bankBin.trim()
            prefs[KEY_BANK_NAME] = profile.bankName.trim()
            prefs[KEY_ACCOUNT_NUMBER] = profile.accountNumber.trim()
            prefs[KEY_ACCOUNT_NAME] = profile.accountName.trim()
        }
    }

    override suspend fun clearBankProfile() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_BANK_BIN)
            prefs.remove(KEY_BANK_NAME)
            prefs.remove(KEY_ACCOUNT_NUMBER)
            prefs.remove(KEY_ACCOUNT_NAME)
        }
    }

    companion object {
        const val STORE_FILE_NAME = "local_bank_profile.preferences_pb"
        private val KEY_BANK_BIN = stringPreferencesKey("bank_bin")
        private val KEY_BANK_NAME = stringPreferencesKey("bank_name")
        private val KEY_ACCOUNT_NUMBER = stringPreferencesKey("account_number")
        private val KEY_ACCOUNT_NAME = stringPreferencesKey("account_name")
    }
}

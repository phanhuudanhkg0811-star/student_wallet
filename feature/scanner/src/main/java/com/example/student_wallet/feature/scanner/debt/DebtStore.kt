package com.example.student_wallet.feature.scanner.debt

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

interface DebtStore {

    val data: Flow<DebtData>

    /**
     * Applies [transform] to the latest saved data in one atomic step.
     *
     * @throws java.io.IOException when the data cannot be written.
     */
    suspend fun update(transform: (DebtData) -> DebtData)
}

private val Context.debtDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "scanner_debts",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStoreDebtStore(
    private val context: Context,
) : DebtStore {

    override val data: Flow<DebtData> = context.debtDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            DebtData(
                account = prefs[KEY_ACCOUNT]?.let(DebtCodec::decodeAccount),
                requests = DebtCodec.decodeRequests(prefs[KEY_REQUESTS].orEmpty()).requests,
            )
        }

    override suspend fun update(transform: (DebtData) -> DebtData) {
        context.debtDataStore.edit { prefs ->
            val decoded = DebtCodec.decodeRequests(prefs[KEY_REQUESTS].orEmpty())
            val current = DebtData(
                account = prefs[KEY_ACCOUNT]?.let(DebtCodec::decodeAccount),
                requests = decoded.requests,
            )
            val next = transform(current)
            if (next.account != current.account) {
                val account = next.account
                if (account == null) {
                    prefs.remove(KEY_ACCOUNT)
                } else {
                    prefs[KEY_ACCOUNT] = DebtCodec.encodeAccount(account)
                }
            }
            prefs[KEY_REQUESTS] = DebtCodec.encodeRequests(next.requests, decoded.unreadable)
        }
    }

    private companion object {
        val KEY_ACCOUNT = stringPreferencesKey("receiving_account")
        val KEY_REQUESTS = stringPreferencesKey("repayment_requests")
    }
}

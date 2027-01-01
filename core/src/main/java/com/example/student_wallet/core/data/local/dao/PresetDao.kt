package com.example.student_wallet.core.data.local.dao

import androidx.room.*
import com.example.student_wallet.core.data.local.entity.LedgerPreset
import kotlinx.coroutines.flow.Flow

@Dao
interface PresetDao {
    @Query("SELECT * FROM ledger_presets ORDER BY id DESC")
    fun observe(): Flow<List<LedgerPreset>>

    @Insert
    suspend fun save(preset: LedgerPreset)

    @Delete
    suspend fun delete(preset: LedgerPreset)
}

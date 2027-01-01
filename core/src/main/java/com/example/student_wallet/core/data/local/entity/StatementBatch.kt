package com.example.student_wallet.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "statement_batches")
data class StatementBatch(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val walletId: Long,
    val created: Long,
    val bank: String?,
    val size: Int,
    val undone: Boolean = false,
)

@Entity(tableName = "ledger_presets")
data class LedgerPreset(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val payload: String,
)

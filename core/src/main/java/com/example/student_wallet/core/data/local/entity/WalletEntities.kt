package com.example.student_wallet.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.student_wallet.core.domain.model.Wallet
import com.example.student_wallet.core.domain.model.WalletKind
import com.example.student_wallet.core.domain.model.WalletMovement

@Entity(tableName = "wallets")
data class WalletEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val name: String,
    val kind: String,
    val color: Int,
    val opening: Long,
    val position: Int,
    val isDefault: Boolean,
    val archived: Boolean,
) {
    fun domain() = Wallet(id, name, WalletKind.valueOf(kind), color, opening, position, isDefault, archived)
}

fun Wallet.entity() = WalletEntity(id, name, kind.name, color, opening, position, isDefault, archived)

@Entity(tableName = "wallet_movements")
data class WalletMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: Long,
    val target: Long?,
    val amount: Long,
    val fee: Long,
    val feeTransactionId: Long?,
    val note: String,
    val timestamp: Long,
    val previous: Long,
    val reversedAt: Long? = null,
) {
    fun domain() = WalletMovement(id, source, target, amount, fee, feeTransactionId, note, timestamp, previous, reversedAt)
}

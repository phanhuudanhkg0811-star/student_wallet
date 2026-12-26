package com.example.student_wallet.core.domain.export

sealed interface ExportSource {
    data object PersonalLedger : ExportSource
    data class BudgetAndSavings(val periodKey: String? = null) : ExportSource
    data class GroupSettlement(val groupId: Long) : ExportSource
    data object EncryptedWalletBackup : ExportSource
}

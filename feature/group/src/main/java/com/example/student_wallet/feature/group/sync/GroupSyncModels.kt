package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.domain.payment.VietQrBuilder

data class BankProfile(
    val bankBin: String = "",
    val bankName: String = "",
    val accountNumber: String = "",
    val accountName: String = "",
) {
    val isConfigured: Boolean
        get() = VietQrBuilder.isValidBankBin(bankBin) && VietQrBuilder.isValidAccountNumber(accountNumber)
}

data class LinkedUser(
    val id: Long,
    val email: String,
    val displayName: String,
    val bankProfile: BankProfile = BankProfile(),
    val authProvider: String = "local",
    val avatarUrl: String = "",
)

data class ServerAuthConfig(
    val googleOidcEnabled: Boolean = false,
    val googleWebClientId: String = "",
    val fcmEnabled: Boolean = false,
)

data class PushNoticeResult(
    val status: String,
    val targetedUsers: Int,
    val deliveredTokens: Int,
    val detail: String,
)

data class GroupPushEvent(
    val groupId: Long,
    val eventType: String,
    val title: String,
    val body: String,
    val receivedAt: Long = System.currentTimeMillis(),
)

data class LinkedSession(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val token: String? = null,
    val user: LinkedUser? = null,
) {
    val isLoggedIn: Boolean get() = !token.isNullOrBlank() && user != null

    companion object {
        const val DEFAULT_SERVER_URL = "http://10.0.2.2:3000"
    }
}

data class LinkedGroupSummary(
    val id: Long,
    val name: String,
    val groupType: String,
    val description: String,
    val inviteCode: String,
    val inviteQrPayload: String,
    val totalSpend: Long,
    val currentUserNetBalance: Long,
    val memberCount: Int,
    val expenseCount: Int,
    val pendingConfirmationsForMe: Int,
    val suggestedTransferCount: Int,
)

data class LinkedGroupMember(
    val userId: Long,
    val email: String,
    val displayName: String,
    val role: String,
    val isCurrentUser: Boolean,
    val netBalance: Long,
    val bankProfile: BankProfile,
    val isGuest: Boolean = false,
    val contactEmail: String = "",
)

data class LinkedExpenseSplit(
    val userId: Long,
    val displayName: String,
    val shareAmount: Long,
)

data class LinkedExpense(
    val id: Long,
    val title: String,
    val payerUserId: Long,
    val payerName: String,
    val totalAmount: Long,
    val splitMode: String,
    val note: String,
    val createdAt: Long,
    val splits: List<LinkedExpenseSplit>,
)

data class LinkedTransferSuggestion(
    val fromUserId: Long,
    val fromDisplayName: String,
    val toUserId: Long,
    val toDisplayName: String,
    val amount: Long,
    val suggestedMemo: String,
    val recipientBankProfile: BankProfile,
    val isCurrentUserDebtor: Boolean,
    val isCurrentUserCreditor: Boolean,
    val fromIsGuest: Boolean = false,
    val toIsGuest: Boolean = false,
    val guestContactEmail: String = "",
) {
    val involvesOfflineMember: Boolean get() = fromIsGuest || toIsGuest
}

enum class LinkedSettlementStatus {
    PENDING_CONFIRMATION,
    CONFIRMED,
    REJECTED,
    ;

    companion object {
        fun parse(raw: String): LinkedSettlementStatus =
            runCatching { valueOf(raw.trim().uppercase()) }.getOrDefault(PENDING_CONFIRMATION)
    }
}

data class LinkedSettlement(
    val id: Long,
    val fromUserId: Long,
    val fromDisplayName: String,
    val toUserId: Long,
    val toDisplayName: String,
    val amount: Long,
    val transferMemo: String,
    val transactionRef: String,
    val note: String,
    val hasProofImage: Boolean,
    val status: LinkedSettlementStatus,
    val submittedAt: Long,
    val confirmedAt: Long?,
    val rejectedAt: Long?,
    val rejectReason: String,
    val verificationHash: String,
    val notifyEmail: String,
    val canConfirm: Boolean,
)

data class LinkedSettlementProof(
    val id: Long,
    val amount: Long,
    val transferMemo: String,
    val transactionRef: String,
    val note: String,
    val proofImageBase64: String,
    val status: LinkedSettlementStatus,
    val submittedAt: Long,
    val confirmedAt: Long?,
    val rejectedAt: Long?,
    val rejectReason: String,
    val verificationHash: String,
)

data class LinkedAuditItem(
    val id: Long,
    val eventType: String,
    val actorName: String,
    val summary: String,
    val verificationHash: String,
    val createdAt: Long,
)

data class LinkedGroupDetail(
    val group: LinkedGroupSummary,
    val members: List<LinkedGroupMember>,
    val expenses: List<LinkedExpense>,
    val suggestedTransfers: List<LinkedTransferSuggestion>,
    val settlements: List<LinkedSettlement>,
    val auditLogs: List<LinkedAuditItem>,
)

data class EmailNoticeResult(
    val status: String,
    val recipient: String,
    val detail: String,
    val verificationHash: String = "",
)

data class AuthResponse(
    val token: String,
    val user: LinkedUser,
)

data class SettlementSubmitResponse(
    val settlementId: Long,
    val verificationHash: String,
    val pushNotice: PushNoticeResult?,
    val detail: LinkedGroupDetail,
)

data class OfflineConfirmSettlementResponse(
    val settlementId: Long,
    val verificationHash: String,
    val emailNotice: EmailNoticeResult?,
    val pushNotice: PushNoticeResult?,
    val detail: LinkedGroupDetail,
)

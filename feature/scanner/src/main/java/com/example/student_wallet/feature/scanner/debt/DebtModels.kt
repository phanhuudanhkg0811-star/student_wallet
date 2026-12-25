package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.VietnamBanks

/** The bank account that debtors transfer money to. */
data class ReceivingAccount(
    val bankBin: String,
    val accountNumber: String,
    val holderName: String,
) {
    val bankName: String
        get() = VietnamBanks.findByBin(bankBin)?.shortName ?: "Ngân hàng $bankBin"
}

data class RepaymentRequest(
    val id: String,
    val debtorName: String,
    val amount: Long,
    /** Transfer content as typed; the QR code carries a shortened accent-free version. */
    val content: String,
    /** Copied when the request is created, so later account edits do not change it. */
    val account: ReceivingAccount,
    val createdAtEpochMillis: Long,
    val paidAtEpochMillis: Long? = null,
    val receiptPath: String? = null,
    val walletTransactionId: Long? = null,
    val paymentCode: String? = null,
    val recordInWallet: Boolean = true,
    val notificationId: String? = null,
    /** Version of the matching SePay result the user confirmed, if any. */
    val serverVersion: Int? = null,
    /** Last time another app was opened to send the code. Whether the message was really sent is unknown. */
    val askedAtEpochMillis: Long? = null,
    val askedVia: String? = null,
) {
    val transferContent: String
        get() = if (paymentCode == null) DebtForms.qrContent(content)
        else "$paymentCode ${DebtForms.notePreview(content)}".trimEnd()

    val isPaid: Boolean get() = paidAtEpochMillis != null
}

data class DebtData(
    val account: ReceivingAccount? = null,
    val requests: List<RepaymentRequest> = emptyList(),
) {
    fun updateRequest(
        id: String,
        transform: (RepaymentRequest) -> RepaymentRequest,
    ): DebtData = copy(requests = requests.map { if (it.id == id) transform(it) else it })
}

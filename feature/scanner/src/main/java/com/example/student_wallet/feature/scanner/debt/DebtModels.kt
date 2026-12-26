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
    /** Requests made together share it. Older ones have none. */
    val groupId: String? = null,
    /** The amount changed after the code was sent, so the other person still has the old one. */
    val changed: Boolean = false,
    /** Handed over in cash. No code is needed. */
    val byCash: Boolean = false,
) {
    val transferContent: String
        get() = if (paymentCode == null) DebtForms.qrContent(content)
        else "$paymentCode ${DebtForms.notePreview(content)}".trimEnd()

    val isPaid: Boolean get() = paidAtEpochMillis != null
}

/** People asked for the same thing. Requests from before groups existed are put together by their reason. */
data class DebtGroup(val key: String, val title: String, val requests: List<RepaymentRequest>) {
    val createdAtEpochMillis: Long = requests.maxOf { it.createdAtEpochMillis }
    val isOpen: Boolean = requests.any { !it.isPaid }
    val total: Long = requests.sumOf { it.amount }
    val received: Long = requests.filter { it.isPaid }.sumOf { it.amount }

    private val byName = requests.groupBy { it.debtorName.lowercase() }
    val people: Int = byName.size

    /** Cash paid in advance does not settle the rest, so everything of a person has to be paid. */
    val paidPeople: Int = byName.values.count { rows -> rows.all { it.isPaid } }

    /** Codes shown to someone nearby name nobody, so they cannot be collected again. */
    val canRepeat: Boolean = requests.any { it.paymentCode != null }
}

/** Newest group first. Everything of one person stays together, and rows never move when one is paid. */
fun List<RepaymentRequest>.groups(): List<DebtGroup> =
    groupBy { it.groupId ?: "reason:${it.content.trim()}" }
        .map { (key, rows) ->
            val sorted = rows.groupBy { it.debtorName.lowercase() }.values.flatten()
            DebtGroup(key, rows.first().content.trim(), sorted)
        }
        .sortedByDescending { it.createdAtEpochMillis }

data class DebtData(
    val account: ReceivingAccount? = null,
    val requests: List<RepaymentRequest> = emptyList(),
    /** Asks once more before a payment is marked as received. */
    val askBeforeReceive: Boolean = true,
) {
    fun updateRequest(
        id: String,
        transform: (RepaymentRequest) -> RepaymentRequest,
    ): DebtData = copy(requests = requests.map { if (it.id == id) transform(it) else it })
}

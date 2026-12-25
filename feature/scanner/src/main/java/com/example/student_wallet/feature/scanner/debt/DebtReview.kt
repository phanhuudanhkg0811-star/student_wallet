package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.core.domain.payment.PaymentNotice
import kotlin.math.abs

/** Notifications and SePay results are hints. They cannot prove settlement or account ownership. */
internal data class DebtReview(
    val candidates: List<PaymentNotice>,
    val amount: Long,
    val server: ServerPayment? = null,
) {
    val exact = candidates.singleOrNull()?.takeIf { it.amount == amount }
    val noticesNeedCheck = candidates.isNotEmpty() && exact == null
    private val matchedByServer = server?.status == ServerStatus.MATCHED
    private val serverReports = server != null && (matchedByServer || server.needsReview)
    private val conflict = candidates.size == 1 && serverReports && server?.received != null &&
        candidates.single().amount != server.received

    val hasEvidence = candidates.isNotEmpty() || serverReports
    val requiresCheck = noticesNeedCheck || server?.needsReview == true
    val matched = hasEvidence && !requiresCheck

    val label: String get() = when {
        !hasEvidence -> "Chờ nhận"
        candidates.size > 1 || conflict -> "Cần kiểm tra"
        server?.status == ServerStatus.SHORT -> "Nhận thiếu"
        server?.status == ServerStatus.OVER -> "Nhận dư"
        server?.needsReview == true -> "Cần kiểm tra"
        matchedByServer -> "SePay đã báo nhận"
        exact != null -> "Khớp thông báo"
        candidates.single().amount < amount -> "Nhận thiếu"
        else -> "Nhận dư"
    }

    fun description(): String {
        val text = listOfNotNull(
            serverText().takeIf { serverReports },
            noticeText().takeIf { candidates.isNotEmpty() },
            "SePay và thông báo không giống nhau.".takeIf { conflict },
        ).joinToString(" ")
        return if (text.endsWith(BANK_CHECK)) text else "$text Kiểm tra tài khoản nhận trước khi xác nhận."
    }

    private fun serverText(): String {
        val received = server?.received
            ?: return "SePay báo nhiều giao dịch cùng mã. $BANK_CHECK"
        val text = "SePay đã báo nhận ${MoneyFormatter.format(received)}"
        return when {
            received != amount -> "$text · ${difference(received)}."
            matchedByServer -> "$text."
            else -> "$text nhưng giao dịch cần kiểm tra lại, ví dụ nằm ngoài thời hạn."
        }
    }

    private fun noticeText(): String {
        val notice = candidates.singleOrNull()
            ?: return "Có ${candidates.size} thông báo cùng mã. $BANK_CHECK"
        val detail = if (notice.amount == amount) "khớp mã và số tiền" else difference(notice.amount)
        return "Thông báo +${MoneyFormatter.format(notice.amount)} · $detail."
    }

    private fun difference(received: Long): String {
        val gap = MoneyFormatter.format(abs(received - amount))
        return if (received < amount) "thiếu $gap" else "dư $gap"
    }

    private companion object {
        const val BANK_CHECK = "Kiểm tra từng giao dịch tại ngân hàng."
    }
}

internal fun RepaymentRequest.review(inbox: PaymentInboxState, server: ServerPayment? = null): DebtReview {
    if (isPaid || paymentCode == null) return DebtReview(emptyList(), amount)
    val candidates = inbox.credits.filter {
        it.code == paymentCode && it.at >= createdAtEpochMillis && it.amount > 0
    }.distinctBy { it.fingerprint }
    return DebtReview(candidates, amount, server)
}

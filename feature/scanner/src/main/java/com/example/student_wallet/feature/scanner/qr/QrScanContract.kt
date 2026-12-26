package com.example.student_wallet.feature.scanner.qr

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.feature.scanner.common.form.TransactionDraft
import com.example.student_wallet.feature.scanner.qr.pay.TransferBlock
import com.example.student_wallet.feature.scanner.qr.pay.transferBlock

data class QrScanUiState(
    /** The accepted code; null while still scanning. */
    val choices: List<PaymentQr> = emptyList(),
    val payment: PaymentQr? = null,
    val draft: TransactionDraft = TransactionDraft(),
    val categories: List<Category> = emptyList(),
    /** Why the last code or picture was not accepted. */
    val scanMessage: String? = null,
    /** Set while camera frames cannot be analysed. */
    val scannerError: String? = null,
    val isDecodingImage: Boolean = false,
    val imageUri: String? = null,
    val amountNotice: String? = null,
    val formError: String? = null,
    val hasEdits: Boolean = false,
    val isSaving: Boolean = false,
    val savedTransaction: Transaction? = null,
    val waitingPayments: Int = 0,
    val byImage: Boolean = false,
) {
    val isSaved: Boolean get() = savedTransaction != null

    /** Null when the form can be handed to a bank app. */
    val transferBlock: TransferBlock? get() = payment?.let { transferBlock(it, byImage) }
}

sealed interface QrScanIntent {
    /** Result of one analysed camera frame; [rawValues] is empty when no code is in view. */
    data class FrameScanned(val rawValues: List<String>) : QrScanIntent
    data class FrameFailed(val failure: QrDecodeFailure) : QrScanIntent
    data class ImagePicked(val imageUri: String) : QrScanIntent
    data object DismissScanMessage : QrScanIntent

    data class Choose(val payment: PaymentQr) : QrScanIntent
    data object ReturnToChoices : QrScanIntent
    data class ChangeDraft(val draft: TransactionDraft) : QrScanIntent
    data object CopyAccountNumber : QrScanIntent
    data object Save : QrScanIntent
    data object PayWithBank : QrScanIntent
    data object ScanAnother : QrScanIntent
}

sealed interface QrScanEffect {
    data class OpenPayment(val id: String) : QrScanEffect
    data class CopyToClipboard(val text: String, val label: String = "Số tài khoản") : QrScanEffect
}

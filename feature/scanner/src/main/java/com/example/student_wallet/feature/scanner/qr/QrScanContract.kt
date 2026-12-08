package com.example.student_wallet.feature.scanner.qr

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.feature.scanner.common.form.TransactionDraft

data class QrScanUiState(
    /** The accepted code; null while still scanning. */
    val payment: PaymentQr? = null,
    val draft: TransactionDraft = TransactionDraft(),
    val categories: List<Category> = emptyList(),
    /** Why the last code or picture was not accepted. */
    val scanMessage: String? = null,
    /** Set while camera frames cannot be analysed. */
    val scannerError: String? = null,
    val isDecodingImage: Boolean = false,
    val amountNotice: String? = null,
    val formError: String? = null,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
)

sealed interface QrScanIntent {
    /** Result of one analysed camera frame; [rawValues] is empty when no code is in view. */
    data class FrameScanned(val rawValues: List<String>) : QrScanIntent
    data class FrameFailed(val failure: QrDecodeFailure) : QrScanIntent
    data class ImagePicked(val imageUri: String) : QrScanIntent
    data object DismissScanMessage : QrScanIntent

    data class ChangeDraft(val draft: TransactionDraft) : QrScanIntent
    data object CopyAccountNumber : QrScanIntent
    data object Save : QrScanIntent
    data object ScanAnother : QrScanIntent
}

sealed interface QrScanEffect {
    data class CopyToClipboard(val text: String) : QrScanEffect
}

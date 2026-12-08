package com.example.student_wallet.feature.scanner.qr

/** Why a camera frame or a picture could not be searched for QR codes. */
enum class QrDecodeFailure(val message: String) {
    MODEL_NOT_READY(
        "Bộ nhận diện mã QR đang được tải từ Google Play. " +
            "Hãy kết nối mạng, đợi một lát rồi thử lại.",
    ),
    UNREADABLE_IMAGE("Không đọc được ảnh đã chọn."),
    SCANNER_ERROR("Không nhận diện được mã QR. Hãy thử lại."),
}

class QrDecodeException(
    val failure: QrDecodeFailure,
    cause: Throwable? = null,
) : Exception(failure.message, cause)

/** Reads QR codes from a picture chosen by the user. */
interface QrImageDecoder {

    /**
     * @return the raw text of every QR code in the picture, empty when there is none.
     * @throws QrDecodeException when the picture cannot be read or scanned.
     */
    suspend fun decode(imageUri: String): List<String>
}

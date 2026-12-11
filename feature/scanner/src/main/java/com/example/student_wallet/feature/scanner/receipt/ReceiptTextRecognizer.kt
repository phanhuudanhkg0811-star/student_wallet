package com.example.student_wallet.feature.scanner.receipt

/** Reads the text printed on a receipt picture. */
interface ReceiptTextRecognizer {

    /**
     * @throws OcrModelUnavailableException while the recognition model is not on the device yet.
     * Any other exception means the picture could not be processed.
     */
    suspend fun recognize(imagePath: String): List<RecognizedLine>
}

class OcrModelUnavailableException(cause: Throwable? = null) :
    Exception("Text recognition model is not available", cause)

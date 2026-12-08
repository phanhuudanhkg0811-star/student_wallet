package com.example.student_wallet.core.domain.payment.qr

/**
 * QR Code Model 2 encoder (ISO/IEC 18004): a single byte mode segment holding UTF-8 text,
 * error correction level M, versions 1 to 40.
 */
object QrEncoder {

    /**
     * Encodes [text] into the smallest symbol that can hold it.
     *
     * @throws IllegalArgumentException if the text does not fit even in version 40.
     */
    fun encode(text: String): QrMatrix = encodeBytes(text.encodeToByteArray())

    /** [forcedMask] replaces the penalty based mask choice, so that output can be compared. */
    internal fun encodeBytes(payload: ByteArray, forcedMask: Int? = null): QrMatrix {
        val version = requireNotNull(QrCodewords.smallestVersion(payload.size)) {
            "Data too long for a QR code: ${payload.size} bytes"
        }
        val symbol = QrSymbol(version)
        val data = QrCodewords.dataCodewords(payload, version)
        symbol.placeCodewords(QrCodewords.addErrorCorrection(data, version))

        val mask = forcedMask ?: (0 until QrSpec.MASK_COUNT).minBy { candidate ->
            symbol.penaltyWithMask(candidate)
        }
        symbol.applyMask(mask)
        symbol.drawFormatBits(mask)
        return symbol.toMatrix()
    }
}

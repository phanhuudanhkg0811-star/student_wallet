package com.example.student_wallet.core.domain.payment

import java.math.BigDecimal

enum class PaymentQrSource {
    VIETQR,
    MOMO,

    /** A valid EMVCo merchant QR that does not carry a VietQR bank account. */
    EMVCO,
}

/** Payment information read from a QR code. Missing values are null. */
data class PaymentQr(
    val source: PaymentQrSource,
    val bankBin: String? = null,
    /** Bank account number, card number, or the phone number of a MoMo wallet. */
    val accountNumber: String? = null,
    val amount: Long? = null,
    val content: String? = null,
    val recipientName: String? = null,
)

sealed interface PaymentQrResult {
    data class Success(val payment: PaymentQr) : PaymentQrResult

    /** The code looks like a payment QR but its checksum does not match, so it is not trusted. */
    data object ChecksumMismatch : PaymentQrResult

    data object Unsupported : PaymentQrResult
}

object PaymentQrParser {

    private const val EMVCO_PREFIX = "000201"
    private const val CRC_VALUE_LENGTH = 4
    private const val MOMO_PREFIX = "2|99|"
    private const val MOMO_WALLET_BIN = "970454"
    private const val MOMO_WALLET_ACCOUNT_PREFIX = "99MM"

    fun parse(raw: String): PaymentQrResult {
        val payload = raw.trim()
        return when {
            payload.startsWith(MOMO_PREFIX) -> parseMomo(payload)
            payload.startsWith(EMVCO_PREFIX) -> parseEmvco(payload)
            else -> PaymentQrResult.Unsupported
        }
    }

    /** Personal MoMo code: `2|99|phone|name|email|0|0|amount|note|...`. It has no checksum. */
    private fun parseMomo(payload: String): PaymentQrResult {
        val parts = payload.split('|').map { it.trim() }
        val phone = parts.getOrNull(2).orEmpty()
        if (phone.isEmpty() || !phone.all { it.isDigit() }) return PaymentQrResult.Unsupported
        return PaymentQrResult.Success(
            PaymentQr(
                source = PaymentQrSource.MOMO,
                accountNumber = phone,
                recipientName = parts.getOrNull(3)?.takeIf { it.isNotEmpty() },
                amount = parts.getOrNull(7)?.let(::parseAmount),
                content = parts.getOrNull(8)?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    private fun parseEmvco(payload: String): PaymentQrResult {
        val fields = EmvcoTlv.decode(payload) ?: return PaymentQrResult.Unsupported
        val checksum = fields.lastOrNull()
            ?.takeIf { it.tag == "63" && it.value.length == CRC_VALUE_LENGTH }
            ?: return PaymentQrResult.ChecksumMismatch
        val expected = Crc16.ccittFalseHex(payload.dropLast(CRC_VALUE_LENGTH))
        if (!checksum.value.equals(expected, ignoreCase = true)) {
            return PaymentQrResult.ChecksumMismatch
        }

        val vietQrAccount = fields.valueOf(VietQrSpec.TAG_VIETQR_ACCOUNT)
            ?.let(EmvcoTlv::decode)
            ?.takeIf { it.valueOf("00") == VietQrSpec.NAPAS_GUID }
        val beneficiary = vietQrAccount?.valueOf("01")?.let(EmvcoTlv::decode)
        val bankBin = beneficiary?.valueOf("00")
        val accountNumber = beneficiary?.valueOf("01")

        val source = when {
            accountNumber == null -> PaymentQrSource.EMVCO
            bankBin == MOMO_WALLET_BIN && accountNumber.startsWith(MOMO_WALLET_ACCOUNT_PREFIX) ->
                PaymentQrSource.MOMO
            else -> PaymentQrSource.VIETQR
        }
        val additionalData = fields.valueOf("62")?.let(EmvcoTlv::decode)

        return PaymentQrResult.Success(
            PaymentQr(
                source = source,
                bankBin = bankBin,
                accountNumber = accountNumber,
                amount = fields.valueOf("54")?.let(::parseAmount),
                content = additionalData?.valueOf("08")?.takeIf { it.isNotBlank() },
                recipientName = fields.valueOf("59")?.takeIf { it.isNotBlank() },
            ),
        )
    }

    /** Whole VND; "50000" and "50000.00" are accepted, zero, negative and junk values are not. */
    private fun parseAmount(text: String): Long? =
        text.trim().toBigDecimalOrNull()
            ?.takeIf { it > BigDecimal.ZERO && it <= BigDecimal.valueOf(VietQrBuilder.MAX_AMOUNT) }
            ?.toLong()
            ?.takeIf { it > 0L }
}

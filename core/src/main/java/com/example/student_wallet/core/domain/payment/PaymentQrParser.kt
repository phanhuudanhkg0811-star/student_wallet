package com.example.student_wallet.core.domain.payment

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
    val currency: String? = VietQrSpec.CURRENCY_VND,
    val invalidAmount: Boolean = false,
    /** NAPAS service of a VietQR code. Only [ACCOUNT_TRANSFER] pays into a bank account. */
    val service: String? = null,
    /** True for a reusable code, false for a one-time code, null when the code does not say. */
    val isStatic: Boolean? = null,
    /** The code carries transfer content, a bill number or any other merchant reference. */
    val hasReference: Boolean = false,
) {
    companion object {
        const val ACCOUNT_TRANSFER = VietQrSpec.SERVICE_TO_ACCOUNT
        const val CARD_TRANSFER = "QRIBFTTC"
    }
}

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
        val rawAmount = parts.getOrNull(7).orEmpty()
        val amount = parseAmount(rawAmount)
        return PaymentQrResult.Success(
            PaymentQr(
                source = PaymentQrSource.MOMO,
                accountNumber = phone,
                recipientName = parts.getOrNull(3)?.takeIf { it.isNotEmpty() },
                amount = amount,
                invalidAmount = rawAmount.isNotBlank() && rawAmount != "0" && amount == null,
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
        if (fields.count { it.tag == "53" } > 1 || fields.count { it.tag == "54" } > 1) {
            return PaymentQrResult.Unsupported
        }
        val currency = fields.valueOf("53")
        val rawAmount = fields.valueOf("54")
        val amount = rawAmount?.let {
            parseAmount(it, allowGrouping = source == PaymentQrSource.VIETQR && currency == VietQrSpec.CURRENCY_VND)
        }
        val rawAdditionalData = fields.valueOf("62")
        val additionalData = rawAdditionalData?.let(EmvcoTlv::decode)

        return PaymentQrResult.Success(
            PaymentQr(
                source = source,
                bankBin = bankBin,
                accountNumber = accountNumber,
                amount = amount.takeIf { currency == VietQrSpec.CURRENCY_VND },
                currency = currency,
                invalidAmount = rawAmount != null && amount == null,
                content = additionalData?.valueOf("08")?.takeIf { it.isNotBlank() },
                recipientName = fields.valueOf("59")?.takeIf { it.isNotBlank() },
                service = vietQrAccount?.valueOf("02"),
                isStatic = when (fields.valueOf("01")) {
                    "11" -> true
                    "12" -> false
                    else -> null
                },
                // Unreadable data and private templates (80 to 99) may identify an order as well.
                hasReference = !rawAdditionalData.isNullOrEmpty() || fields.any { it.tag in "80".."99" },
            ),
        )
    }

    /** Whole VND; "50000" and "50000.00" are accepted, zero, negative and junk values are not. */
    private val wholeAmount = Regex("""[0-9]+(?:\.0{1,2})?""")

    // Some bank apps put grouped whole dong (e.g. "30,000") in VietQR tag 54.
    private val groupedVnd = Regex("""[1-9][0-9]{0,2}(?:,[0-9]{3}){1,3}""")

    private fun parseAmount(text: String, allowGrouping: Boolean = false): Long? {
        val value = text.trim()
        val digits = when {
            wholeAmount.matches(value) -> value.substringBefore('.')
            allowGrouping && groupedVnd.matches(value) -> value.replace(",", "")
            else -> return null
        }
        return digits.toLongOrNull()?.takeIf { it in 1..VietQrBuilder.MAX_AMOUNT }
    }
}

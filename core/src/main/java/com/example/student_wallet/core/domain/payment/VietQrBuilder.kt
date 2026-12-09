package com.example.student_wallet.core.domain.payment

/** Information needed to ask someone to transfer money to a bank account. */
data class VietQrRequest(
    val bankBin: String,
    val accountNumber: String,
    /** Amount in VND; null lets the payer type it. */
    val amount: Long? = null,
    val content: String = "",
    val accountName: String = "",
)

/** Builds NAPAS VietQR account-transfer payloads on top of the EMVCo QR format. */
object VietQrBuilder {

    const val MAX_CONTENT_LENGTH = 25
    const val MAX_NAME_LENGTH = 25
    const val MAX_AMOUNT = 999_999_999_999L

    private val bankBinPattern = Regex("[0-9]{6}")
    private val accountPattern = Regex("[0-9A-Za-z]{4,19}")

    fun isValidBankBin(bin: String): Boolean = bankBinPattern.matches(bin)

    fun isValidAccountNumber(accountNumber: String): Boolean = accountPattern.matches(accountNumber)

    /**
     * Returns the text to render as a QR code. Vietnamese accents are removed from the name and
     * content, and both are cut to the length banks accept.
     *
     * @throws IllegalArgumentException when the bank, account number or amount is invalid.
     */
    fun build(request: VietQrRequest): String {
        require(isValidBankBin(request.bankBin)) { "Invalid bank BIN" }
        require(isValidAccountNumber(request.accountNumber)) { "Invalid account number" }
        val amount = request.amount
        require(amount == null || amount in 1..MAX_AMOUNT) { "Invalid amount" }

        val beneficiary = EmvcoTlv.encode(
            listOf(
                TlvField("00", request.bankBin),
                TlvField("01", request.accountNumber),
            ),
        )
        val merchantAccount = EmvcoTlv.encode(
            listOf(
                TlvField("00", VietQrSpec.NAPAS_GUID),
                TlvField("01", beneficiary),
                TlvField("02", VietQrSpec.SERVICE_TO_ACCOUNT),
            ),
        )
        val name = VietnameseText.toQrSafeText(request.accountName, MAX_NAME_LENGTH)
        val content = VietnameseText.toQrSafeText(request.content, MAX_CONTENT_LENGTH)

        val fields = buildList {
            add(TlvField("00", "01"))
            add(TlvField("01", if (amount == null) "11" else "12"))
            add(TlvField(VietQrSpec.TAG_VIETQR_ACCOUNT, merchantAccount))
            add(TlvField("53", VietQrSpec.CURRENCY_VND))
            if (amount != null) add(TlvField("54", amount.toString()))
            add(TlvField("58", "VN"))
            if (name.isNotEmpty()) add(TlvField("59", name))
            if (content.isNotEmpty()) {
                add(TlvField("62", EmvcoTlv.encode(listOf(TlvField("08", content)))))
            }
        }
        val unsigned = EmvcoTlv.encode(fields) + VietQrSpec.CRC_HEADER
        return unsigned + Crc16.ccittFalseHex(unsigned)
    }
}

internal object VietQrSpec {
    const val NAPAS_GUID = "A000000727"
    const val SERVICE_TO_ACCOUNT = "QRIBFTTA"
    const val TAG_VIETQR_ACCOUNT = "38"
    const val CURRENCY_VND = "704"
    const val CRC_HEADER = "6304"
}

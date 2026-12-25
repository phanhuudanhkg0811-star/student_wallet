package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.PaymentCodes
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.core.domain.payment.VietQrRequest
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.core.domain.payment.VietnameseText

data class AccountForm(
    val bankBin: String? = null,
    val accountNumber: String = "",
    val holderName: String = "",
)

data class RequestForm(
    val debtorName: String = "",
    val amountText: String = "",
    val content: String = "",
    val recordInWallet: Boolean = true,
)

enum class AccountError(val message: String) {
    MISSING_BANK("Hãy chọn ngân hàng."),
    INVALID_ACCOUNT_NUMBER("Số tài khoản gồm 4 đến 19 chữ số hoặc chữ cái không dấu."),
    MISSING_HOLDER_NAME("Hãy nhập tên chủ tài khoản."),
}

enum class RequestError(val message: String) {
    MISSING_DEBTOR("Hãy nhập tên người nợ."),
    EXTRA_CODE("Hãy bỏ mã SW trong ghi chú. Ví tự tạo mã riêng cho khoản này."),
    INVALID_AMOUNT("Số tiền phải lớn hơn 0 và không quá 999.999.999.999 đ."),
}

/** Input rules for the receiving account and repayment requests. */
object DebtForms {

    const val MAX_ACCOUNT_LENGTH = 19
    const val MAX_NAME_INPUT_LENGTH = 60
    const val MAX_CONTENT_INPUT_LENGTH = 100

    // Reserve the reference and the separating space before truncating the optional note.
    fun notePreview(content: String): String = VietnameseText.toQrSafeText(
        content, VietQrBuilder.MAX_CONTENT_LENGTH - PaymentCodes.LENGTH - 1,
    )

    fun sanitizeAccountNumber(input: String): String =
        input.filterNot { it.isWhitespace() || it == '-' }

    fun sanitizeAmountText(input: String): String {
        val number = input.trim().removeSuffix("đ").trimEnd()
        if (number.all { it in '0'..'9' }) return number.trimStart('0')
        return if (number.matches(Regex("""0*[0-9]{1,3}([., ])[0-9]{3}(?:\1[0-9]{3})*"""))) {
            number.filter(Char::isDigit).trimStart('0')
        } else input
    }

    fun parseAmount(amountText: String): Long? =
        amountText.takeIf { text -> text.all { it in '0'..'9' } }?.toLongOrNull()?.takeIf { it in 1..VietQrBuilder.MAX_AMOUNT }

    /** A new request with what another screen already knows. Null when nothing of it can be used. */
    fun prefill(amount: String?, content: String?): RequestForm? = RequestForm(
        amountText = amount?.takeIf { it.isNotEmpty() }?.let(::parseAmount)?.toString().orEmpty(),
        content = content.orEmpty().filterNot(Char::isISOControl).trim().take(MAX_CONTENT_INPUT_LENGTH).trim(),
    ).takeIf { it != RequestForm() }

    /** The transfer content exactly as it is written into the QR code. */
    fun qrContent(content: String): String =
        VietnameseText.toQrSafeText(content, VietQrBuilder.MAX_CONTENT_LENGTH)

    /** The account holder name exactly as it is written into the QR code. */
    fun qrName(holderName: String): String =
        VietnameseText.toQrSafeText(holderName, VietQrBuilder.MAX_NAME_LENGTH)

    fun isContentShortened(content: String): Boolean =
        VietnameseText.toQrSafeText(content, Int.MAX_VALUE).length > VietQrBuilder.MAX_CONTENT_LENGTH

    fun validate(form: AccountForm): AccountError? {
        val bin = form.bankBin
        return when {
            bin == null || !VietQrBuilder.isValidBankBin(bin) || VietnamBanks.findByBin(bin) == null ->
                AccountError.MISSING_BANK
            !VietQrBuilder.isValidAccountNumber(form.accountNumber.trim()) ->
                AccountError.INVALID_ACCOUNT_NUMBER
            qrName(form.holderName).isEmpty() -> AccountError.MISSING_HOLDER_NAME
            else -> null
        }
    }

    /** Returns null while [validate] still reports an error. */
    fun toAccount(form: AccountForm): ReceivingAccount? {
        if (validate(form) != null) return null
        return ReceivingAccount(
            bankBin = form.bankBin ?: return null,
            accountNumber = form.accountNumber.trim(),
            holderName = form.holderName.trim(),
        )
    }

    fun toForm(account: ReceivingAccount): AccountForm = AccountForm(
        bankBin = account.bankBin,
        accountNumber = account.accountNumber,
        holderName = account.holderName,
    )

    fun validate(form: RequestForm): RequestError? = when {
        form.debtorName.isBlank() -> RequestError.MISSING_DEBTOR
        parseAmount(form.amountText) == null -> RequestError.INVALID_AMOUNT
        PaymentCodes.extract(notePreview(form.content)) != null -> RequestError.EXTRA_CODE
        else -> null
    }

    /** Returns null while [validate] still reports an error. */
    fun toRequest(
        form: RequestForm,
        account: ReceivingAccount,
        id: String,
        createdAtEpochMillis: Long,
    ): RepaymentRequest? {
        if (validate(form) != null) return null
        return RepaymentRequest(
            id = id,
            debtorName = form.debtorName.trim(),
            amount = parseAmount(form.amountText) ?: return null,
            content = form.content.trim(),
            account = account,
            createdAtEpochMillis = createdAtEpochMillis,
        )
    }

    /** Text to render as the personal VietQR, or null when the stored details cannot form one. */
    fun payload(request: RepaymentRequest): String? {
        val account = request.account
        val valid = VietQrBuilder.isValidBankBin(account.bankBin) &&
            VietQrBuilder.isValidAccountNumber(account.accountNumber) &&
            request.amount in 1..VietQrBuilder.MAX_AMOUNT
        if (!valid) return null
        return VietQrBuilder.build(
            VietQrRequest(
                bankBin = account.bankBin,
                accountNumber = account.accountNumber,
                amount = request.amount,
                content = request.transferContent,
                accountName = account.holderName,
            ),
        )
    }
}

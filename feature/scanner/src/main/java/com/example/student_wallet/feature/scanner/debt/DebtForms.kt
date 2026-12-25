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
    /** Text of the name field. It may still hold a name that was not added to [names]. */
    val debtorName: String = "",
    val amountText: String = "",
    val content: String = "",
    val recordInWallet: Boolean = true,
    val names: List<String> = emptyList(),
    /** The amount is a bill to share instead of what each person owes. */
    val split: Boolean = false,
    val includeMe: Boolean = true,
)

/** What one person pays. The rest is either the user's own share or a few thousand dong lost to rounding. */
data class Shares(val each: Long, val mine: Long)

/** The user's own code, shown to someone standing next to them. */
data class MyCode(val amountText: String = "")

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
    const val MAX_PEOPLE = 30
    private const val ROUND_TO = 1_000L

    /** Sharing a bill is the usual reason to ask, so a form opened by hand starts there. */
    val newForm = RequestForm(split = true)

    fun splitNames(text: String): List<String> =
        text.split(',', ';', '\n').map { it.trim().take(MAX_NAME_INPUT_LENGTH) }.filter { it.isNotEmpty() }

    /** Everyone the form asks, including a name that is still being typed. */
    fun people(form: RequestForm): List<String> =
        (form.names + splitNames(form.debtorName)).distinctBy { it.lowercase() }.take(MAX_PEOPLE)

    /**
     * The form after the name field changed to [text]. Only names in front of a separator are finished. The keyboard may
     * still send the old text with the next letter, so what follows the separator always stays in the field.
     */
    fun typeName(form: RequestForm, text: String): RequestForm {
        val cut = text.indexOfLast { it == ',' || it == ';' || it == '\n' }
        if (cut < 0) return form.copy(debtorName = text.take(MAX_NAME_INPUT_LENGTH))
        return form.copy(
            names = people(form.copy(debtorName = text.take(cut))),
            debtorName = text.drop(cut + 1).trimStart().take(MAX_NAME_INPUT_LENGTH),
        )
    }

    /** Adds a suggested name. It completes what was typed when that is its beginning. */
    fun pickName(form: RequestForm, name: String): RequestForm {
        val typed = form.debtorName.trim()
        val kept = if (name.startsWith(typed, ignoreCase = true)) "" else typed
        return form.copy(names = people(form.copy(debtorName = "$kept,$name")), debtorName = "")
    }

    /** Null while the amount or the people are missing, or nothing is left to share. */
    fun shares(form: RequestForm): Shares? {
        val amount = parseAmount(form.amountText) ?: return null
        val people = people(form).size
        if (people == 0) return null
        if (!form.split) return Shares(amount, 0)
        val exact = amount / (people + if (form.includeMe) 1 else 0)
        val each = if (exact >= ROUND_TO) exact / ROUND_TO * ROUND_TO else exact
        return if (each == 0L) null else Shares(each, amount - each * people)
    }

    /** One request per person, so every transfer can be told apart. Empty while [validate] reports an error. */
    fun toRequests(
        form: RequestForm, account: ReceivingAccount, createdAtEpochMillis: Long, newId: () -> String,
    ): List<RepaymentRequest> {
        if (validate(form) != null) return emptyList()
        val each = shares(form)?.each ?: return emptyList()
        return people(form).mapNotNull { name ->
            toRequest(
                RequestForm(name, each.toString(), form.content), account, newId(), createdAtEpochMillis,
            )?.copy(recordInWallet = form.recordInWallet)
        }
    }

    /** Text of the user's own code. Without an amount the payer types it. */
    fun payload(account: ReceivingAccount, code: MyCode): String? = try {
        VietQrBuilder.build(
            VietQrRequest(account.bankBin, account.accountNumber, parseAmount(code.amountText), accountName = account.holderName),
        )
    } catch (_: IllegalArgumentException) {
        null
    }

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
        people(form).isEmpty() -> RequestError.MISSING_DEBTOR
        shares(form) == null -> RequestError.INVALID_AMOUNT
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

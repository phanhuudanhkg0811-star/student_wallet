package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.PaymentCodes
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrParser
import com.example.student_wallet.core.domain.payment.PaymentQrResult
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.core.domain.payment.VietQrRequest
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.core.domain.payment.VietnameseText

data class AccountForm(
    val bankBin: String? = null,
    val accountNumber: String = "",
    val holderName: String = "",
)

/** Someone on the form. [amount] is null until it is changed by hand, so it follows the common share. */
data class Payer(
    val name: String,
    val amount: Long? = null,
    /** What is missing from the common share was handed over in cash. */
    val inCash: Boolean = false,
    /** What this person paid last time, when an earlier collection is repeated. */
    val before: Long? = null,
)

data class RequestForm(
    val amountText: String = "",
    val content: String = "",
    val people: List<Payer> = emptyList(),
    /** Text of the name field. Nobody in it is asked before being added to [people]. */
    val typing: String = "",
    val recordInWallet: Boolean = true,
    /** The amount is a bill to share instead of what each person owes. */
    val split: Boolean = false,
    val includeMe: Boolean = true,
    /** Title of the collection this one repeats. */
    val copiedFrom: String? = null,
)

/** What one person pays by code. [change] is the difference from the common share. */
data class Share(val payer: Payer, val amount: Long, val change: Long) {
    val cash: Long get() = if (payer.inCash && change < 0) -change else 0
}

/** Changing one person never moves the [bill] or anybody else. */
data class Shares(val bill: Long, val each: Long, val mine: Long, val rows: List<Share>) {
    val byCode: Long get() = rows.sumOf { it.amount }
    val cash: Long get() = rows.sumOf { it.cash }

    /** Below zero when part of the bill is given up, above it when more than the bill is collected. */
    val outside: Long get() = rows.sumOf { it.change } + cash
}

/** Names that just joined the form, and the ones that were already on it. */
data class NamesAdded(val form: RequestForm, val added: List<String>, val known: List<String>)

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
    UNFINISHED_NAME("Bấm Thêm để đưa tên đang gõ vào danh sách."),
    INVALID_AMOUNT("Số tiền phải lớn hơn 0 và không quá 999.999.999.999 đ."),
}

/** Input rules for the receiving account and repayment requests. */
object DebtForms {

    const val MAX_ACCOUNT_LENGTH = 19
    const val MAX_NAME_INPUT_LENGTH = 60
    const val MAX_CONTENT_INPUT_LENGTH = 100
    const val MAX_PEOPLE = 30
    private const val ROUND_TO = 1_000L

    /** One tap on the buttons beside an amount. */
    const val STEP = 10_000L

    /** Sharing a bill is the usual reason to ask, so a form opened by hand starts there. */
    val newForm = RequestForm(split = true)

    fun splitNames(text: String): List<String> =
        text.split(',', ';', '\n').map { it.trim().take(MAX_NAME_INPUT_LENGTH) }.filter { it.isNotEmpty() }

    /** Puts one name, or several split by commas, on the form. */
    fun add(form: RequestForm, text: String): NamesAdded {
        val names = splitNames(text).distinctBy { it.lowercase() }
        val (known, fresh) = names.partition { name -> form.people.any { it.name.equals(name, ignoreCase = true) } }
        val added = fresh.take(MAX_PEOPLE - form.people.size)
        return NamesAdded(form.copy(people = form.people + added.map { Payer(it) }), added, known)
    }

    /** An amount equal to the common share follows it again. */
    fun setAmount(form: RequestForm, name: String, amount: Long): RequestForm {
        val each = shares(form).each
        return form.change(name) {
            it.copy(amount = amount.coerceIn(0, VietQrBuilder.MAX_AMOUNT).takeIf { own -> own != each || it.before != null })
        }
    }

    fun RequestForm.change(name: String, transform: (Payer) -> Payer) =
        copy(people = people.map { if (it.name == name) transform(it) else it })

    fun shares(form: RequestForm): Shares {
        val amount = parseAmount(form.amountText) ?: 0
        val count = form.people.size
        val each = if (form.split && count > 0) {
            val exact = amount / (count + if (form.includeMe) 1 else 0)
            if (exact >= ROUND_TO) exact / ROUND_TO * ROUND_TO else exact
        } else amount
        val rows = form.people.map { payer ->
            val own = payer.amount ?: each
            Share(payer, own, if (each > 0) own - each else 0)
        }
        return Shares(amount, each, if (form.split) amount - each * count else 0, rows)
    }

    /**
     * One request per person, so every transfer can be told apart. Cash gets its own request, which is recorded and taken
     * back on its own. Empty while [validate] reports an error.
     */
    fun toRequests(
        form: RequestForm, account: ReceivingAccount, createdAtEpochMillis: Long, newId: () -> String,
    ): List<RepaymentRequest> {
        if (validate(form) != null) return emptyList()
        val made = shares(form).rows.flatMap { row ->
            fun ask(amount: Long, cash: Boolean) = RepaymentRequest(
                id = newId(), debtorName = row.payer.name, amount = amount, content = form.content.trim(), account = account,
                createdAtEpochMillis = createdAtEpochMillis, recordInWallet = form.recordInWallet, byCash = cash,
            )
            listOfNotNull(
                if (row.amount > 0) ask(row.amount, cash = false) else null,
                if (row.cash > 0) ask(row.cash, cash = true) else null,
            )
        }
        return made.map { it.copy(groupId = made.first().id) }
    }

    /** The same people and amounts again, for something collected every month. */
    fun repeat(group: DebtGroup): RequestForm = RequestForm(
        content = group.title.take(MAX_CONTENT_INPUT_LENGTH),
        people = group.requests.groupBy { it.debtorName.lowercase() }.values.take(MAX_PEOPLE).map { rows ->
            val paid = rows.sumOf { it.amount }.coerceAtMost(VietQrBuilder.MAX_AMOUNT)
            Payer(rows.first().debtorName, paid, before = paid)
        },
        recordInWallet = group.requests.first().recordInWallet,
        copiedFrom = group.title,
    )

    /** The receiving account in a scanned code. Null for shops, wallets and codes that only pay into a card. */
    fun accountFrom(code: String): AccountForm? {
        val payment = (PaymentQrParser.parse(code) as? PaymentQrResult.Success)?.payment ?: return null
        val form = AccountForm(
            bankBin = payment.bankBin,
            accountNumber = payment.accountNumber.orEmpty(),
            holderName = payment.recipientName.orEmpty().trim().take(MAX_NAME_INPUT_LENGTH),
        )
        val usable = payment.source == PaymentQrSource.VIETQR && payment.service in listOf(null, PaymentQr.ACCOUNT_TRANSFER)
        return form.takeIf { usable && validate(it) in listOf(null, AccountError.MISSING_HOLDER_NAME) }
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

    fun validate(form: RequestForm): RequestError? {
        val shares = shares(form)
        val needsAmount = form.split || form.amountText.isNotEmpty()
        return when {
            form.typing.isNotBlank() -> RequestError.UNFINISHED_NAME
            form.people.isEmpty() -> RequestError.MISSING_DEBTOR
            needsAmount && parseAmount(form.amountText) == null -> RequestError.INVALID_AMOUNT
            // Nothing is left to ask only when everything was handed over in cash.
            shares.rows.any { it.amount == 0L && it.cash == 0L || it.amount > VietQrBuilder.MAX_AMOUNT } -> RequestError.INVALID_AMOUNT
            PaymentCodes.extract(notePreview(form.content)) != null -> RequestError.EXTRA_CODE
            else -> null
        }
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

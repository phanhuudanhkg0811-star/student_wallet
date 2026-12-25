package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.payment.PaymentCodes
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrParser
import com.example.student_wallet.core.domain.payment.PaymentQrResult
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.core.domain.payment.VietQrRequest
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import java.security.SecureRandom

/** Reference the app adds to an empty transfer content, so one debit can be told from another. */
internal object ExpenseCodes {
    private val random = SecureRandom()

    fun create(): String = "SX%08X".format(random.nextInt())

    /** Two different codes in one text identify nothing. */
    fun extract(text: String): String? = PaymentCodes.extractExpense(text)
}

/** Why a scanned code cannot be handed to a bank app. Recording it by hand still works. */
enum class TransferBlock { NOT_AN_ACCOUNT, CARD, CURRENCY, AMOUNT, BANK }

internal fun transferBlock(payment: PaymentQr): TransferBlock? {
    val amount = payment.amount
    return when {
        payment.service == PaymentQr.CARD_TRANSFER -> TransferBlock.CARD
        payment.service != PaymentQr.ACCOUNT_TRANSFER -> TransferBlock.NOT_AN_ACCOUNT
        !VietQrBuilder.isValidAccountNumber(payment.accountNumber.orEmpty()) -> TransferBlock.NOT_AN_ACCOUNT
        payment.currency != "704" -> TransferBlock.CURRENCY
        payment.invalidAmount || (amount != null && amount !in 1..TransactionDrafts.MAX_AMOUNT) -> TransferBlock.AMOUNT
        PayBanks.receiverCode(payment.bankBin) == null -> TransferBlock.BANK
        else -> null
    }
}

/** Only a code without any content or reference may get the app's own code, because nobody reads the content then. */
internal fun canAddCode(payment: PaymentQr): Boolean =
    transferBlock(payment) == null && !payment.hasReference && payment.content == null

/**
 * The same payment as a new code with the amount and content in it. Null when a detail would get lost,
 * for example a reference in the scanned code or a content that is too long.
 */
internal fun transferQr(session: PaySession): String? {
    if (session.content == null && !session.codeAllowed) return null
    val text = try {
        VietQrBuilder.build(
            VietQrRequest(
                session.bankBin, session.accountNumber, session.amount, session.transferContent, session.recipientName.orEmpty(),
            ),
        )
    } catch (_: IllegalArgumentException) {
        return null
    }
    val read = (PaymentQrParser.parse(text) as? PaymentQrResult.Success)?.payment
    return text.takeIf {
        read?.accountNumber == session.accountNumber && read.bankBin == session.bankBin &&
            read.amount == session.amount && read.content.orEmpty() == session.transferContent
    }
}

/** Bank app the user pays from. [prefill] is what VietQR.io publishes for Android. */
internal data class PayBank(val id: String, val name: String, val bin: String, val prefill: Boolean)

internal object PayBanks {
    /** Offered in debug builds only, so the whole flow can be shown without a bank. */
    val demo = PayBank("demo", "Ngân hàng giả lập", "970422", prefill = true)

    val all = listOf(
        PayBank("mb", "MB Bank", "970422", prefill = true),
        PayBank("icb", "VietinBank iPay", "970415", prefill = true),
        PayBank("acb", "ACB ONE", "970416", prefill = true),
        PayBank("bidv", "BIDV SmartBanking", "970418", prefill = true),
        PayBank("ocb", "OCB OMNI", "970448", prefill = true),
        PayBank("vcb", "VCB Digibank", "970436", prefill = false),
        PayBank("tcb", "Techcombank Mobile", "970407", prefill = false),
        PayBank("tpb", "TPBank Mobile", "970423", prefill = false),
        PayBank("vpb", "VPBank NEO", "970432", prefill = false),
    )

    // Codes from api.vietqr.io/v2/banks, read on 24/12/2026. Banks without transfer support are left out.
    private val receivers = mapOf(
        "970436" to "vcb", "970415" to "icb", "970418" to "bidv", "970405" to "vba", "970422" to "mb",
        "970407" to "tcb", "970416" to "acb", "970432" to "vpb", "970423" to "tpb", "970403" to "stb",
        "970437" to "hdb", "970441" to "vib", "970443" to "shb", "970448" to "ocb", "970426" to "msb",
        "970431" to "eib", "970440" to "seab", "970449" to "lpb", "970454" to "vccb", "970429" to "scb",
        "970425" to "abb", "970428" to "nab", "970409" to "bab", "970412" to "pvcb", "970427" to "vab",
        "970452" to "klb", "970438" to "bvb", "970400" to "sgicb", "970419" to "ncb", "970424" to "shbvn",
        "970457" to "wvn", "546034" to "cake", "546035" to "ubank", "963388" to "timo",
        "971025" to "momo", "971101" to "zalopay",
    )

    fun find(id: String?): PayBank? = (all + demo).firstOrNull { it.id == id }

    fun receiverCode(bin: String?): String? = receivers[bin]
}

/** SePay checks start switched off and are enabled per bank after a real check. */
internal data class PayConfig(
    val vietQrEnabled: Boolean = false,
    /** HTTPS page of the project with a button back to the app. VietQR.io requires one, and it never proves a payment. */
    val returnUrl: String? = null,
    /** Bank apps that must not be opened, for example after the bank changes its link. */
    val disabledBanks: Set<String> = emptySet(),
    /** Banks whose money-out events were confirmed with a real account. SePay's documents disagree. */
    val verifiedBanks: Set<String> = emptySet(),
) {
    fun canReconcile(bankId: String?): Boolean = bankId in verifiedBanks && bankId !in disabledBanks

    companion object {
        const val RETURN_URL = "https://student-wallet-f22.student-wallet-f22.workers.dev/pay/return"
    }
}

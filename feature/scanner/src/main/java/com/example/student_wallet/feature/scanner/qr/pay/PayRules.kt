package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.payment.PaymentCodes
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrParser
import com.example.student_wallet.core.domain.payment.PaymentQrResult
import com.example.student_wallet.core.domain.payment.PaymentQrSource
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

private fun accountBlock(payment: PaymentQr): TransferBlock? {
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

/** With [byImage] the scanned code itself is handed over, so another app can read codes this one cannot fill in. */
internal fun transferBlock(payment: PaymentQr, byImage: Boolean = false): TransferBlock? {
    val block = accountBlock(payment)
    if (!byImage) return block
    val foreign = payment.currency != "704" && !isPhoneCode(payment)
    return when (block) {
        TransferBlock.NOT_AN_ACCOUNT, TransferBlock.CARD, TransferBlock.BANK -> when {
            foreign -> TransferBlock.CURRENCY
            payment.invalidAmount -> TransferBlock.AMOUNT
            else -> null
        }
        else -> block
    }
}

/** The older personal MoMo code. It carries a phone number, and only MoMo can read it. */
private fun isPhoneCode(payment: PaymentQr) = payment.source == PaymentQrSource.MOMO && payment.bankBin == null

/** Apps that can read the code of this payment. */
internal fun banksFor(session: PaySession, banks: List<PayBank>): List<PayBank> =
    if (session.imageOnly && session.original.orEmpty().startsWith("2|99|")) banks.filter { it.id == "momo" || it == PayBanks.demo }
    else banks

/** Only a code without any content or reference may get the app's own code, because nobody reads the content then. */
internal fun canAddCode(payment: PaymentQr): Boolean =
    accountBlock(payment) == null && !payment.hasReference && payment.content == null

/** The code another app scans: a new one with the amount and content in it, or the scanned one when a detail would get lost. */
internal fun transferQr(session: PaySession): String? = if (session.imageOnly) session.original else rebuiltQr(session) ?: session.original

private fun rebuiltQr(session: PaySession): String? {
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

/**
 * App the user pays from, a bank or a wallet. [prefill] is what VietQR.io publishes for Android. Package names were
 * checked on Google Play on 25/12/2026 and are repeated in the manifest, where Android asks for them.
 */
internal data class PayBank(val id: String, val name: String, val bin: String, val app: String, val prefill: Boolean = false)

internal object PayBanks {
    /** Offered in debug builds only, so the whole flow can be shown without a bank. */
    val demo = PayBank("demo", "Ngân hàng giả lập", "970422", app = "", prefill = true)

    val all = listOf(
        PayBank("mb", "MB Bank", "970422", "com.mbmobile", prefill = true),
        PayBank("icb", "VietinBank iPay", "970415", "com.vietinbank.ipay", prefill = true),
        PayBank("acb", "ACB ONE", "970416", "mobile.acb.com.vn", prefill = true),
        PayBank("bidv", "BIDV SmartBanking", "970418", "com.vnpay.bidv", prefill = true),
        PayBank("ocb", "OCB OMNI", "970448", "vn.com.ocb.awe", prefill = true),
        PayBank("vcb", "VCB Digibank", "970436", "com.VCB"),
        PayBank("tcb", "Techcombank Mobile", "970407", "vn.com.techcombank.bb.app"),
        PayBank("vba", "Agribank Plus", "970405", "com.vnpay.Agribank3g"),
        PayBank("tpb", "TPBank Mobile", "970423", "com.tpb.mb.gprsandroid"),
        PayBank("vpb", "VPBank NEO", "970432", "com.vnpay.vpbankonline"),
        PayBank("stb", "Sacombank Pay", "970403", "com.sacombank.ewallet"),
        PayBank("momo", "MoMo", "971025", "com.mservice.momotransfer"),
        PayBank("zalopay", "Zalopay", "971101", "vn.com.vng.zalopay"),
        PayBank("shopeepay", "ShopeePay", "", "com.beeasy.toppay"),
        PayBank("vtlmoney", "Viettel Money", "971005", "com.bplus.vtpay"),
        PayBank("vnptmoney", "VNPT Money", "971011", "vnptpay.vnptmedia.vnpt.com.vnptpay"),
        PayBank("vib", "MyVIB", "970441", "com.vib.myvib2"),
        PayBank("hdb", "HDBank", "970437", "com.vnpay.hdbank"),
        PayBank("shb", "SHB SAHA", "970443", "vn.shb.saha.mbanking"),
        PayBank("msb", "MSB mBank", "970426", "vn.com.msb.smartBanking"),
        PayBank("seab", "SeAMobile", "970440", "vn.com.seabank.mb1"),
        PayBank("lpb", "LPBank Plus", "970449", "vn.com.lpbank.digibank"),
        PayBank("eib", "Eximbank EDigi", "970431", "com.vnpay.EximBankOmni"),
        PayBank("nab", "Nam A Bank", "970428", "ops.namabank.com.vn"),
        PayBank("cake", "Cake", "546034", "xyz.be.cake"),
        PayBank("timo", "Timo", "963388", "io.lifestyle.plus"),
        PayBank("scb", "SCB Mobile Banking", "970429", "com.vnpay.SCB"),
        PayBank("abb", "ABBank", "970425", "vn.abbank.retail"),
        PayBank("pvcb", "PVConnect", "970412", "com.pvcombank.retail"),
        PayBank("klb", "KienlongBank Plus", "970452", "com.sunshine.ksbank"),
        PayBank("bab", "Bac A Bank", "970409", "com.bab.retailUAT"),
        PayBank("vccb", "BVBank Digimi", "970454", "vn.banvietbank.mobilebanking"),
        PayBank("ncb", "NCB iziMobile", "970419", "com.ncb.bank"),
        PayBank("shbvn", "Shinhan SOL", "970424", "com.shinhan.global.vn.bank"),
        PayBank("vab", "VietABank", "970427", "com.vn.vietaomni"),
        PayBank("bvb", "BAOVIET Smart", "970438", "com.vnpay.bvbank"),
        PayBank("wvn", "Woori WON", "970457", "vn.com.woori.smart"),
        PayBank("sgicb", "SAIGONBANK", "970400", "com.vnpay.sgbank"),
        PayBank("vietbank", "Vietbank Digital Plus", "970433", "com.vn.vietbankomni"),
        PayBank("pgb", "PGBank", "970430", "pgbankApp.pgbank.com.vn"),
        PayBank("mbv", "MBV Bank", "970414", "com.mbv.mobilebanking"),
        PayBank("vikki", "Vikki", "970406", "com.finx.vikki"),
        PayBank("coop", "Co-opBank", "970446", "com.vnpay.coopbank"),
        PayBank("gpb", "GPBank", "970408", "com.gpbank.app"),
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

    fun byApp(app: String?): PayBank? = all.firstOrNull { it.app == app }

    fun byBin(bin: String): PayBank? = all.firstOrNull { it.bin == bin }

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

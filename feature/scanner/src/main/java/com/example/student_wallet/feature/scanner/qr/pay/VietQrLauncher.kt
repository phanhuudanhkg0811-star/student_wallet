package com.example.student_wallet.feature.scanner.qr.pay

import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder

/** Builds links for the free VietQR.io page. Nothing here touches the network. */
internal object VietQrLink {
    private const val BASE = "https://dl.vietqr.io/pay"

    /** Null when the link would be incomplete. The page needs every field, content included. */
    fun prefilled(session: PaySession, bank: PayBank, returnUrl: String?): String? {
        val receiver = PayBanks.receiverCode(session.bankBin)
        if (!bank.prefill || receiver == null || session.transferContent.isBlank() || !isSafeReturn(returnUrl)) return null
        return link(
            "app" to bank.id,
            "ba" to "${session.accountNumber}@$receiver",
            "am" to session.amount.toString(),
            "tn" to session.transferContent,
            "url" to returnUrl!!,
        )
    }

    fun appOnly(bank: PayBank): String = link("app" to bank.id)

    private fun isSafeReturn(url: String?): Boolean = try {
        url != null && URI(url).let { it.scheme == "https" && it.host != null && it.rawQuery == null && it.rawUserInfo == null }
    } catch (_: URISyntaxException) {
        false
    }

    private fun link(vararg fields: Pair<String, String>) = fields.joinToString("&", "$BASE?") { (key, value) ->
        "$key=${URLEncoder.encode(value, "UTF-8").replace("+", "%20")}"
    }
}

/** Shows the public page in the user's browser, or leaves the user to open the bank app. */
internal class VietQrLauncher(
    private val config: PayConfig,
    private val now: () -> Long,
    /** Returns false when no app can show the address. */
    private val browse: (String) -> Boolean,
    /** Puts the account number on the clipboard for banks that cannot be filled in. */
    private val copy: (String) -> Unit = {},
) : BankLauncher {
    private val recent = ArrayDeque<Long>()

    override fun kind(session: PaySession, bank: PayBank): LaunchKind = when {
        !config.vietQrEnabled || bank.id in config.disabledBanks -> LaunchKind.MANUAL
        VietQrLink.prefilled(session, bank, config.returnUrl) != null -> LaunchKind.PREFILLED
        else -> LaunchKind.APP_ONLY
    }

    override fun open(session: PaySession, bank: PayBank): LaunchKind {
        val kind = kind(session, bank)
        if (kind == LaunchKind.MANUAL || !takeTurn()) return LaunchKind.MANUAL
        val link = VietQrLink.prefilled(session, bank, config.returnUrl).takeIf { kind == LaunchKind.PREFILLED }
        if (!browse(link ?: VietQrLink.appOnly(bank))) return LaunchKind.MANUAL
        if (link == null) copy(session.accountNumber)
        return kind
    }

    /** VietQR.io publishes 5 and 10 links per minute in different places. The lower one is used. */
    private fun takeTurn(): Boolean = synchronized(recent) {
        val start = now() - 60_000
        while (recent.isNotEmpty() && recent.first() <= start) recent.removeFirst()
        (recent.size < 5).also { if (it) recent.addLast(now()) }
    }
}

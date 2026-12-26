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
        if (session.imageOnly || !bank.prefill || receiver == null || session.transferContent.isBlank() || !isSafeReturn(returnUrl)) return null
        return link(
            "app" to bank.id,
            "ba" to "${session.accountNumber}@$receiver",
            "am" to session.amount.toString(),
            "tn" to session.transferContent,
            "url" to returnUrl!!,
        )
    }

    private fun isSafeReturn(url: String?): Boolean = try {
        url != null && URI(url).let { it.scheme == "https" && it.host != null && it.rawQuery == null && it.rawUserInfo == null }
    } catch (_: URISyntaxException) {
        false
    }

    private fun link(vararg fields: Pair<String, String>) = fields.joinToString("&", "$BASE?") { (key, value) ->
        "$key=${URLEncoder.encode(value, "UTF-8").replace("+", "%20")}"
    }
}

/** Apps on this phone, by package name. */
internal interface InstalledApps {
    fun has(app: String): Boolean
    fun open(app: String): Boolean
}

/** Fills in the form through VietQR.io where banks support it. Every other app is opened directly, without a website. */
internal class VietQrLauncher(
    private val config: PayConfig,
    private val now: () -> Long,
    private val apps: InstalledApps,
    /** Returns false when no app can show the address. */
    private val browse: (String) -> Boolean,
    /** Puts the account number on the clipboard for apps that cannot be filled in. */
    private val copy: (String) -> Unit = {},
    /** Saves a code to the gallery and returns whether it worked. Null when this Android version cannot. */
    private val saveImage: (suspend (String) -> Boolean)? = null,
) : BankLauncher {
    private val recent = ArrayDeque<Long>()

    override val savesImages get() = saveImage != null

    override fun installed() = banks.filter { apps.has(it.app) }.mapTo(mutableSetOf()) { it.id }

    override fun kind(session: PaySession, bank: PayBank): LaunchKind = when {
        bank.id in config.disabledBanks || !apps.has(bank.app) -> LaunchKind.MANUAL
        config.vietQrEnabled && VietQrLink.prefilled(session, bank, config.returnUrl) != null -> LaunchKind.PREFILLED
        saveImage != null && transferQr(session) != null -> LaunchKind.QR_IMAGE
        else -> LaunchKind.APP_ONLY
    }

    override suspend fun open(session: PaySession, bank: PayBank): LaunchKind = when (kind(session, bank)) {
        LaunchKind.MANUAL -> LaunchKind.MANUAL
        LaunchKind.PREFILLED -> {
            val link = VietQrLink.prefilled(session, bank, config.returnUrl)
            if (link != null && takeTurn() && browse(link)) LaunchKind.PREFILLED else openByImage(session, bank)
        }
        LaunchKind.QR_IMAGE, LaunchKind.APP_ONLY -> openByImage(session, bank)
    }

    override suspend fun openByImage(session: PaySession, bank: PayBank): LaunchKind {
        if (!apps.has(bank.app)) return LaunchKind.MANUAL
        val saved = transferQr(session)?.let { saveImage?.invoke(it) } == true
        if (session.accountNumber.isNotEmpty()) copy(session.accountNumber)
        return when {
            !apps.open(bank.app) -> LaunchKind.MANUAL
            saved -> LaunchKind.QR_IMAGE
            else -> LaunchKind.APP_ONLY
        }
    }

    /** VietQR.io publishes 5 and 10 links per minute in different places. The lower one is used. */
    private fun takeTurn(): Boolean = synchronized(recent) {
        val start = now() - 60_000
        while (recent.isNotEmpty() && recent.first() <= start) recent.removeFirst()
        (recent.size < 5).also { if (it) recent.addLast(now()) }
    }
}

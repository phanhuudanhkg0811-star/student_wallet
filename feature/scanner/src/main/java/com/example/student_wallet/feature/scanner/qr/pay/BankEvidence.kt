package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.feature.scanner.debt.PaymentServer
import com.example.student_wallet.feature.scanner.debt.ServerException
import java.io.IOException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/**
 * Debits from the paired SePay server and from bank notifications the user allowed. Either one works
 * alone. Only the server ties a debit to the app's code, so notifications stay suggestions.
 */
internal class BankEvidence(
    private val server: PaymentServer,
    private val inbox: PaymentNoticeInbox,
) : ExpenseEvidence {

    override val state = combine(server.bankBin, inbox.state) { bin, notices ->
        val banks = PayBanks.all.filter { it.bin == bin }.mapTo(mutableSetOf()) { it.id }
        EvidenceState(notices = notices.enabled && notices.connected, banks = banks, noticesRecord = notices.autoRecord)
    }

    override suspend fun register(session: PaySession) {
        reported(session)
    }

    override suspend fun find(session: PaySession): Evidence {
        val notices = notices()
        // A code that was never registered cannot be matched afterwards.
        if (!session.registered) return Evidence(notices)
        return try {
            Evidence(reported(session) + notices)
        } catch (_: EvidenceException) {
            Evidence(notices, offline = true)
        }
    }

    suspend fun notices(): List<DebitSignal> =
        inbox.state.first().debits.map { DebitSignal(SignalSource.NOTICE, it.fingerprint, it.amount, it.at, it.code, PayBanks.byApp(it.source)?.id, mentions = it.mentions) }

    override suspend fun finish(signals: List<DebitSignal>) {
        try {
            signals.filter { it.source == SignalSource.NOTICE }.forEach { inbox.finish(it.key) }
        } catch (_: IOException) {
            // The claim in Room already stops a second entry. The notification only stays listed.
        }
    }

    private suspend fun reported(session: PaySession): List<DebitSignal> {
        val code = session.code ?: throw EvidenceException()
        val bank = PayBanks.find(session.bankId) ?: throw EvidenceException()
        return try {
            server.expense(session.id, code, session.amount, bank.bin).map {
                DebitSignal(SignalSource.SEPAY, it.id.toString(), it.amount, it.at, code, bank.id, it.changed)
            }
        } catch (_: ServerException) {
            throw EvidenceException()
        }
    }
}

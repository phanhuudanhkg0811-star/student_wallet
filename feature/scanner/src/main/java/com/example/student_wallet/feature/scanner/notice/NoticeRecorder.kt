package com.example.student_wallet.feature.scanner.notice

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.debt.AlreadyPosted
import com.example.student_wallet.feature.scanner.debt.DebtIntent
import com.example.student_wallet.feature.scanner.debt.DebtPayments
import com.example.student_wallet.feature.scanner.debt.DebtStore
import com.example.student_wallet.feature.scanner.debt.IncomeChanged
import com.example.student_wallet.feature.scanner.debt.review
import com.example.student_wallet.feature.scanner.qr.pay.BankPayments
import com.example.student_wallet.feature.scanner.qr.pay.PayBanks
import com.example.student_wallet.feature.scanner.qr.pay.PayStatus
import com.example.student_wallet.feature.scanner.qr.pay.RecordSource
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen

/** What was just recorded without asking. */
internal data class AutoRecorded(val income: Boolean, val amount: String, val who: String)

/**
 * Records a payment the moment the bank's app reports it, also while no screen is open. Only an exact match counts: the code
 * this app made, the same amount, and the app of the bank that was used. Everything else keeps waiting for the user.
 */
internal class NoticeRecorder(
    private val inbox: PaymentNoticeInbox,
    private val debts: DebtStore,
    private val debtPayments: DebtPayments,
    private val payments: BankPayments,
    private val tell: (AutoRecorded) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun run() {
        // A payment can also start waiting after its notification was read.
        val waiting = combine(
            debts.data.map { data -> data.requests.filter { !it.isPaid }.mapNotNull { it.paymentCode }.toSet() },
            payments.data.map { data -> data.sessions.filter { it.open }.map { "${it.id}:${it.bankId.orEmpty()}" }.toSet() },
        ) { income, expenses -> income to expenses }
        combine(inbox.state, waiting) { state, (incomeCodes, sessionKeys) -> Triple(state, incomeCodes, sessionKeys) }
            .distinctUntilChanged()
            .retryWhen { cause, attempt ->
                if (cause is IOException && attempt < 5) {
                    delay(1_000L * (attempt + 1))
                    true
                } else {
                    false
                }
            }
            .collect { (state, codes, _) -> if (state.autoRecord && !state.unavailable) record(state, codes) }
    }

    private suspend fun record(state: PaymentInboxState, codes: Set<String>) {
        state.credits.map { it.code }.distinct().filter { it in codes }.forEach { code -> attempt { receive(state, code) } }
        payments.data.first().sessions.filter { session ->
            session.open && session.code != null && state.debits.any { it.code == session.code }
        }.forEach { session -> attempt { pay(session.id) } }
    }

    private suspend fun receive(state: PaymentInboxState, code: String) {
        val request = debts.data.first().requests.firstOrNull { it.paymentCode == code && !it.isPaid } ?: return
        val notice = request.review(state).exact ?: return
        val bank = PayBanks.byApp(notice.source) ?: return
        if (bank.bin != request.account.bankBin) return
        val recorded = debtPayments.setPaid(
            DebtIntent.SetPaid(
                id = request.id, paid = true, notificationId = notice.fingerprint, expectedTransactionId = request.walletTransactionId,
                recordInWallet = request.recordInWallet && request.amount <= TransactionDrafts.MAX_AMOUNT,
            ),
            now(),
        )
        if (recorded) tell(AutoRecorded(true, MoneyFormatter.format(request.amount), request.debtorName))
    }

    private suspend fun pay(id: String) {
        payments.check(id)
        val after = payments.data.first().find(id) ?: return
        if (after.status == PayStatus.RECORDED && after.recordedBy == RecordSource.NOTICE_AUTO) {
            tell(AutoRecorded(false, MoneyFormatter.format(after.amount), after.recipientName ?: after.categoryName))
        }
    }

    /** What cannot be recorded stays visible as a suggestion, so nothing is lost. */
    private suspend fun attempt(action: suspend () -> Unit) {
        try {
            action()
        } catch (_: IOException) {
        } catch (_: AlreadyPosted) {
        } catch (_: IncomeChanged) {
        }
    }
}

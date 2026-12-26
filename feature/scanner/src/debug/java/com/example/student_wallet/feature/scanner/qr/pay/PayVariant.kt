package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.student_wallet.core.domain.format.MoneyFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.koin.android.ext.koin.androidContext
import org.koin.compose.koinInject
import org.koin.dsl.module

/** Debug builds open the real bank apps too, and add a pretend bank for showing every outcome without money. */
internal val payVariantModule = module {
    single {
        PayConfig(
            vietQrEnabled = true, returnUrl = PayConfig.RETURN_URL,
            verifiedBanks = setOf("mb", "icb", PayBanks.demo.id),
        )
    }
    single { FakeBank(vietQrLauncher(androidContext(), get())) }
    single<BankLauncher> { get<FakeBank>() }
    single { BankEvidence(get(), get()) }
    single<ExpenseEvidence> { DemoEvidence(get(), get()) }
}

/** Only the pretend bank gets pretend answers, so they never mix with a real payment. */
internal class DemoEvidence(private val fake: FakeBank, private val real: BankEvidence) : ExpenseEvidence {
    override val state = real.state.map { it.copy(banks = it.banks + PayBanks.demo.id) }

    override suspend fun register(session: PaySession) =
        if (session.isDemo) fake.register() else real.register(session)

    override suspend fun find(session: PaySession) = if (session.isDemo) fake.find(session) else real.find(session)

    override suspend fun finish(signals: List<DebitSignal>) = real.finish(signals)
}

private val PaySession.isDemo get() = bankId == PayBanks.demo.id

internal class FakeBank(private val real: BankLauncher) : BankLauncher {
    override val banks = real.banks + PayBanks.demo
    override val savesImages get() = real.savesImages
    override fun installed() = real.installed() + PayBanks.demo.id
    val opened = MutableStateFlow<PaySession?>(null)
    private val signals = MutableStateFlow<Map<String, List<DebitSignal>>>(emptyMap())

    @Volatile var offline = false

    override fun kind(session: PaySession, bank: PayBank) = when {
        bank != PayBanks.demo -> real.kind(session, bank)
        session.transferContent.isNotBlank() -> LaunchKind.PREFILLED
        else -> LaunchKind.APP_ONLY
    }

    override suspend fun open(session: PaySession, bank: PayBank): LaunchKind {
        if (bank != PayBanks.demo) return real.open(session, bank)
        opened.value = session
        return kind(session, bank)
    }

    override suspend fun openByImage(session: PaySession, bank: PayBank) =
        if (bank == PayBanks.demo) open(session, bank) else real.openByImage(session, bank)

    fun register() {
        if (offline) throw EvidenceException()
    }

    fun find(session: PaySession) =
        if (offline) Evidence(offline = true) else Evidence(signals.value[session.id].orEmpty())

    fun debit(source: SignalSource, amount: Long, code: String?) {
        val session = opened.value ?: return
        val at = System.currentTimeMillis()
        val signal = DebitSignal(source, "demo-$at", amount, at, code, session.bankId)
        signals.update { it + (session.id to it[session.id].orEmpty() + signal) }
    }
}

@Composable
internal fun BankDemoHost(onReturn: () -> Unit) {
    val bank = koinInject<FakeBank>()
    val session = bank.opened.collectAsState().value ?: return
    fun leave(offline: Boolean = false, action: () -> Unit = {}) {
        bank.offline = offline
        action()
        bank.opened.value = null
        onReturn()
    }
    Dialog(onDismissRequest = { leave() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Ngân hàng giả lập", style = MaterialTheme.typography.headlineSmall)
                Text("Chỉ có trong bản thử. Không có tiền nào được chuyển.")
                Text(MoneyFormatter.format(session.amount), style = MaterialTheme.typography.headlineMedium)
                Text("Nội dung: ${session.transferContent.ifEmpty { "(trống)" }}")
                Button(
                    onClick = { leave { bank.debit(SignalSource.SEPAY, session.amount, session.code) } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("SePay báo tiền ra") }
                Choice("Chỉ có thông báo ngân hàng") { leave { bank.debit(SignalSource.NOTICE, session.amount, null) } }
                Choice("Tiền ra sai số tiền") { leave { bank.debit(SignalSource.SEPAY, session.amount + 1_000, session.code) } }
                Choice("Hai giao dịch cùng mã") {
                    leave {
                        bank.debit(SignalSource.SEPAY, session.amount, session.code)
                        Thread.sleep(2)
                        bank.debit(SignalSource.SEPAY, session.amount, session.code)
                    }
                }
                Choice("Mất mạng khi quay lại") { leave(offline = true) }
                Choice("Hủy, chưa chuyển") { leave() }
            }
        }
    }
}

@Composable
private fun Choice(label: String, onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label) }

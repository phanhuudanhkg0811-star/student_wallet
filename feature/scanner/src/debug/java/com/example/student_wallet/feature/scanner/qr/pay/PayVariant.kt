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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.debt.PaymentServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.koin.compose.koinInject
import org.koin.dsl.module

/** Debug builds open a pretend bank. Debits come from a paired server, or from the pretend bank without one. */
internal val payVariantModule = module {
    single { PayConfig(verifiedBanks = setOf("mb", "icb"), disabledBanks = setOf("vpb")) }
    single { FakeBank(get()) }
    single<BankLauncher> { get<FakeBank>() }
    single { BankEvidence(get(), get()) }
    single<ExpenseEvidence> { DemoEvidence(get(), get()) }
}

/** The paired server wins, so a local test never mixes real answers with pretend ones. */
internal class DemoEvidence(private val fake: FakeBank, private val real: BankEvidence) : ExpenseEvidence {
    override val state = real.state.map { if (it.banks.isEmpty()) FAKE else it }

    override suspend fun register(session: PaySession) =
        if (paired()) real.register(session) else fake.register()

    override suspend fun find(session: PaySession): Evidence {
        if (paired()) return real.find(session)
        val pretend = fake.find(session)
        return pretend.copy(signals = pretend.signals + real.notices())
    }

    override suspend fun finish(signals: List<DebitSignal>) = real.finish(signals)

    private suspend fun paired() = real.state.first().banks.isNotEmpty()

    private companion object {
        val FAKE = EvidenceState(available = true, banks = setOf("mb", "icb"))
    }
}

internal class FakeBank(private val config: PayConfig) : BankLauncher {
    val opened = MutableStateFlow<PaySession?>(null)
    private val signals = MutableStateFlow<Map<String, List<DebitSignal>>>(emptyMap())

    @Volatile var offline = false

    override fun kind(session: PaySession, bank: PayBank) = when {
        bank.id in config.disabledBanks -> LaunchKind.MANUAL
        bank.prefill && session.transferContent.isNotBlank() -> LaunchKind.PREFILLED
        else -> LaunchKind.APP_ONLY
    }

    override fun open(session: PaySession, bank: PayBank): LaunchKind {
        val kind = kind(session, bank)
        if (kind != LaunchKind.MANUAL) opened.value = session
        return kind
    }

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
    val server = koinInject<PaymentServer>()
    val host by remember(server) { server.host }.collectAsState(null)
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
                if (host != null) {
                    Text("Đang nối $host. Kết quả lấy từ máy chủ, hãy gửi webhook tiền ra mẫu rồi quay lại.")
                    Button(onClick = { leave() }, modifier = Modifier.fillMaxWidth()) { Text("Quay lại Ví") }
                    return@Column
                }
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

package com.example.student_wallet.feature.scanner.notice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.ui.sheetScroll
import com.example.student_wallet.feature.scanner.qr.pay.BankLauncher
import com.example.student_wallet.feature.scanner.qr.pay.PayBank
import com.example.student_wallet.feature.scanner.qr.pay.PayBanks
import java.io.IOException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Everything needed to notice money coming in or going out, in one place for both QR screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoticeSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val inbox = koinInject<PaymentNoticeInbox>()
    val launcher = koinInject<BankLauncher>()
    val state by inbox.state.collectAsStateWithLifecycle(PaymentInboxState())
    val banks = remember(launcher) { launcher.installed().mapNotNull(PayBanks::find).filter { it != PayBanks.demo }.sortedBy { it.name } }
    var allowed by remember { mutableStateOf(context.readsNotifications()) }
    LifecycleResumeEffect(inbox) {
        allowed = context.readsNotifications()
        inbox.reconnect()
        onPauseOrDispose { }
    }
    val scope = rememberCoroutineScope()
    fun save(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (_: IOException) {
                // The switch goes back to what is stored.
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        NoticeSteps(
            state, allowed, banks,
            onAllow = { context.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            onBank = { bank, on -> save { inbox.select(bank.app, on) } },
            onAuto = { on ->
                if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                save { inbox.setAutoRecord(on) }
            },
            onPhone = { context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
        )
    }
}

@Composable
internal fun NoticeSteps(
    state: PaymentInboxState,
    allowed: Boolean,
    banks: List<PayBank>,
    onAllow: () -> Unit,
    onBank: (PayBank, Boolean) -> Unit,
    onAuto: (Boolean) -> Unit,
    onPhone: () -> Unit,
) = Column(Modifier.sheetScroll().padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text(stringResource(R.string.scanner_ask_menu_notice), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.scanner_notice_intro), color = quiet)

    Step(stringResource(R.string.scanner_notice_step_allow))
    if (allowed) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CheckCircle, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.scanner_notice_allowed))
        }
        if (!state.connected) Text(stringResource(R.string.scanner_notice_not_connected), color = MaterialTheme.colorScheme.error)
    } else {
        OutlinedButton(onAllow, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.scanner_pay_notice_open)) }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Step(stringResource(R.string.scanner_notice_step_banks))
    if (banks.isEmpty()) Text(stringResource(R.string.scanner_notice_no_banks), color = quiet)
    banks.forEach { bank -> SwitchRow(bank.name, null, bank.app in state.sources) { onBank(bank, it) } }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    SwitchRow(stringResource(R.string.scanner_notice_auto), stringResource(R.string.scanner_notice_auto_text), state.autoRecord, onAuto)

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(stringResource(R.string.scanner_notice_phone), color = quiet, style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onPhone, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.scanner_notice_phone_open)) }
}

@Composable
private fun Step(title: String) = Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
private fun SwitchRow(title: String, text: String?, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked, onCheckedChange = null)
}

private fun Context.readsNotifications() = packageName in NotificationManagerCompat.getEnabledListenerPackages(this)

/** Some phones hide a settings page. */
private fun Context.open(intent: Intent) {
    runCatching { startActivity(intent) }
}

package com.example.student_wallet.feature.scanner.debt

import android.content.res.Resources
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.ui.sheetScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class AskTone(val label: Int, val text: Int) {
    FIRST(0, R.string.scanner_ask_msg_first),
    SOFT(R.string.scanner_ask_tone_soft, R.string.scanner_ask_msg_soft),
    FUN(R.string.scanner_ask_tone_fun, R.string.scanner_ask_msg_fun),
    SHORT(R.string.scanner_ask_tone_short, R.string.scanner_ask_msg_short),
}

/** "Lẩu tối thứ Sáu" and "Tiền ăn" both read well after the word for money. */
internal fun askReason(content: String, language: String): String {
    val text = content.trim()
    if (language != "vi" || text.isEmpty()) return text
    val rest = if (text.startsWith("tiền ", ignoreCase = true)) text.drop(5).trim() else text
    // An abbreviation such as "BHYT" stays as it is.
    return if (rest.length > 1 && rest[1].isUpperCase()) rest else rest.replaceFirstChar { it.lowercase() }
}

/** Goes into the picture, so it also arrives in apps that drop the text. */
internal fun Resources.askMessage(request: RepaymentRequest, tone: AskTone, language: String): String {
    val amount = MoneyFormatter.format(request.amount)
    val reason = askReason(request.content, language)
    val what = if (reason.isEmpty()) amount else getString(R.string.scanner_ask_what, amount, reason)
    return getString(tone.text, request.debtorName, what)
}

/** The same details as on the card, for copying. */
internal fun Resources.askDetails(request: RepaymentRequest, bank: String): String = getString(
    R.string.scanner_ask_msg_details, bank, request.account.accountNumber, request.account.holderName, request.transferContent,
)

/** Shows exactly what the other person gets, then hands it to the app the user picks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AskSheet(
    request: RepaymentRequest,
    payload: String,
    remind: Boolean,
    onAsked: (via: String) -> Unit,
    onShow: () -> Unit,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        AskContent(request, payload, remind, onAsked, onShow, onMessage, onDismiss)
    }
}

@Composable
internal fun AskContent(
    request: RepaymentRequest,
    payload: String,
    remind: Boolean,
    onAsked: (via: String) -> Unit,
    onShow: () -> Unit,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val language = resources.configuration.locales[0].language
    val sharing = remember(context) { CardSharing(context) }
    val chats = remember(sharing) { sharing.installed() }
    val scope = rememberCoroutineScope()
    val plain = request.payCard(payload)
    val bank = request.account.localizedBankName()
    val tip = stringResource(R.string.scanner_ask_msg_tip)
    val failed = stringResource(R.string.scanner_ask_failed)
    val saved = stringResource(R.string.scanner_ask_saved)
    val sms = stringResource(R.string.scanner_ask_sms)
    val more = stringResource(R.string.scanner_ask_more)
    var tone by rememberSaveable(request.id) { mutableStateOf(if (remind) AskTone.SOFT else AskTone.FIRST) }
    var message by rememberSaveable(request.id) { mutableStateOf(resources.askMessage(request, tone, language)) }
    val card = plain.copy(message = message.trim().ifEmpty { null })
    val details = listOf(message.trim(), resources.askDetails(request, bank)).filter { it.isNotEmpty() }.joinToString("\n\n")
    var busy by remember { mutableStateOf(false) }
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching { requireNotNull(context.contentResolver.openOutputStream(uri)).use { writeCardPng(card, it) } }.isSuccess
            }
            onMessage(if (done) saved else failed)
        }
    }

    fun run(via: String?, action: suspend () -> Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val done = action()
            busy = false
            if (!done) onMessage(failed) else if (via != null) onAsked(via)
            onDismiss()
        }
    }

    Column(Modifier.imePadding()) {
        Column(
            Modifier.weight(1f, fill = false).sheetScroll().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (remind) R.string.scanner_ask_remind_to else R.string.scanner_ask_send_to, request.debtorName),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            if (remind) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AskTone.entries.filter { it != AskTone.FIRST }.forEach { choice ->
                        FilterChip(tone == choice, {
                            tone = choice
                            message = resources.askMessage(request, choice, language)
                        }, { Text(stringResource(choice.label)) })
                    }
                }
            }
            OutlinedTextField(
                message, { message = it.take(MAX_MESSAGE) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.scanner_ask_message_label)) },
                supportingText = { Text(stringResource(R.string.scanner_ask_copied_note)) },
                shape = MaterialTheme.shapes.small,
            )
            PayCardView(card, Modifier.widthIn(max = 280.dp).align(Alignment.CenterHorizontally))
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                chats.forEach { chat ->
                    SendButton(chat.label, chat.label.take(1), !busy) {
                        run(chat.label) { sharing.send(card, "$details\n\n$tip", chat, "") }
                    }
                }
                SendButton(sms, "SMS", !busy) { run(sms) { sharing.sms(details) } }
                SendButton(more, "•••", !busy) { run("") { sharing.send(card, "$details\n\n$tip", null, more) } }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onShow, Modifier.weight(1f).heightIn(min = 48.dp), !busy) { Text(stringResource(R.string.scanner_ask_here)) }
                OutlinedButton({
                    if (sharing.canSave) run(null) { sharing.save(card).also { if (it) onMessage(saved) } } else place.launch("VietQR.png")
                }, Modifier.weight(1f).heightIn(min = 48.dp), !busy) { Text(stringResource(R.string.scanner_ask_save)) }
            }
        }
    }
}

@Composable
private fun SendButton(label: String, mark: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(min = 72.dp).clickable(enabled, onClickLabel = label, role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                Text(mark, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

private const val MAX_MESSAGE = 160

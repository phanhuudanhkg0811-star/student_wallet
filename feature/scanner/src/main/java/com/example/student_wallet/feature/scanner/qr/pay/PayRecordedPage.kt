package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.ui.motion.rememberReducedMotionEnabled
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.form.label
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.localizedScannerCategoryName

@Composable
internal fun PayRecordedPage(state: PayUiState, session: PaySession, onDone: () -> Unit, modifier: Modifier) {
    val transaction = state.transaction
    // Cash never went through a bank, so there is nothing to say about one.
    val inCash = transaction?.paymentMethod == PaymentMethod.CASH
    var viewing by rememberSaveable { mutableStateOf(false) }
    PayPage(
        modifier,
        actions = {
            ScannerAction(stringResource(R.string.scanner_action_done), onClick = onDone)
            if (transaction != null) {
                OutlinedButton(
                    onClick = { viewing = true },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.scanner_debt_action_view_tx)) }
            }
        },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Tick()
            Text(stringResource(R.string.scanner_pay_recorded), style = MaterialTheme.typography.titleLarge)
            Text(
                MoneyFormatter.format(session.amount),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "${session.categoryEmoji} ${localizedScannerCategoryName(session.categoryName)}",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
        ScannerCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                state.balance?.let {
                    RowText(stringResource(R.string.scanner_pay_balance), MoneyFormatter.format(it))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                if (inCash) RowText(stringResource(R.string.scanner_form_payment), stringResource(R.string.scanner_payment_cash))
                if (!inCash) {
                    RowText(stringResource(R.string.scanner_pay_fact_debit), stringResource(session.recordedBy.label()))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    RowText(stringResource(R.string.scanner_pay_fact_receiver), stringResource(R.string.scanner_pay_fact_receiver_unknown))
                }
            }
        }
        if (transaction == null && !state.loading) PayNote(stringResource(R.string.scanner_pay_tx_missing))
        if (!inCash) PayNote(stringResource(R.string.scanner_pay_recorded_text))
    }
    if (viewing && transaction != null) TransactionDialog(transaction) { viewing = false }
}

private fun RecordSource?.label() = when (this) {
    RecordSource.SEPAY_AUTO -> R.string.scanner_pay_source_auto
    RecordSource.SEPAY -> R.string.scanner_pay_source_sepay
    RecordSource.NOTICE -> R.string.scanner_pay_source_notice
    RecordSource.NOTICE_AUTO -> R.string.scanner_pay_source_notice_auto
    RecordSource.MANUAL, null -> R.string.scanner_pay_source_manual
}

@Composable
private fun TransactionDialog(transaction: Transaction, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(MoneyFormatter.formatSigned(transaction.amount, isIncome = false)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${transaction.categoryEmoji} ${localizedScannerCategoryName(transaction.categoryName)}")
                if (transaction.note.isNotBlank()) Text(transaction.note)
                Text(DraftDates.format(transaction.timestampEpochMillis))
                Text(transaction.paymentMethod.label())
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.scanner_action_close)) } },
    )
}

/** Draws itself once, only on this page, which exists after the expense is saved. */
@Composable
private fun Tick() {
    val still = rememberReducedMotionEnabled()
    var played by rememberSaveable { mutableStateOf(false) }
    val reveal = remember { Animatable(if (played || still) 1f else 0f) }
    LaunchedEffect(Unit) {
        played = true
        if (still) reveal.snapTo(1f) else reveal.animateTo(1f, tween(620))
    }
    val color = MaterialTheme.colorScheme.primary
    val background = MaterialTheme.colorScheme.primaryContainer
    Canvas(Modifier.size(84.dp)) {
        val p = reveal.value
        val w = size.width
        drawCircle(background, radius = w / 2 * (.7f + .3f * p))
        val start = Offset(.28f * w, .52f * w)
        val mid = Offset(.44f * w, .67f * w)
        val end = Offset(.73f * w, .36f * w)
        val first = ((p - .2f) / .3f).coerceIn(0f, 1f)
        val second = ((p - .5f) / .5f).coerceIn(0f, 1f)
        if (first > 0f) drawLine(color, start, start + (mid - start) * first, w * .075f, StrokeCap.Round)
        if (second > 0f) drawLine(color, mid, mid + (end - mid) * second, w * .075f, StrokeCap.Round)
    }
}

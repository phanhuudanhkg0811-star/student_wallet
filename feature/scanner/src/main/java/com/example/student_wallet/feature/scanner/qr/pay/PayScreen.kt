package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun PayRoute(sessionId: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val viewModel = koinViewModel<PayViewModel>(key = sessionId) { parametersOf(sessionId) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.resume()
        onPauseOrDispose { viewModel.pause() }
    }
    LaunchedEffect(viewModel) { viewModel.openSession.collect(onOpen) }
    PayContent(state, viewModel::onIntent, onBack, onOpen)
    BankDemoHost(onReturn = viewModel::resume)
}

@Composable
internal fun PayContent(
    state: PayUiState,
    onIntent: (PayIntent) -> Unit,
    onBack: () -> Unit,
    onOpen: (String) -> Unit = {},
) {
    val session = state.session
    ScannerScaffold(
        title = stringResource(
            when (session?.status) {
                null, PayStatus.DRAFT -> R.string.scanner_pay_review_title
                PayStatus.WAITING -> R.string.scanner_pay_waiting_title
                PayStatus.RECORDED -> R.string.scanner_pay_recorded_title
                PayStatus.NOT_PAID, PayStatus.DUPLICATE -> R.string.scanner_pay_closed_title
            },
        ),
        onBack = onBack,
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when {
            state.loading -> LinearProgressIndicator(Modifier.padding(padding).padding(16.dp).fillMaxWidth())
            session == null -> PayPage(modifier, actions = { ScannerAction(stringResource(R.string.scanner_action_done), onClick = onBack) }) {
                Text(stringResource(R.string.scanner_pay_missing))
            }
            session.status == PayStatus.DRAFT -> PayReviewPage(state, session, onIntent, modifier)
            session.status == PayStatus.RECORDED -> PayRecordedPage(state, session, onBack, modifier)
            else -> PayWaitingPage(state, session, onIntent, onBack, modifier)
        }
    }
    state.question?.let { PayQuestionDialog(it, session, onIntent, onOpen) }
}

/** Scrolling content above actions that stay reachable with large text. */
@Composable
internal fun PayPage(
    modifier: Modifier,
    actions: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.padding(horizontal = 16.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), content = actions)
    }
}

@Composable
private fun PayQuestionDialog(
    question: PayQuestion,
    session: PaySession?,
    onIntent: (PayIntent) -> Unit,
    onOpen: (String) -> Unit,
) {
    val amount = MoneyFormatter.format(session?.amount ?: 0)
    val title: Int
    val confirm: Int
    val text: String
    when (question) {
        is PayQuestion.Repeat -> {
            title = R.string.scanner_pay_repeat_title
            text = stringResource(R.string.scanner_pay_repeat_text, amount)
            confirm = R.string.scanner_pay_repeat_confirm
        }
        is PayQuestion.Untracked -> {
            title = R.string.scanner_pay_untracked_title
            text = stringResource(R.string.scanner_pay_untracked_text)
            confirm = R.string.scanner_pay_continue
        }
        PayQuestion.Manual -> {
            title = R.string.scanner_pay_manual_title
            text = stringResource(R.string.scanner_pay_manual_text, amount)
            confirm = R.string.scanner_pay_manual_confirm
        }
        PayQuestion.NotPaid -> {
            title = R.string.scanner_pay_not_paid_title
            text = stringResource(R.string.scanner_pay_not_paid_text)
            confirm = R.string.scanner_pay_not_paid
        }
        PayQuestion.Retry -> {
            title = R.string.scanner_pay_retry_title
            text = stringResource(R.string.scanner_pay_not_paid_text)
            confirm = R.string.scanner_pay_retry
        }
        is PayQuestion.Switch -> {
            title = R.string.scanner_pay_switch_title
            text = stringResource(R.string.scanner_pay_switch_text)
            confirm = R.string.scanner_pay_switch_confirm
        }
        is PayQuestion.Similar -> {
            title = R.string.scanner_pay_similar_title
            text = stringResource(
                R.string.scanner_pay_similar_text,
                MoneyFormatter.format(question.transaction.amount),
                DraftDates.format(question.transaction.timestampEpochMillis),
            )
            confirm = R.string.scanner_pay_similar_confirm
        }
    }
    AlertDialog(
        onDismissRequest = { onIntent(PayIntent.Dismiss) },
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (question is PayQuestion.Switch) stringResource(title, PayBanks.find(session?.bankId)?.name.orEmpty()) else stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text)
                // The safe way out comes first when the money may already have moved.
                if (question is PayQuestion.Repeat) {
                    OutlinedButton(
                        onClick = { onIntent(PayIntent.Dismiss); onOpen(question.otherId) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.scanner_pay_repeat_open)) }
                }
                if (question is PayQuestion.Similar) {
                    OutlinedButton(
                        onClick = { onIntent(PayIntent.AlreadyInWallet) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.scanner_pay_similar_same)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onIntent(PayIntent.Accept) }) { Text(stringResource(confirm)) } },
        dismissButton = {
            TextButton(onClick = { onIntent(PayIntent.Dismiss) }) { Text(stringResource(R.string.scanner_action_cancel)) }
        },
    )
}

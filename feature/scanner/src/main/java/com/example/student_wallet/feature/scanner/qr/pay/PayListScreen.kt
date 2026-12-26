package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import com.example.student_wallet.feature.scanner.common.ui.maskedAccount
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun PayListRoute(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val viewModel = koinViewModel<PayListViewModel>()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.resume()
        onPauseOrDispose { viewModel.pause() }
    }
    PayListContent(state, onBack, onOpen)
}

@Composable
internal fun PayListContent(state: PayListState, onBack: () -> Unit, onOpen: (String) -> Unit) {
    ScannerScaffold(title = stringResource(R.string.scanner_pay_list_title), onBack = onBack) { padding ->
        if (state.sessions.isEmpty()) {
            if (!state.loading) Text(stringResource(R.string.scanner_pay_list_empty), Modifier.padding(padding).padding(16.dp))
            return@ScannerScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.sessions, key = { it.id }) { session ->
                PayListRow(session, state.checks[session.id]?.match ?: PayMatch.None) { onOpen(session.id) }
            }
        }
    }
}

@Composable
private fun PayListRow(session: PaySession, match: PayMatch, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ScannerCard {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(MoneyFormatter.format(session.amount), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                session.recipientName ?: "${VietnamBanks.findByBin(session.bankBin)?.shortName.orEmpty()} ${maskedAccount(session.accountNumber)}"
                    .takeIf { session.accountNumber.isNotEmpty() } ?: session.note,
                style = MaterialTheme.typography.bodyMedium,
            )
            val (label, color) = when {
                session.status == PayStatus.RECORDED -> R.string.scanner_pay_recorded to colors.primary
                session.status == PayStatus.DUPLICATE -> R.string.scanner_pay_status_duplicate to colors.onSurfaceVariant
                match is PayMatch.Review -> R.string.scanner_pay_step_debit_review to colors.error
                match is PayMatch.Found -> R.string.scanner_pay_step_debit_found to colors.primary
                session.status == PayStatus.NOT_PAID -> R.string.scanner_pay_not_paid to colors.onSurfaceVariant
                else -> R.string.scanner_pay_status_waiting to colors.tertiary
            }
            Text(stringResource(label), color = color, style = MaterialTheme.typography.titleSmall)
            Text(DraftDates.format(session.createdAt), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

package com.example.student_wallet.feature.transaction.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.transaction.R

@Composable
internal fun LedgerLoading() {
    val label = stringResource(R.string.transaction_loading)
    LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = label })
}

@Composable
internal fun LedgerFailure(retry: () -> Unit, message: Int = R.string.transaction_load_failed) {
    LedgerPanel {
        Text(stringResource(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = retry) { Text(stringResource(R.string.transaction_retry)) }
    }
}

@Composable
internal fun EmptyLedgerNote(message: Int) {
    Text(stringResource(message), Modifier.fillMaxWidth().padding(vertical = 12.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium)
}

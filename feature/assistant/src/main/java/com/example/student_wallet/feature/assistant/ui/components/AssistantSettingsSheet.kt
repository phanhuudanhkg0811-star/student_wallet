package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.ui.AssistantUiState
import com.example.student_wallet.feature.assistant.ui.CloudStatus

/** Gemini on or off, what is left of it today, what it receives, and the chat itself. Every figure is the one the limits use. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantSettingsSheet(
    state: AssistantUiState,
    onConsent: (Boolean) -> Unit,
    onShare: (Boolean) -> Unit,
    onNewChat: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showSent by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.assistant_manage_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            SwitchRow(stringResource(R.string.assistant_quick_stats_use_cloud_toggle), state.cloudConsent == true, state.cloudStatus != CloudStatus.NOT_CONFIGURED || state.cloudConsent == true, onConsent)
            Text(
                stringResource(
                    when (state.cloudStatus) {
                        CloudStatus.NOT_CONFIGURED -> R.string.assistant_cloud_not_ready
                        CloudStatus.OFF -> R.string.assistant_cloud_off
                        CloudStatus.USED_UP -> R.string.assistant_cloud_used_up
                        CloudStatus.OFFLINE -> R.string.assistant_cloud_offline
                        CloudStatus.READY -> R.string.assistant_cloud_ready
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.cloudStatus == CloudStatus.READY) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Without a reading of the stored limits there is nothing true to show here.
            val used = state.cloudCallsToday
            if (state.cloudConsent == true && state.cloudStatus != CloudStatus.NOT_CONFIGURED && used != null) {
                Text(stringResource(R.string.assistant_quick_stats_cloud_usage, used, state.dailyCloudLimit), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                state.cloudCallsLeft?.let { Text(stringResource(R.string.assistant_quick_stats_cloud_remaining, it), style = MaterialTheme.typography.bodySmall) }
                Text(stringResource(R.string.assistant_quick_stats_cloud_reset), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { showSent = !showSent }) { Text(stringResource(R.string.assistant_manage_sent)) }
            if (showSent) Text(stringResource(R.string.assistant_consent_details), style = MaterialTheme.typography.bodyMedium)
            if (state.cloudConsent == true) {
                SwitchRow(stringResource(R.string.assistant_quick_stats_share_label_toggle), state.shareTaskLabel, true, onShare)
                Text(stringResource(R.string.assistant_quick_stats_share_label_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(stringResource(R.string.assistant_manage_history), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.assistant_manage_history_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onNewChat, enabled = state.messages.size > 1 && !state.isThinking, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.assistant_new_chat))
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

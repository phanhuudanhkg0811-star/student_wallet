package com.example.student_wallet.feature.transaction.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.example.student_wallet.feature.transaction.R
import java.time.*
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanDate(title: Int, value: LocalDate?, enabled: Boolean = true, clearable: Boolean = true, change: (LocalDate?) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { show = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(title) + " · " + (value?.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) ?: "—"))
    }
    if (!show) return
    val state = rememberDatePickerState(value?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
    DatePickerDialog(onDismissRequest = { show = false },
        confirmButton = {
            TextButton(enabled = state.selectedDateMillis != null, onClick = {
                state.selectedDateMillis?.let { change(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                show = false
            }) { Text(stringResource(R.string.transaction_confirm)) }
        }, dismissButton = {
            TextButton(onClick = { if (clearable) change(null); show = false }) {
                Text(stringResource(if (clearable) R.string.transaction_clear_date else R.string.transaction_cancel))
            }
        }) { DatePicker(state) }
}

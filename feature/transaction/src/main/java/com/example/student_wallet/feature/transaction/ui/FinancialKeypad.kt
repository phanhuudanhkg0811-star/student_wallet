package com.example.student_wallet.feature.transaction.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.transaction.R

@Composable
internal fun FinancialKeypad(enabled: Boolean, onKey: (String) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val rows = listOf(
        listOf("7", "8", "9", "÷"), listOf("4", "5", "6", "×"),
        listOf("1", "2", "3", "−"), listOf("00", "0", ".", "+"), listOf("C", "⌫", "="),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { keys ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                keys.forEach { key ->
                    val description = when (key) {
                        "C" -> stringResource(R.string.transaction_clear_amount)
                        "⌫" -> stringResource(R.string.transaction_backspace)
                        "=" -> stringResource(R.string.transaction_equals)
                        else -> key
                    }
                    FilledTonalButton(
                        onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onKey(key) },
                        enabled = enabled,
                        modifier = Modifier.weight(if (key == "=") 2f else 1f).height(48.dp)
                            .semantics { contentDescription = description },
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = when {
                                key == "=" -> MaterialTheme.colorScheme.primary
                                key in listOf("+", "−", "×", "÷") -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (key == "=") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        ),
                    ) { Text(key, style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
    }
}

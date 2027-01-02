package com.example.student_wallet.feature.transaction.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Preserve the full amount and currency even when font scaling leaves little room. */
@Composable
internal fun MoneyText(
    value: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current,
    style: TextStyle = MaterialTheme.typography.titleMedium,
) {
    Text(value, modifier.horizontalScroll(rememberScrollState()), color = color, style = style,
        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
}

@Composable
internal fun AmountLine(label: String, value: String, color: Color = LocalContentColor.current) {
    BoxWithConstraints(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        val scale = LocalDensity.current.fontScale
        if (maxWidth < 280.dp * scale || value.length > 16 || label.length > 26) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                MoneyText(value, color = color)
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                MoneyText(value, color = color)
            }
        }
    }
}

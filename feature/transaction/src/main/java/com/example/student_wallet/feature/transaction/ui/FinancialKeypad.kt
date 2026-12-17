package com.example.student_wallet.feature.transaction.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R

private val keypadRows = listOf(
    listOf("7", "8", "9", "÷"), listOf("4", "5", "6", "×"),
    listOf("1", "2", "3", "−"), listOf("⌫", "0", "=", "+"),
)

@Composable
internal fun FinancialKeypad(enabled: Boolean, onKey: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        keypadRows.forEach { keys ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                keys.forEach { key ->
                    CalculatorKey(key, enabled, Modifier.weight(1f), onKey)
                }
            }
        }
    }
}

@Composable
internal fun CalculatorKey(key: String, enabled: Boolean, modifier: Modifier = Modifier, onKey: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val description = when (key) {
        "C" -> stringResource(R.string.transaction_clear_amount)
        "⌫" -> stringResource(R.string.transaction_backspace)
        "=" -> stringResource(R.string.transaction_equals)
        else -> key
    }
    val operator = key in "÷×−+"
    val finance = MaterialTheme.financeColors
    val (top, bottom) = when {
        key == "=" -> colors.primary to lerp(colors.primary, finance.balanceGradientEnd, .26f)
        key == "C" -> finance.piggyActionContainer to lerp(finance.piggyActionContainer, colors.surface, .32f)
        operator -> colors.primaryContainer to lerp(colors.primaryContainer, colors.primary, .11f)
        key == "⌫" -> colors.tertiaryContainer to lerp(colors.tertiaryContainer, colors.surface, .30f)
        else -> colors.surface to lerp(colors.surface, colors.surfaceVariant, .32f)
    }
    val ink = when {
        key == "=" -> colors.onPrimary
        key == "C" -> finance.onPiggyActionContainer
        key == "⌫" -> colors.onTertiaryContainer
        operator -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    Box(
        modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else .48f)
            .shadow(if (key == "=") 4.dp else 1.dp, shape).clip(shape)
            .semantics { contentDescription = description; role = Role.Button }
            .pressScaleClickable(enabled = enabled, pressedScale = .92f) { onKey(key) }
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .border(1.dp, if (key == "=") colors.primary else ink.copy(alpha = .11f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (key == "⌫") Icon(Icons.AutoMirrored.Outlined.Backspace, null, tint = ink)
        else Text(key, style = MaterialTheme.typography.titleLarge, color = ink, fontWeight = FontWeight.Bold)
    }
}

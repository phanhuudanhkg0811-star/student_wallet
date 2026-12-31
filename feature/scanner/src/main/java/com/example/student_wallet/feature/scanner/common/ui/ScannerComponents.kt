package com.example.student_wallet.feature.scanner.common.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.debt.RECOVERY_CATEGORY

@Composable
internal fun ScannerCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(content = content)
    }
}

@Composable
internal fun DetailToggle(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall)
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                stringResource(if (expanded) R.string.scanner_cd_collapse else R.string.scanner_cd_expand),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

@Composable
internal fun ScannerAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    ScannerAction(label = label, modifier = Modifier, enabled = enabled, onClick = onClick)
}

@Composable
internal fun ScannerAction(
    label: String,
    modifier: Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 50.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun SuccessIcon(color: Color = MaterialTheme.colorScheme.primary, animate: Boolean = true) {
    val reveal = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(450)) }
    Canvas(Modifier.size(30.dp)) {
        val p = reveal.value
        val w = size.width
        drawCircle(color.copy(alpha = .16f), radius = w / 2 * (.6f + .4f * p))
        val start = Offset(.24f * w, .51f * w)
        val mid = Offset(.43f * w, .69f * w)
        val end = Offset(.76f * w, .33f * w)
        drawLine(color, start, start + (mid - start) * (p * 3).coerceAtMost(1f), w * .09f, StrokeCap.Round)
        if (p > .33f) drawLine(color, mid, mid + (end - mid) * ((p - .33f) / .67f), w * .09f, StrokeCap.Round)
    }
}

@Composable
internal fun rememberDraftExit(edited: Boolean, saving: Boolean, onExit: () -> Unit): () -> Unit {
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (confirming && !saving) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.scanner_discard_draft_title)) },
            text = { Text(stringResource(R.string.scanner_discard_draft_message)) },
            containerColor = MaterialTheme.colorScheme.surface,
            confirmButton = {
                TextButton(onClick = { confirming = false; onExit() }) {
                    Text(stringResource(R.string.scanner_discard_draft_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.scanner_discard_draft_keep)) }
            },
        )
    }
    return {
        if (!saving) {
            if (edited) confirming = true else onExit()
        }
    }
}

@Composable
internal fun localizedScannerCategoryName(rawName: String): String =
    if (rawName == RECOVERY_CATEGORY) {
        stringResource(R.string.scanner_debt_recovery_category)
    } else {
        localizedCategoryName(rawName)
    }

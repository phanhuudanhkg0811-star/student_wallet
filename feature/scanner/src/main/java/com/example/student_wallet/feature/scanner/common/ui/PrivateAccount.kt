package com.example.student_wallet.feature.scanner.common.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.student_wallet.feature.scanner.R
import kotlinx.coroutines.delay

internal fun maskedAccount(number: String): String =
    if (number.length <= 4) "••••" else "•••• " + number.takeLast(4)

@Composable
internal fun PrivateAccount(number: String) {
    var visible by remember(number) { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { visible = false }
    LaunchedEffect(visible) {
        if (visible) {
            delay(10_000)
            visible = false
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(if (visible) number else maskedAccount(number), Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.bodyMedium)
        IconButton(onClick = { visible = !visible }) {
            Icon(
                if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                stringResource(if (visible) R.string.scanner_cd_hide_account else R.string.scanner_cd_show_account),
            )
        }
    }
}

package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@Composable
fun SuggestionChipsRow(
    suggestions: List<String>,
    enabled: Boolean,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        suggestions.forEach { suggestion ->
            SuggestionChip(
                onClick = { onClick(suggestion) },
                enabled = enabled,
                label = { Text(suggestion) },
            )
        }
    }
}

@Composable
fun AssistantInputBar(
    text: String,
    enabled: Boolean,
    voiceAvailable: Boolean,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onMic: () -> Unit,
    inputFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val canSend = enabled && text.isNotBlank()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.weight(1f).focusRequester(inputFocus),
            placeholder = { Text("Hỏi hoặc ghi: \"ăn trưa 35k\"") },
            shape = RoundedCornerShape(24.dp),
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
        )
        if (voiceAvailable) {
            IconButton(onClick = onMic, enabled = enabled) {
                Icon(
                    imageVector = Icons.Filled.Mic,
                    contentDescription = "Nói để nhập",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        FilledIconButton(onClick = onSend, enabled = canSend) {
            Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = "Gửi")
        }
    }
}

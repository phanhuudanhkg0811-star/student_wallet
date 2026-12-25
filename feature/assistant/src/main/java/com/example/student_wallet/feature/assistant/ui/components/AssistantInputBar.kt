package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.domain.CloudInputGuard
import com.example.student_wallet.core.domain.format.MoneyFormatter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.assistant.R

@Composable
fun SuggestionChipsRow(
    suggestions: List<String>,
    enabled: Boolean,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    labelFor: @Composable (String) -> String = { it },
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
                label = { Text(labelFor(suggestion)) },
            )
        }
    }
}

@Composable
fun AssistantInputBar(
    inputFocus: FocusRequester,
    quickEntry: Boolean,
    composer: TextFieldState,
    enabled: Boolean,
    voiceAvailable: Boolean,
    onSend: () -> Unit,
    onMic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val raw = composer.text.toString()
    val trimmedLength = raw.trim().length
    val overLimit = trimmedLength > CloudInputGuard.MAX_CHARS
    val canSend = enabled && raw.isNotBlank() && !overLimit
    val overLimitHint = if (overLimit) {
        stringResource(R.string.assistant_input_max_chars, CloudInputGuard.MAX_CHARS, trimmedLength)
    } else {
        null
    }
    val moneyHint by produceState<String?>(null, raw) {
        value = null
        if (raw.trim().length <= CloudInputGuard.MAX_CHARS && raw.length >= 3) {
            delay(110)
            value = withContext(Dispatchers.Default) { moneyPreview(raw) }
        }
    }
    val hint = overLimitHint ?: moneyHint
    hint?.let { preview ->
        Text(
            preview,
            style = MaterialTheme.typography.labelLarge,
            color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            maxLines = 2,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp),
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedTextField(
            state = composer,
            enabled = enabled,
            modifier = Modifier.weight(1f).focusRequester(inputFocus),
            placeholder = {
                Text(
                    if (quickEntry) {
                        stringResource(R.string.assistant_input_placeholder_quick)
                    } else {
                        stringResource(R.string.assistant_input_placeholder)
                    },
                )
            },
            shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
            trailingIcon = if (voiceAvailable) {
                {
                    IconButton(onClick = onMic, enabled = enabled) {
                        Icon(
                            Icons.Filled.Mic,
                            contentDescription = stringResource(R.string.assistant_input_voice_desc),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            } else null,
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            onKeyboardAction = { if (canSend) onSend() },
        )
        FilledIconButton(onClick = onSend, enabled = canSend, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = stringResource(R.string.assistant_input_send_desc),
            )
        }
    }
}

private val SLANG = Regex("""\b(?:lop|lit|xi|xich|cu|chai|canh)\b""")

private fun moneyPreview(raw: String): String? {
    if (CloudInputGuard.blockReason(raw) != null) return null
    val text = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC)
    val prices = VietnameseAmountParser.findAllAmounts(text).filter {
        // "35k" explains itself; "2 lít" or "1 củ" may not mean what the assistant takes it for.
        SLANG.containsMatchIn(com.example.student_wallet.feature.assistant.data.rules.FoldedText.fold(text.substring(it.start, it.endExclusive)))
    }
    if (prices.isEmpty()) return null
    return prices.take(2).joinToString("   ·   ") {
        "${text.substring(it.start, it.endExclusive)} = ${MoneyFormatter.format(it.amount)}"
    }.let { if (prices.size > 2) "$it  +${prices.size - 2}" else it }
}

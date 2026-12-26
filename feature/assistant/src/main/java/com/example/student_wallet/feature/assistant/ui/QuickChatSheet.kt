package com.example.student_wallet.feature.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.ui.components.MoodMascot

/** Places without a Back that leads to the sheet. */
private val TABS = setOf(AppPlace.BUDGET, AppPlace.SCANNER, AppPlace.GROUP, AppPlace.TRANSACTIONS)

/**
 * The chat in a sheet over the wallet, for one quick entry or question. [onExpand] opens the same chat on the full screen.
 * A [question] is sent once, as if the user had tapped a suggestion.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun QuickChatSheet(host: AssistantHost, question: String?, onAsked: () -> Unit, onExpand: () -> Unit, onDismiss: () -> Unit) {
    // A screen that ends with Back leads back to this chat, so the sheet only steps aside for it. Tabs are a place to stay.
    val leaveFor = { place: AppPlace -> if (place in TABS) onDismiss() }
    val viewModel = sharedAssistantViewModel(host)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(question) {
        if (question != null) {
            viewModel.onIntent(AssistantUiIntent.SuggestionClicked(question))
            onAsked()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        val controls = rememberChatControls(viewModel, state, host, onLeave = leaveFor)
        val fresh = state.messages.size == 1
        // Half the screen is enough for an answer and its card; an empty sheet needs less.
        val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * if (fresh) 0.28f else 0.62f
        Column(Modifier.fillMaxWidth().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Once there are messages the robot stands next to its own.
                if (fresh) MoodMascot(moodOf(state, controls.listening), controls.motionEnabled, Modifier.size(44.dp))
                Text(
                    stringResource(if (fresh) R.string.assistant_quick_title else R.string.assistant_title),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = onExpand) {
                    Icon(Icons.Filled.OpenInFull, contentDescription = stringResource(R.string.assistant_open_full))
                }
            }
            ChatPane(viewModel, state, controls, Modifier.fillMaxWidth().heightIn(max = height).fillMaxHeight(), emptyArrangement = Arrangement.Top) {
                val example = stringResource(R.string.assistant_quick_example)
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    @Composable
                    fun chip(label: String, onClick: () -> Unit) = SuggestionChip(onClick = onClick, label = { Text(label) })
                    // An example is only put into the input: an amount nobody spent must not become a draft with one tap.
                    chip(example) { controls.fillIn(example) }
                    chip(stringResource(R.string.assistant_quick_stats_today_spending)) { viewModel.onIntent(AssistantUiIntent.SuggestionClicked("Hôm nay tiêu bao nhiêu?")) }
                    chip(stringResource(R.string.assistant_suggestion_safe)) { viewModel.onIntent(AssistantUiIntent.SuggestionClicked("Hôm nay còn được tiêu bao nhiêu?")) }
                    if (AppPlace.RECEIPT_CAPTURE in host.places) chip(stringResource(R.string.assistant_place_receipt)) {
                        leaveFor(AppPlace.RECEIPT_CAPTURE)
                        host.open(AppDestination(AppPlace.RECEIPT_CAPTURE))
                    }
                }
            }
        }
    }
}

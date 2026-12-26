package com.example.student_wallet.feature.assistant.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.ui.components.AssistantInputBar
import com.example.student_wallet.feature.assistant.ui.components.AssistantSettingsSheet
import com.example.student_wallet.feature.assistant.ui.components.ChatBubble
import com.example.student_wallet.feature.assistant.ui.components.CloudConsentDialog
import com.example.student_wallet.feature.assistant.ui.components.DraftTransactionSheet
import com.example.student_wallet.feature.assistant.ui.components.MealSuggestionsSheet
import com.example.student_wallet.feature.assistant.ui.components.QuickStatsSheet
import com.example.student_wallet.feature.assistant.ui.components.SuggestionChipsRow
import com.example.student_wallet.feature.assistant.ui.components.ThinkingBubble
import com.example.student_wallet.feature.assistant.ui.components.rememberAssistantMotionEnabled
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** One chat for the whole activity, so the sheet over the wallet and the full screen are two views of the same thing. */
@Composable
internal fun sharedAssistantViewModel(host: AssistantHost): AssistantViewModel {
    val activity = LocalContext.current.findActivity() as? ViewModelStoreOwner
    val viewModel: AssistantViewModel = koinViewModel(viewModelStoreOwner = activity ?: checkNotNull(LocalViewModelStoreOwner.current))
    LaunchedEffect(viewModel, host) { viewModel.connect(host) }
    return viewModel
}

/** What both views of the chat need: the text being typed, voice, and what is open on top. */
internal class ChatControls(
    val composer: TextFieldState,
    val inputFocus: FocusRequester,
    val snackbar: SnackbarHostState,
    val motionEnabled: Boolean,
    val listening: Boolean,
    val openVoice: () -> Unit,
    val send: () -> Unit,
    /** Puts an example into the input for the user to change and send. */
    val fillIn: (String) -> Unit,
    val openStats: () -> Unit,
    val openSettings: () -> Unit,
    val askNewChat: () -> Unit,
)

@Composable
internal fun rememberChatControls(viewModel: AssistantViewModel, state: AssistantUiState, host: AssistantHost, onLeave: (AppPlace) -> Unit = {}): ChatControls {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val motionEnabled = rememberAssistantMotionEnabled(lifecycleState.isAtLeast(Lifecycle.State.STARTED))
    // Keep keystrokes synchronous. The combined ViewModel flow can lag behind IME edits.
    val composer = rememberSaveable(saver = TextFieldState.Saver) { TextFieldState(state.input) }
    val inputFocus = remember { FocusRequester() }
    var listening by remember { mutableStateOf(false) }
    var stats by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var newChat by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(composer) {
        snapshotFlow { composer.text.toString() }.collect { viewModel.onIntent(AssistantUiIntent.UpdateInput(it)) }
    }
    LaunchedEffect(context) {
        viewModel.onIntent(AssistantUiIntent.VoiceAvailabilityChanged(SpeechRecognizer.isRecognitionAvailable(context)))
    }
    LaunchedEffect(viewModel, host) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is AssistantEffect.Open -> {
                    keyboard?.hide()
                    onLeave(effect.destination.place)
                    host.open(effect.destination)
                }
                // The chat itself says that something was saved, with the amount. A second notice would only cover it.
                is AssistantEffect.ShowSnackbar -> if (effect.message !in SAVED_NOTICES) scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(effect.message)
                }
            }
        }
    }

    val voicePrompt = stringResource(R.string.assistant_voice_prompt)
    val voiceMissing = stringResource(R.string.assistant_voice_not_supported)
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        listening = false
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onIntent(AssistantUiIntent.VoiceResult(result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()))
        }
    }

    if (stats) {
        QuickStatsSheet(
            onSelect = { question ->
                stats = false
                viewModel.onIntent(AssistantUiIntent.SuggestionClicked(question))
            },
            onDismiss = { stats = false },
        )
    }
    if (settings) {
        AssistantSettingsSheet(
            state = state,
            onConsent = { viewModel.onIntent(AssistantUiIntent.SetConsent(it)) },
            onShare = { viewModel.onIntent(AssistantUiIntent.ShareTaskLabel(it)) },
            onNewChat = {
                settings = false
                newChat = true
            },
            onDismiss = { settings = false },
        )
    }
    if (newChat) {
        AlertDialog(
            onDismissRequest = { newChat = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.assistant_new_chat_title)) },
            text = { Text(stringResource(R.string.assistant_new_chat_message)) },
            confirmButton = {
                TextButton(onClick = {
                    newChat = false
                    viewModel.onIntent(AssistantUiIntent.ClearChat)
                }) { Text(stringResource(R.string.assistant_new_chat_confirm)) }
            },
            dismissButton = { TextButton(onClick = { newChat = false }) { Text(stringResource(R.string.assistant_action_cancel)) } },
        )
    }

    return ChatControls(
        composer = composer, inputFocus = inputFocus, snackbar = snackbar, motionEnabled = motionEnabled, listening = listening,
        openVoice = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
            }
            try {
                listening = true
                speech.launch(intent)
            } catch (_: ActivityNotFoundException) {
                listening = false
                scope.launch { snackbar.showSnackbar(voiceMissing) }
            }
        },
        send = {
            // Taken from the field before it is cleared, so a second tap has nothing left to send.
            val text = composer.text.toString()
            if (text.isNotBlank()) {
                composer.clearText()
                viewModel.onIntent(AssistantUiIntent.SendMessage(text))
            }
        },
        fillIn = { example ->
            composer.setTextAndPlaceCursorAtEnd(example)
            inputFocus.requestFocus()
            keyboard?.show()
        },
        openStats = {
            keyboard?.hide()
            stats = true
        },
        openSettings = {
            keyboard?.hide()
            viewModel.connect(host)
            settings = true
        },
        askNewChat = { newChat = true },
    )
}

/** Messages, follow-ups and the input. [empty] is shown instead of the messages as long as nothing was said. */
@Composable
internal fun ChatPane(
    viewModel: AssistantViewModel,
    state: AssistantUiState,
    controls: ChatControls,
    modifier: Modifier = Modifier,
    keyboardOpen: Boolean = false,
    quickEntry: Boolean = false,
    emptyArrangement: Arrangement.Vertical = Arrangement.Center,
    empty: @Composable () -> Unit,
) {
    val onIntent = viewModel::onIntent
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val draftAction = remember { BringIntoViewRequester() }
    val conversation = state.messages.drop(1)
    val latest = conversation.lastOrNull()
    val pendingDraft = latest?.cards?.any { it is AnswerCard.Batch || it is AnswerCard.DraftTransaction && it.draft.id == 0L } == true
    val itemCount = if (conversation.isEmpty()) 1 else conversation.size + (if (state.isThinking) 1 else 0)
    val busy = state.isThinking || state.busyMessage != null

    // Whoever scrolled up to read is not pulled down by a new reply; their own message always is what they want to see.
    val atEnd by remember { derivedStateOf { listState.layoutInfo.let { info -> info.visibleItemsInfo.lastOrNull()?.let { it.index >= info.totalItemsCount - 2 } ?: true } } }
    var unseen by remember { mutableStateOf(false) }
    var shownId by rememberSaveable { mutableStateOf<String?>(null) }
    var firstShow by remember { mutableStateOf(true) }
    val coversDraft = pendingDraft && keyboardOpen
    // Stays with the newest message while the keyboard, the chips or the bottom bar change the height, until the user scrolls.
    var following by remember { mutableStateOf(false) }
    suspend fun toEnd(animate: Boolean = controls.motionEnabled) {
        following = true
        if (animate) listState.animateScrollToItem(itemCount - 1) else listState.scrollToItem(itemCount - 1)
    }
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) following = false }
    val height by remember { derivedStateOf { listState.layoutInfo.viewportSize.height } }
    LaunchedEffect(height) {
        if (!following || conversation.isEmpty() || listState.isScrollInProgress) return@LaunchedEffect
        if (pendingDraft && !state.isThinking) draftAction.bringIntoView() else toEnd(animate = false)
    }
    LaunchedEffect(itemCount, latest?.id, coversDraft) {
        if (conversation.isEmpty()) return@LaunchedEffect
        // Turning the phone keeps the place. Coming back to a chat that went on meanwhile starts at its end.
        val opened = firstShow
        firstShow = false
        val fresh = latest?.id != shownId
        shownId = latest?.id
        if (!atEnd && fresh && !opened && latest?.role != ChatRole.USER && !state.isThinking) {
            unseen = true
            return@LaunchedEffect
        }
        if (!fresh && !following && !state.isThinking) return@LaunchedEffect
        unseen = false
        toEnd()
        // The height may have changed while it was moving.
        toEnd(animate = false)
        if (pendingDraft && !state.isThinking) draftAction.bringIntoView()
    }
    LaunchedEffect(atEnd) { if (atEnd) unseen = false }

    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = if (conversation.isEmpty()) emptyArrangement else Arrangement.spacedBy(12.dp),
            ) {
                if (conversation.isEmpty()) item(key = "empty") { empty() }
                items(conversation, key = { it.id }) { message ->
                    ChatBubble(
                        message = message,
                        send = onIntent,
                        busy = busy,
                        motion = controls.motionEnabled,
                        mood = if (message.id == latest?.id && !state.isThinking) moodOf(state, controls.listening) else AssistantMood.IDLE,
                        currency = state.currency,
                        onOpenDraft = { draft -> onIntent(AssistantUiIntent.OpenDraft(message.id, draft)) },
                        onStartExpense = { onIntent(AssistantUiIntent.StartExpense(categoryName = it)) },
                        onReport = { onIntent(AssistantUiIntent.ReportMessage(message.id)) },
                        geminiLeft = state.cloudCallsLeft?.takeIf { message.id == latest?.id && message.question != null && state.cloudStatus != CloudStatus.NOT_CONFIGURED && !state.isThinking },
                        draftActionModifier = if (pendingDraft && message.id == latest.id) Modifier.bringIntoViewRequester(draftAction) else Modifier,
                    )
                }
                if (state.isThinking) item(key = "thinking") { ThinkingBubble(motionEnabled = controls.motionEnabled, cloud = state.isUsingCloud) }
            }
            if (unseen) {
                FilledTonalButton(
                    onClick = {
                        unseen = false
                        scope.launch { toEnd() }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                ) {
                    Icon(Icons.Filled.ArrowDownward, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.assistant_new_message), Modifier.padding(start = 6.dp))
                }
            }
        }
        SnackbarHost(controls.snackbar) { data ->
            Snackbar(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { Text(data.visuals.message) }
        }
        val chips = buildList {
            if (state.canUndo) add(CHIP_UNDO)
            addAll(followUps(state))
        }.distinct()
        if (conversation.isNotEmpty() && chips.isNotEmpty()) {
            SuggestionChipsRow(
                suggestions = chips,
                enabled = !busy,
                labelFor = { localizedSuggestionLabel(it) },
                onClick = { onIntent(AssistantUiIntent.SuggestionClicked(it)) },
            )
        }
        AssistantInputBar(
            inputFocus = controls.inputFocus,
            quickEntry = quickEntry,
            composer = controls.composer,
            enabled = !busy,
            voiceAvailable = state.voiceAvailable,
            onSend = {
                keyboard?.hide()
                controls.send()
            },
            onMic = controls.openVoice,
        )
        if (conversation.isNotEmpty()) Text(
            stringResource(R.string.assistant_may_be_wrong),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    ChatOverlays(viewModel, state, controls.motionEnabled)
}

/** The draft editor, the question about Gemini and the menu of meals, whichever view of the chat is open. */
@Composable
private fun ChatOverlays(viewModel: AssistantViewModel, state: AssistantUiState, motionEnabled: Boolean) {
    val onIntent = viewModel::onIntent
    state.draft?.let { draft ->
        DraftTransactionSheet(
            draft = draft,
            categories = state.categories,
            currency = state.currency,
            onAmountChange = { onIntent(AssistantUiIntent.UpdateDraftAmount(it)) },
            onTypeChange = { onIntent(AssistantUiIntent.UpdateDraftType(it)) },
            onCategoryChange = { onIntent(AssistantUiIntent.UpdateDraftCategory(it)) },
            onNoteChange = { onIntent(AssistantUiIntent.UpdateDraftNote(it)) },
            onPaymentMethodChange = { onIntent(AssistantUiIntent.UpdateDraftPaymentMethod(it)) },
            onConfirm = { onIntent(AssistantUiIntent.ConfirmDraft) },
            onDismiss = { onIntent(AssistantUiIntent.DismissDraft) },
        )
    }
    if (state.showConsentDialog) CloudConsentDialog(onAnswer = { onIntent(AssistantUiIntent.ConsentAnswered(it)) })
    state.mealBudget?.let { budget ->
        MealSuggestionsSheet(
            initialBudget = budget,
            recentMeals = state.recentMeals,
            motionEnabled = motionEnabled,
            onRecord = { name -> onIntent(AssistantUiIntent.StartExpense(categoryName = "Ăn uống", note = name)) },
            onDismiss = { onIntent(AssistantUiIntent.DismissMealSuggestions) },
        )
    }
}

private val SAVED_NOTICES = setOf("Đã lưu giao dịch", "Đã cập nhật giao dịch")
private const val CHIP_UNDO = "Hoàn tác sửa"

@Composable
private fun localizedSuggestionLabel(command: String): String = when (command) {
    CHIP_UNDO -> stringResource(R.string.assistant_chip_undo)
    "Chi tiêu tháng này" -> stringResource(R.string.assistant_suggestion_spending_this_month)
    "Hôm nay tiêu bao nhiêu?" -> stringResource(R.string.assistant_quick_stats_today_spending)
    "So với tháng trước" -> stringResource(R.string.assistant_suggestion_compare_last_month)
    "Ăn trưa 35k" -> stringResource(R.string.assistant_suggestion_lunch_35k)
    "Tiêu nhiều nhất vào gì" -> stringResource(R.string.assistant_suggestion_top_spending)
    "Hủy" -> stringResource(R.string.assistant_action_cancel)
    "Còn tháng trước?" -> stringResource(R.string.assistant_suggestion_what_about_last_month)
    "Còn tháng này?" -> stringResource(R.string.assistant_suggestion_what_about_this_month)
    "Lập kế hoạch tháng tới" -> stringResource(R.string.assistant_quick_stats_plan_next_month)
    "Dự báo cuối tháng" -> stringResource(R.string.assistant_quick_stats_month_forecast)
    "Khoản chi định kỳ" -> stringResource(R.string.assistant_quick_stats_recurring_spending)
    "Vì sao tăng?" -> stringResource(R.string.assistant_suggestion_why_increased)
    "Nếu giảm 20%?" -> stringResource(R.string.assistant_suggestion_if_cut_20)
    else -> command
}

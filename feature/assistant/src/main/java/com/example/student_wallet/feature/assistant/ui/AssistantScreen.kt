package com.example.student_wallet.feature.assistant.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.feature.assistant.ui.components.AssistantInputBar
import com.example.student_wallet.feature.assistant.ui.components.AssistantMascot
import com.example.student_wallet.feature.assistant.ui.components.AssistantWelcome
import com.example.student_wallet.feature.assistant.ui.components.ChatBubble
import com.example.student_wallet.feature.assistant.ui.components.CloudConsentDialog
import com.example.student_wallet.feature.assistant.ui.components.DraftTransactionSheet
import com.example.student_wallet.feature.assistant.ui.components.MascotPose
import com.example.student_wallet.feature.assistant.ui.components.MealSuggestionsSheet
import com.example.student_wallet.feature.assistant.ui.components.SuggestionChipsRow
import com.example.student_wallet.feature.assistant.ui.components.ThinkingBubble
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

@Composable
fun AssistantScreen(onBack: () -> Unit) {
    val viewModel: AssistantViewModel = koinViewModel()
    AssistantContent(viewModel = viewModel, onBack = onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssistantContent(viewModel: AssistantViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val inputFocus = remember { FocusRequester() }
    val onIntent = viewModel::onIntent

    LaunchedEffect(context) {
        onIntent(AssistantUiIntent.VoiceAvailabilityChanged(SpeechRecognizer.isRecognitionAvailable(context)))
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is AssistantEffect.ShowSnackbar -> {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(effect.message)
                }
            }
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            onIntent(AssistantUiIntent.VoiceResult(spoken))
        }
    }
    val launchSpeech: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói câu hỏi hoặc khoản chi của bạn")
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            scope.launch { snackbarHostState.showSnackbar("Thiết bị không hỗ trợ nhập giọng nói") }
        }
    }

    val listState = rememberLazyListState()
    val draftAction = remember { BringIntoViewRequester() }
    val conversation = state.messages.drop(1)
    val welcomeMessage = state.messages.firstOrNull()?.takeIf { conversation.isEmpty() }
    val itemCount = conversation.size + (if (welcomeMessage != null) 1 else 0) + (if (state.isThinking) 1 else 0)
    val latestMessage = conversation.lastOrNull()
    val pendingDraft = latestMessage?.cards?.any { it is AnswerCard.DraftTransaction && it.draft.id == 0L } == true

    // The host Scaffold already pads this screen above its bottom bar, so only the part of the
    // keyboard that overlaps this screen is added as padding.
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    var gapBelowPx by remember { mutableIntStateOf(0) }
    val imeOverlapDp = with(density) { (imeBottomPx - gapBelowPx).coerceAtLeast(0).toDp() }
    val keyboardOverlapsDraft = pendingDraft && imeOverlapDp > 0.dp
    LaunchedEffect(itemCount, latestMessage?.id, keyboardOverlapsDraft) {
        if (itemCount > 0) {
            listState.animateScrollToItem(itemCount - 1)
            if (pendingDraft && !state.isThinking) draftAction.bringIntoView()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Trợ lý AI") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .onGloballyPositioned { coordinates ->
                    val rootHeight = coordinates.findRootCoordinates().size.height
                    val bottom = coordinates.positionInRoot().y + coordinates.size.height
                    gapBelowPx = (rootHeight - bottom).roundToInt().coerceAtLeast(0)
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = imeOverlapDp),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    welcomeMessage?.let { welcome ->
                        item(key = welcome.id) {
                            AssistantWelcome(
                                message = welcome.text,
                                onMeals = { onIntent(AssistantUiIntent.OpenMealSuggestions) },
                                onQuickEntry = {
                                    inputFocus.requestFocus()
                                    keyboard?.show()
                                },
                                onSpending = {
                                    onIntent(AssistantUiIntent.SuggestionClicked("Chi tiêu tháng này"))
                                },
                            )
                        }
                    }
                    items(conversation, key = { it.id }) { message ->
                        ChatBubble(
                            message = message,
                            currency = state.currency,
                            onOpenDraft = { draft -> onIntent(AssistantUiIntent.OpenDraft(message.id, draft)) },
                            onStartExpense = { onIntent(AssistantUiIntent.StartExpense(categoryName = it)) },
                            onReport = { onIntent(AssistantUiIntent.ReportMessage(message.id)) },
                            draftActionModifier = if (pendingDraft && message.id == latestMessage?.id) {
                                Modifier.bringIntoViewRequester(draftAction)
                            } else Modifier,
                        )
                    }
                    if (state.isThinking) {
                        item(key = "thinking") { ThinkingBubble() }
                    }
                }

                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AssistantMascot(Modifier.size(32.dp), pose = MascotPose.WAVE)
                            Text(data.visuals.message)
                        }
                    }
                }

                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                    Column(modifier = Modifier.padding(top = 8.dp)) {
                        if (conversation.isNotEmpty()) {
                            SuggestionChipsRow(
                                suggestions = listOf("Gợi ý món") + state.suggestions,
                                enabled = !state.isThinking,
                                onClick = { suggestion ->
                                    if (suggestion == "Gợi ý món") {
                                        keyboard?.hide()
                                        onIntent(AssistantUiIntent.OpenMealSuggestions)
                                    } else {
                                        onIntent(AssistantUiIntent.SuggestionClicked(suggestion))
                                    }
                                },
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(top = 4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        )
                        AssistantInputBar(
                            text = state.input,
                            enabled = !state.isThinking,
                            voiceAvailable = state.voiceAvailable,
                            onTextChange = { onIntent(AssistantUiIntent.UpdateInput(it)) },
                            onSend = {
                                keyboard?.hide()
                                onIntent(AssistantUiIntent.SendMessage(state.input))
                            },
                            onMic = launchSpeech,
                            inputFocus = inputFocus,
                        )
                    }
                }
            }
        }
    }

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

    if (state.showConsentDialog) {
        CloudConsentDialog(onAnswer = { onIntent(AssistantUiIntent.ConsentAnswered(it)) })
    }

    state.mealBudget?.let { budget ->
        MealSuggestionsSheet(
            budget,
            onRecord = { name -> onIntent(AssistantUiIntent.StartExpense(categoryName = "Ăn uống", note = name)) },
            onDismiss = { onIntent(AssistantUiIntent.DismissMealSuggestions) },
        )
    }
}

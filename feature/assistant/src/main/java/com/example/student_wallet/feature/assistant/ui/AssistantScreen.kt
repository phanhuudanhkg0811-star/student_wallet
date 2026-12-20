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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.ui.components.AssistantInputBar
import com.example.student_wallet.feature.assistant.ui.components.AssistantMascot
import com.example.student_wallet.feature.assistant.ui.components.AssistantWelcome
import com.example.student_wallet.feature.assistant.ui.components.CelebratingMascot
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
import kotlin.math.roundToInt

@Composable
fun AssistantScreen(openMealSuggestionsOnEntry: Boolean = false, onBack: () -> Unit) {
    val viewModel: AssistantViewModel = koinViewModel()
    var mealSuggestionsOpened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openMealSuggestionsOnEntry) {
        if (openMealSuggestionsOnEntry && !mealSuggestionsOpened) {
            mealSuggestionsOpened = true
            viewModel.onIntent(AssistantUiIntent.OpenMealSuggestions)
        }
    }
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
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val inForeground = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val motionEnabled = rememberAssistantMotionEnabled(inForeground)
    val onIntent = viewModel::onIntent
    // Keep keystrokes synchronous. The combined ViewModel flow can lag behind IME edits.
    val inputFocus = remember { FocusRequester() }
    var quickEntry by rememberSaveable { mutableStateOf(false) }
    val composer = remember { TextFieldState(state.input) }
    LaunchedEffect(composer) {
        snapshotFlow { composer.text.toString() }.collect { onIntent(AssistantUiIntent.UpdateInput(it)) }
    }
    var showQuickStats by rememberSaveable { mutableStateOf(false) }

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
            putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.assistant_voice_prompt))
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.assistant_voice_not_supported))
            }
        }
    }

    val listState = rememberLazyListState()
    val draftAction = remember { BringIntoViewRequester() }
    val conversation = state.messages.drop(1)
    val welcomeMessage = state.messages.firstOrNull()?.takeIf { conversation.isEmpty() }
    val itemCount = conversation.size + (if (welcomeMessage != null) 1 else 0) + (if (state.isThinking) 1 else 0)
    val latestMessage = conversation.lastOrNull()
    val pendingDraft = latestMessage?.cards?.any { it is AnswerCard.Batch || it is AnswerCard.DraftTransaction && it.draft.id == 0L } == true

    // The host Scaffold already pads this screen above its bottom bar, so only the part of the
    // keyboard that overlaps this screen is added as padding.
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    var gapBelowPx by remember { mutableIntStateOf(0) }
    val imeOverlapDp = with(density) { (imeBottomPx - gapBelowPx).coerceAtLeast(0).toDp() }
    val typing = imeBottomPx > 0
    LaunchedEffect(typing, welcomeMessage == null) {
        if (!typing || welcomeMessage == null) quickEntry = false
    }
    val keyboardOverlapsDraft = pendingDraft && imeOverlapDp > 0.dp
    LaunchedEffect(itemCount, latestMessage?.id, keyboardOverlapsDraft) {
        if (itemCount > 0) {
            if (motionEnabled) {
                listState.animateScrollToItem(itemCount - 1)
            } else {
                listState.scrollToItem(itemCount - 1)
            }
            if (pendingDraft && !state.isThinking) draftAction.bringIntoView()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.assistant_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.assistant_back),
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            keyboard?.hide()
                            showQuickStats = true
                        },
                        enabled = !state.isThinking && state.busyMessage == null,
                    ) {
                        Text(stringResource(R.string.assistant_quick_stats_title))
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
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
                    verticalArrangement = if (welcomeMessage != null) Arrangement.Center else Arrangement.spacedBy(12.dp),
                ) {
                    welcomeMessage?.let { welcome ->
                        item(key = welcome.id) {
                            AssistantWelcome(
                                message = if (welcome.text == AssistantDefaults.WELCOME_TEXT) {
                                    stringResource(R.string.assistant_welcome_subtitle)
                                } else {
                                    welcome.text
                                },
                                motionEnabled = motionEnabled,
                                typing = typing,
                                quickEntry = quickEntry,
                                onManualEntry = {
                                    keyboard?.hide()
                                    quickEntry = false
                                    onIntent(AssistantUiIntent.StartExpense())
                                },
                                onPlan = { onIntent(AssistantUiIntent.SuggestionClicked("Lập kế hoạch tháng tới")) },
                                onMeals = { onIntent(AssistantUiIntent.OpenMealSuggestions) },
                                onQuickEntry = {
                                    quickEntry = true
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
                            send = onIntent,
                            busy = state.busyMessage != null || state.isThinking,
                            motion = motionEnabled,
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
                        item(key = "thinking") { ThinkingBubble(motionEnabled = motionEnabled, cloud = state.isUsingCloud) }
                    }
                }

                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val saved = data.visuals.message == "Đã lưu giao dịch" ||
                                data.visuals.message == "Đã cập nhật giao dịch"
                            if (saved) {
                                key(data) { CelebratingMascot(motionEnabled, Modifier.size(32.dp)) }
                            } else {
                                AssistantMascot(Modifier.size(32.dp))
                            }
                            Text(data.visuals.message)
                        }
                    }
                }

                Surface(color = MaterialTheme.colorScheme.background) {
                    Column {
                        if (conversation.isNotEmpty()) {
                            SuggestionChipsRow(
                                suggestions = buildList {
                                    if (state.canUndo) add(CHIP_UNDO)
                                    addAll(state.suggestions)
                                    add(CHIP_MEAL_SUGGESTIONS)
                                    add(CHIP_RESTART)
                                }.distinct(),
                                enabled = !state.isThinking && state.busyMessage == null,
                                labelFor = { localizedSuggestionLabel(it) },
                                onClick = { suggestion ->
                                    if (suggestion == CHIP_MEAL_SUGGESTIONS) {
                                        keyboard?.hide()
                                        onIntent(AssistantUiIntent.OpenMealSuggestions)
                                    } else {
                                        onIntent(AssistantUiIntent.SuggestionClicked(suggestion))
                                    }
                                },
                            )
                        }
                        AssistantInputBar(
                            inputFocus = inputFocus,
                            quickEntry = quickEntry && welcomeMessage != null,
                            composer = composer,
                            enabled = !state.isThinking && state.busyMessage == null,
                            voiceAvailable = state.voiceAvailable,
                            onSend = {
                                keyboard?.hide()
                                onIntent(AssistantUiIntent.SendMessage(composer.text.toString()))
                                composer.clearText()
                            },
                            onMic = launchSpeech,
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

    if (showQuickStats) {
        QuickStatsSheet(
            cloudCallsToday = state.cloudCallsToday,
            tokens = state.tokensToday,
            consent = state.cloudConsent,
            setConsent = { onIntent(AssistantUiIntent.SetConsent(it)) },
            shareLabel = state.shareTaskLabel,
            onShare = { onIntent(AssistantUiIntent.ShareTaskLabel(it)) },
            dailyCloudLimit = state.dailyCloudLimit,
            onSelect = { question ->
                showQuickStats = false
                onIntent(AssistantUiIntent.SuggestionClicked(question))
            },
            onDismiss = { showQuickStats = false },
        )
    }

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

private const val CHIP_UNDO = "Hoàn tác sửa"
private const val CHIP_MEAL_SUGGESTIONS = "Gợi ý món"
private const val CHIP_RESTART = "Bắt đầu lại"

@Composable
private fun localizedSuggestionLabel(command: String): String = when (command) {
    CHIP_UNDO -> stringResource(R.string.assistant_chip_undo)
    CHIP_MEAL_SUGGESTIONS -> stringResource(R.string.assistant_chip_meal_suggestions)
    CHIP_RESTART -> stringResource(R.string.assistant_chip_restart)
    "Chi tiêu tháng này" -> stringResource(R.string.assistant_suggestion_spending_this_month)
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

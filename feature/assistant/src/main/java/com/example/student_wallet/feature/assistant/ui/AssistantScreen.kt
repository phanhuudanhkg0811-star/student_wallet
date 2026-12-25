package com.example.student_wallet.feature.assistant.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.ui.components.AssistantWelcome
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(openMealSuggestionsOnEntry: Boolean = false, host: AssistantHost = AssistantHost(), onBack: () -> Unit) {
    val viewModel = sharedAssistantViewModel(host)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val controls = rememberChatControls(viewModel, state, host)
    val keyboard = LocalSoftwareKeyboardController.current
    val onIntent = viewModel::onIntent
    var mealSuggestionsOpened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openMealSuggestionsOnEntry) {
        if (openMealSuggestionsOnEntry && !mealSuggestionsOpened) {
            mealSuggestionsOpened = true
            onIntent(AssistantUiIntent.OpenMealSuggestions)
        }
    }

    // The host Scaffold already pads this screen above its bottom bar, so only the part of the
    // keyboard that overlaps this screen is added as padding.
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    var gapBelowPx by remember { mutableIntStateOf(0) }
    val imeOverlap = with(density) { (imeBottomPx - gapBelowPx).coerceAtLeast(0).toDp() }
    val typing = imeBottomPx > 0
    val fresh = state.messages.size == 1
    var quickEntry by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(typing, fresh) { if (!typing || !fresh) quickEntry = false }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.assistant_title))
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.assistant_back))
                    }
                },
                actions = { ChatMenu(state, controls) { onIntent(AssistantUiIntent.OpenMealSuggestions) } },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        ChatPane(
            viewModel = viewModel,
            state = state,
            controls = controls,
            keyboardOpen = imeOverlap > 0.dp,
            quickEntry = quickEntry && fresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .onGloballyPositioned { coordinates ->
                    val rootHeight = coordinates.findRootCoordinates().size.height
                    val bottom = coordinates.positionInRoot().y + coordinates.size.height
                    gapBelowPx = (rootHeight - bottom).roundToInt().coerceAtLeast(0)
                }
                .padding(bottom = imeOverlap),
        ) {
            AssistantWelcome(
                message = stringResource(R.string.assistant_welcome_subtitle),
                motionEnabled = controls.motionEnabled,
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
                    controls.inputFocus.requestFocus()
                    keyboard?.show()
                },
                onSpending = { onIntent(AssistantUiIntent.SuggestionClicked("Chi tiêu tháng này")) },
                onScan = { host.open(AppDestination(AppPlace.RECEIPT_CAPTURE)) }.takeIf { AppPlace.RECEIPT_CAPTURE in host.places },
            )
        }
    }
}

@Composable
private fun ChatMenu(state: AssistantUiState, controls: ChatControls, onMeals: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.assistant_menu)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        val idle = !state.isThinking && state.busyMessage == null
        @Composable
        fun entry(label: Int, enabled: Boolean, onClick: () -> Unit) = DropdownMenuItem(
            text = { Text(stringResource(label)) },
            enabled = enabled,
            onClick = {
                open = false
                onClick()
            },
        )
        entry(R.string.assistant_quick_stats_title, idle, controls.openStats)
        entry(R.string.assistant_chip_meal_suggestions, idle, onMeals)
        entry(R.string.assistant_manage_title, true, controls.openSettings)
        entry(R.string.assistant_new_chat, idle && state.messages.size > 1, controls.askNewChat)
    }
}

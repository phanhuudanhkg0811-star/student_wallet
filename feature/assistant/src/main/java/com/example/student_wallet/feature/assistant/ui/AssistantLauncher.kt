package com.example.student_wallet.feature.assistant.ui

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.ui.components.FloatingDancingMascot
import com.example.student_wallet.feature.assistant.ui.components.MascotPose
import com.example.student_wallet.feature.assistant.ui.components.rememberAssistantMotionEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime

/** Enough to look alive after it appears without keeping the screen drawing. */
private const val RESTING_BLINKS = 6
private const val BUDGET_ALERT_CHANNEL = "budget_threshold_alerts"
private data class BudgetNotice(val key: String, val message: String?)
private data class LauncherBubble(
    val key: String,
    val title: String,
    val action: String,
    val isAlert: Boolean = false,
)

/**
 * The robot over the wallet. It greets once when the user comes back to the app, points out a budget alert, and otherwise
 * stands still. A tap opens a small chat over the current screen; [onOpenAssistant] leads to the full one with the same chat.
 */
@Composable
fun AssistantLauncher(
    visible: Boolean,
    isHome: Boolean,
    isBudgetOpen: Boolean,
    isFirstWalletVisit: Boolean,
    onOpenAssistant: () -> Unit,
    onOpenMealSuggestions: () -> Unit,
    onOpenBudget: () -> Unit,
    host: AssistantHost = AssistantHost(),
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val notifications = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var inForeground by remember { mutableStateOf(false) }
    var session by remember { mutableIntStateOf(0) }
    // Saveable, so turning the phone or coming back from another tab does not greet a second time.
    var greeted by rememberSaveable { mutableStateOf(false) }
    var tippedSession by rememberSaveable { mutableIntStateOf(-1) }
    var activePrompt by remember { mutableStateOf<MascotPrompt?>(null) }
    var latestNotice by remember { mutableStateOf<BudgetNotice?>(null) }
    var openedNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var nudgedNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var quickChat by rememberSaveable { mutableStateOf(false) }
    var question by remember { mutableStateOf<String?>(null) }
    val motionEnabled = rememberAssistantMotionEnabled(inForeground && visible)

    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        session++
        inForeground = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        inForeground = false
        // A rotation stops the screen as well, but it is not leaving the app.
        if (context.findActivity()?.isChangingConfigurations != true) greeted = false
    }

    LaunchedEffect(inForeground, visible, isHome, isBudgetOpen) {
        activePrompt = null
        if (!inForeground || !visible) return@LaunchedEffect
        val prompt = when {
            isHome && !greeted -> {
                greeted = true
                MascotCheckInPrompts.greetingForHour(hour = LocalTime.now().hour, isFirstWalletVisit = isFirstWalletVisit, session = session)
            }
            isBudgetOpen && tippedSession != session -> {
                tippedSession = session
                MascotCheckInPrompts.budgetTip(session)
            }
            else -> return@LaunchedEffect
        }
        try {
            delay(650)
            activePrompt = prompt
            delay(4_600)
        } finally {
            activePrompt = null
        }
    }

    LaunchedEffect(inForeground, visible, notifications) {
        latestNotice = null
        if (!inForeground || !visible || notifications == null) return@LaunchedEffect
        while (isActive) {
            // Inspect only Student Wallet's active budget notifications, without requesting listener access.
            latestNotice = withContext(Dispatchers.IO) {
                notifications.activeNotifications
                    .filter { it.notification.channelId == BUDGET_ALERT_CHANNEL }
                    .maxByOrNull { it.postTime }
                    ?.let { entry ->
                        val message = entry.notification.extras.getCharSequence(Notification.EXTRA_TEXT)
                            ?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                        BudgetNotice("${entry.key}/${entry.postTime}", message)
                    }
            }
            delay(4_000)
        }
    }

    // Leaving for another screen or locking the app takes the sheet along.
    if (!visible) return

    if (quickChat) {
        QuickChatSheet(
            host = host,
            question = question,
            onAsked = { question = null },
            onExpand = {
                quickChat = false
                onOpenAssistant()
            },
            onDismiss = { quickChat = false },
        )
    }

    val notice = latestNotice?.takeIf { inForeground && !isBudgetOpen && it.key != openedNotice }
    val shownPrompt = if (notice == null && inForeground && !quickChat) activePrompt else null
    val cue = notice?.key ?: shownPrompt?.key

    var pose by remember { mutableStateOf(MascotPose.IDLE) }
    val jumpDp = remember { Animatable(0f) }
    val swayDp = remember { Animatable(0f) }
    val tiltDeg = remember { Animatable(0f) }
    val squashFactor = remember { Animatable(0f) }
    val sparkleProgress = remember { Animatable(0f) }

    // One wave when there is something to say, then a few blinks, then rest. Nothing runs while it is out of sight.
    LaunchedEffect(motionEnabled, cue != null, notice?.key) {
        pose = MascotPose.IDLE
        for (value in listOf(jumpDp, swayDp, tiltDeg, squashFactor, sparkleProgress)) value.snapTo(0f)
        if (!motionEnabled) return@LaunchedEffect
        val fresh = notice != null && notice.key != nudgedNotice
        if (fresh) nudgedNotice = notice.key
        if (fresh || shownPrompt != null) playWaveHop({ pose = it }, jumpDp, swayDp, tiltDeg, squashFactor, sparkleProgress)
        repeat(RESTING_BLINKS) {
            delay(5_000)
            pose = MascotPose.BLINK
            delay(140)
            pose = MascotPose.IDLE
        }
    }

    val bubble = when {
        notice != null -> LauncherBubble(
            key = notice.key,
            title = notice.message ?: stringResource(R.string.assistant_launcher_budget_alert_fallback),
            action = stringResource(R.string.assistant_launcher_view_budget),
            isAlert = true,
        )
        shownPrompt != null -> {
            val (title, action) = localizedMascotPrompt(shownPrompt)
            LauncherBubble(
                key = shownPrompt.key,
                title = title,
                action = action,
                isAlert = false,
            )
        }
        else -> null
    }

    val openBubble = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (notice != null && openedNotice != notice.key) {
            openedNotice = notice.key
            onOpenBudget()
        } else if (shownPrompt != null) {
            val targetAction = shownPrompt.action
            activePrompt = null
            when (targetAction) {
                MascotPromptAction.OPEN_MEAL_SUGGESTIONS -> onOpenMealSuggestions()
                MascotPromptAction.OPEN_ASSISTANT -> {
                    question = shownPrompt.question
                    quickChat = true
                }
            }
        }
    }

    val mascotInteraction = remember { MutableInteractionSource() }
    val mascotPressed by mascotInteraction.collectIsPressedAsState()

    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (motionEnabled || bubble != null) {
            Box(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(bottom = 12.dp),
            ) {
                if (motionEnabled) {
                    AnimatedContent(
                        targetState = bubble,
                        contentKey = { it?.key },
                        contentAlignment = Alignment.BottomEnd,
                        transitionSpec = {
                            val origin = TransformOrigin(1f, 1f)
                            val enter = fadeIn(tween(200)) + scaleIn(
                                animationSpec = spring(
                                    dampingRatio = 0.68f,
                                    stiffness = Spring.StiffnessMedium,
                                ),
                                initialScale = 0.86f,
                                transformOrigin = origin,
                            )
                            val exit = fadeOut(tween(150)) + scaleOut(tween(150), 0.90f, origin)
                            enter.togetherWith(exit).using(null)
                        },
                        label = "assistantBubble",
                    ) { shown ->
                        if (shown != null) LauncherHint(shown, shown == bubble, openBubble)
                    }
                } else if (bubble != null) {
                    LauncherHint(bubble, true, openBubble)
                }
            }
        }

        val assistantContentDescription = stringResource(R.string.assistant_title)
        Box(
            modifier = Modifier
                .size(width = 74.dp, height = 80.dp)
                .semantics {
                    contentDescription = assistantContentDescription
                    role = Role.Button
                }
                .clickable(
                    interactionSource = mascotInteraction,
                    indication = null,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        activePrompt = null
                        quickChat = true
                    },
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            FloatingDancingMascot(
                pose = if (motionEnabled) pose else MascotPose.IDLE,
                jumpDp = if (motionEnabled) jumpDp.value else 0f,
                swayDp = if (motionEnabled) swayDp.value else 0f,
                tiltDeg = if (motionEnabled) tiltDeg.value else 0f,
                squashFactor = if (motionEnabled) squashFactor.value else 0f,
                sparkleProgress = if (motionEnabled) sparkleProgress.value else 0f,
                pressed = mascotPressed,
                modifier = Modifier.size(width = 74.dp, height = 80.dp),
                spriteSize = 66.dp,
            )
        }
    }
}

private suspend fun playWaveHop(
    setPose: (MascotPose) -> Unit,
    jumpDp: Animatable<Float, *>,
    swayDp: Animatable<Float, *>,
    tiltDeg: Animatable<Float, *>,
    squashFactor: Animatable<Float, *>,
    sparkleProgress: Animatable<Float, *>,
) = coroutineScope {
    val sparkleJob = launch {
        sparkleProgress.snapTo(0f)
        sparkleProgress.animateTo(1f, tween(860, easing = FastOutSlowInEasing))
        sparkleProgress.snapTo(0f)
    }

    squashFactor.animateTo(0.75f, tween(95))
    setPose(MascotPose.WAVE)
    coroutineScope {
        launch { squashFactor.animateTo(-0.5f, tween(160)) }
        launch { jumpDp.animateTo(10f, tween(160, easing = FastOutSlowInEasing)) }
        launch { tiltDeg.animateTo(11f, tween(160)) }
    }
    coroutineScope {
        launch { jumpDp.animateTo(2.5f, tween(150)) }
        launch { tiltDeg.animateTo(-9f, tween(150)) }
        launch { swayDp.animateTo(-2.5f, tween(150)) }
    }
    coroutineScope {
        launch { jumpDp.animateTo(6.5f, tween(150)) }
        launch { tiltDeg.animateTo(9f, tween(150)) }
        launch { swayDp.animateTo(2.5f, tween(150)) }
    }
    coroutineScope {
        launch { jumpDp.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium)) }
        launch { swayDp.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)) }
        launch { tiltDeg.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)) }
        launch { squashFactor.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)) }
    }
    delay(160)
    setPose(MascotPose.IDLE)
    sparkleJob.join()
}

@Composable
private fun localizedMascotPrompt(prompt: MascotPrompt): Pair<String, String> {
    return when (prompt.key) {
        "greeting_first_visit" -> stringResource(R.string.assistant_mascot_greeting_first_visit_title) to
            stringResource(R.string.assistant_mascot_greeting_first_visit_action)
        "greeting_morning" -> stringResource(R.string.assistant_mascot_greeting_morning_title) to
            stringResource(R.string.assistant_mascot_greeting_morning_action)
        "greeting_lunch" -> stringResource(R.string.assistant_mascot_greeting_lunch_title) to
            stringResource(R.string.assistant_mascot_greeting_lunch_action)
        "greeting_afternoon" -> stringResource(R.string.assistant_mascot_greeting_afternoon_title) to
            stringResource(R.string.assistant_mascot_greeting_afternoon_action)
        "greeting_evening" -> stringResource(R.string.assistant_mascot_greeting_evening_title) to
            stringResource(R.string.assistant_mascot_greeting_evening_action)
        "greeting_night" -> stringResource(R.string.assistant_mascot_greeting_night_title) to
            stringResource(R.string.assistant_mascot_greeting_night_action)
        "checkin_budget_tip" -> stringResource(R.string.assistant_mascot_checkin_budget_tip_title) to
            stringResource(R.string.assistant_mascot_checkin_budget_tip_action)
        "checkin_budget_plan" -> stringResource(R.string.assistant_mascot_checkin_budget_plan_title) to
            stringResource(R.string.assistant_mascot_checkin_budget_plan_action)
        else -> prompt.title to prompt.actionLabel
    }
}

@Composable
private fun LauncherHint(bubble: LauncherBubble, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val borderColor = if (bubble.isAlert) {
        colors.error.copy(alpha = 0.45f)
    } else {
        colors.primary.copy(alpha = 0.30f)
    }
    val accentColor = if (bubble.isAlert) colors.error else colors.primary

    Surface(
        onClick = onClick,
        enabled = active,
        modifier = Modifier.widthIn(max = 244.dp).semantics {
            if (active) liveRegion = LiveRegionMode.Polite
            else hideFromAccessibility()
        },
        shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                )
                Text(
                    text = bubble.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.onSurface,
                )
            }
            Text(
                text = bubble.action,
                color = accentColor,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

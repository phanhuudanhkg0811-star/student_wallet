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

private const val BUDGET_ALERT_CHANNEL = "budget_threshold_alerts"
private data class BudgetNotice(val key: String, val message: String?)
private data class LauncherBubble(
    val key: String,
    val title: String,
    val action: String,
    val isAlert: Boolean = false,
)

@Composable
fun AssistantLauncher(
    visible: Boolean,
    isHome: Boolean,
    isBudgetOpen: Boolean,
    isFirstWalletVisit: Boolean,
    onOpenAssistant: () -> Unit,
    onOpenMealSuggestions: () -> Unit,
    onOpenBudget: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val notifications = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var inForeground by remember { mutableStateOf(false) }
    var session by remember { mutableIntStateOf(0) }
    var greetedSession by remember { mutableIntStateOf(-1) }
    var activePrompt by remember { mutableStateOf<MascotPrompt?>(null) }
    var checkInCounter by rememberSaveable { mutableIntStateOf(0) }
    var latestNotice by remember { mutableStateOf<BudgetNotice?>(null) }
    var openedNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var nudgedNotice by rememberSaveable { mutableStateOf<String?>(null) }
    val motionEnabled = rememberAssistantMotionEnabled(inForeground && visible)

    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        session++
        inForeground = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { inForeground = false }

    // Initial greeting + periodic friendly check-ins while the mascot is visible in foreground.
    LaunchedEffect(inForeground, visible, isHome, isBudgetOpen, session) {
        if (!inForeground || !visible) {
            activePrompt = null
            return@LaunchedEffect
        }
        try {
            if (isHome && greetedSession != session) {
                greetedSession = session
                delay(650)
                activePrompt = MascotCheckInPrompts.greetingForHour(
                    hour = LocalTime.now().hour,
                    isFirstWalletVisit = isFirstWalletVisit,
                    session = session,
                )
                delay(4_600)
                activePrompt = null
            }

            while (isActive) {
                delay(14_000)
                val step = checkInCounter++
                activePrompt = MascotCheckInPrompts.nextCheckIn(
                    step = step,
                    isBudgetOpen = isBudgetOpen,
                    hour = LocalTime.now().hour,
                )
                delay(5_200)
                activePrompt = null
            }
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

    if (!visible) return

    val notice = latestNotice?.takeIf { inForeground && !isBudgetOpen && it.key != openedNotice }
    val shownPrompt = if (notice == null && inForeground) activePrompt else null
    // Only update cueKey on a new non-null notice/prompt so hiding the bubble never snaps a dance mid-hop.
    var activeCueKey by remember { mutableStateOf<String?>(null) }
    val incomingCueKey = notice?.key ?: shownPrompt?.key
    LaunchedEffect(incomingCueKey) {
        if (incomingCueKey != null) {
            activeCueKey = incomingCueKey
        }
    }

    var pose by remember { mutableStateOf(MascotPose.IDLE) }
    val jumpDp = remember { Animatable(0f) }
    val swayDp = remember { Animatable(0f) }
    val tiltDeg = remember { Animatable(0f) }
    val squashFactor = remember { Animatable(0f) }
    val sparkleProgress = remember { Animatable(0f) }

    // Continuous lively dance, hop, wave, and idle groove choreography.
    LaunchedEffect(motionEnabled, activeCueKey, session) {
        pose = MascotPose.IDLE
        jumpDp.snapTo(0f)
        swayDp.snapTo(0f)
        tiltDeg.snapTo(0f)
        squashFactor.snapTo(0f)
        sparkleProgress.snapTo(0f)
        if (!motionEnabled) return@LaunchedEffect

        // 1. Attention bounce when a new budget alert pops up
        if (notice != null && notice.key != nudgedNotice) {
            nudgedNotice = notice.key
            playWaveHop(
                setPose = { pose = it },
                jumpDp = jumpDp,
                swayDp = swayDp,
                tiltDeg = tiltDeg,
                squashFactor = squashFactor,
                sparkleProgress = sparkleProgress,
            )
        } else if (shownPrompt != null) {
            // 2. Cheerful wave + mini dance whenever asking/checking in on the user
            playWaveHop(
                setPose = { pose = it },
                jumpDp = jumpDp,
                swayDp = swayDp,
                tiltDeg = tiltDeg,
                squashFactor = squashFactor,
                sparkleProgress = sparkleProgress,
            )
        }

        // 3. Continuous alternating routines so the mascot always feels alive
        var routine = 0
        while (isActive) {
            // Soft floating breath + natural blink between dance moves
            playGentleGroove(
                setPose = { pose = it },
                jumpDp = jumpDp,
                tiltDeg = tiltDeg,
                squashFactor = squashFactor,
            )
            delay(950)

            when (routine % 4) {
                0 -> playHappyDance(
                    setPose = { pose = it },
                    jumpDp = jumpDp,
                    swayDp = swayDp,
                    tiltDeg = tiltDeg,
                    squashFactor = squashFactor,
                    sparkleProgress = sparkleProgress,
                )
                1 -> playDoubleHop(
                    setPose = { pose = it },
                    jumpDp = jumpDp,
                    tiltDeg = tiltDeg,
                    squashFactor = squashFactor,
                    sparkleProgress = sparkleProgress,
                )
                2 -> playCuriousPeek(
                    setPose = { pose = it },
                    jumpDp = jumpDp,
                    swayDp = swayDp,
                    tiltDeg = tiltDeg,
                )
                else -> playWaveHop(
                    setPose = { pose = it },
                    jumpDp = jumpDp,
                    swayDp = swayDp,
                    tiltDeg = tiltDeg,
                    squashFactor = squashFactor,
                    sparkleProgress = sparkleProgress,
                )
            }
            routine++
            delay(1_150)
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
                MascotPromptAction.OPEN_ASSISTANT -> onOpenAssistant()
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
                        onOpenAssistant()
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

private suspend fun playGentleGroove(
    setPose: (MascotPose) -> Unit,
    jumpDp: Animatable<Float, *>,
    tiltDeg: Animatable<Float, *>,
    squashFactor: Animatable<Float, *>,
) = coroutineScope {
    launch { jumpDp.animateTo(3.2f, tween(520, easing = FastOutSlowInEasing)) }
    launch { tiltDeg.animateTo(3.5f, tween(520, easing = FastOutSlowInEasing)) }
    launch { squashFactor.animateTo(-0.22f, tween(520, easing = FastOutSlowInEasing)) }
    delay(540)
    setPose(MascotPose.BLINK)
    delay(135)
    setPose(MascotPose.IDLE)
    launch { jumpDp.animateTo(0f, tween(520, easing = FastOutSlowInEasing)) }
    launch { tiltDeg.animateTo(-2.5f, tween(520, easing = FastOutSlowInEasing)) }
    launch { squashFactor.animateTo(0.18f, tween(520, easing = FastOutSlowInEasing)) }
    delay(540)
    launch { tiltDeg.animateTo(0f, tween(240)) }
    launch { squashFactor.animateTo(0f, tween(240)) }
}

private suspend fun playHappyDance(
    setPose: (MascotPose) -> Unit,
    jumpDp: Animatable<Float, *>,
    swayDp: Animatable<Float, *>,
    tiltDeg: Animatable<Float, *>,
    squashFactor: Animatable<Float, *>,
    sparkleProgress: Animatable<Float, *>,
) = coroutineScope {
    val sparkleJob = launch {
        sparkleProgress.snapTo(0f)
        sparkleProgress.animateTo(1f, tween(1_250, easing = FastOutSlowInEasing))
        sparkleProgress.snapTo(0f)
    }

    // Beat 1: squash -> sway-hop left with WAVE
    squashFactor.animateTo(0.85f, tween(110))
    setPose(MascotPose.WAVE)
    coroutineScope {
        launch { squashFactor.animateTo(-0.55f, tween(180)) }
        launch { jumpDp.animateTo(8.5f, tween(180, easing = FastOutSlowInEasing)) }
        launch { swayDp.animateTo(-5f, tween(180, easing = FastOutSlowInEasing)) }
        launch { tiltDeg.animateTo(-12f, tween(180, easing = FastOutSlowInEasing)) }
    }
    coroutineScope {
        launch { jumpDp.animateTo(0f, tween(160, easing = FastOutSlowInEasing)) }
        launch { squashFactor.animateTo(0.75f, tween(160)) }
        launch { swayDp.animateTo(0f, tween(160)) }
    }

    // Beat 2: sway-hop right with happy ^_^ eyes
    setPose(MascotPose.BLINK)
    coroutineScope {
        launch { squashFactor.animateTo(-0.55f, tween(180)) }
        launch { jumpDp.animateTo(9.5f, tween(180, easing = FastOutSlowInEasing)) }
        launch { swayDp.animateTo(5f, tween(180, easing = FastOutSlowInEasing)) }
        launch { tiltDeg.animateTo(12f, tween(180, easing = FastOutSlowInEasing)) }
    }
    coroutineScope {
        launch { jumpDp.animateTo(0f, tween(160, easing = FastOutSlowInEasing)) }
        launch { squashFactor.animateTo(0.70f, tween(160)) }
        launch { swayDp.animateTo(0f, tween(160)) }
    }

    // Beat 3: playful mini-hop left -> settle center
    setPose(MascotPose.WAVE)
    coroutineScope {
        launch { squashFactor.animateTo(-0.35f, tween(160)) }
        launch { jumpDp.animateTo(6f, tween(160, easing = FastOutSlowInEasing)) }
        launch { swayDp.animateTo(-3f, tween(160)) }
        launch { tiltDeg.animateTo(-8f, tween(160)) }
    }
    coroutineScope {
        launch { jumpDp.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium)) }
        launch { swayDp.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)) }
        launch { tiltDeg.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)) }
        launch { squashFactor.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)) }
    }
    setPose(MascotPose.IDLE)
    sparkleJob.join()
}

private suspend fun playDoubleHop(
    setPose: (MascotPose) -> Unit,
    jumpDp: Animatable<Float, *>,
    tiltDeg: Animatable<Float, *>,
    squashFactor: Animatable<Float, *>,
    sparkleProgress: Animatable<Float, *>,
) = coroutineScope {
    val sparkleJob = launch {
        sparkleProgress.snapTo(0f)
        sparkleProgress.animateTo(1f, tween(920, easing = FastOutSlowInEasing))
        sparkleProgress.snapTo(0f)
    }

    // Hop 1: big joyful leap
    squashFactor.animateTo(0.95f, tween(110))
    setPose(MascotPose.BLINK)
    coroutineScope {
        launch { squashFactor.animateTo(-0.75f, tween(190)) }
        launch { jumpDp.animateTo(13.5f, tween(190, easing = FastOutSlowInEasing)) }
        launch { tiltDeg.animateTo(6f, tween(190)) }
    }
    coroutineScope {
        launch { jumpDp.animateTo(0f, tween(175, easing = FastOutSlowInEasing)) }
        launch { squashFactor.animateTo(0.85f, tween(175)) }
        launch { tiltDeg.animateTo(-4f, tween(175)) }
    }

    // Hop 2: follow-up wave hop
    setPose(MascotPose.WAVE)
    coroutineScope {
        launch { squashFactor.animateTo(-0.45f, tween(160)) }
        launch { jumpDp.animateTo(8.5f, tween(160, easing = FastOutSlowInEasing)) }
        launch { tiltDeg.animateTo(9f, tween(160)) }
    }
    coroutineScope {
        launch { jumpDp.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)) }
        launch { squashFactor.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)) }
        launch { tiltDeg.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)) }
    }
    setPose(MascotPose.IDLE)
    sparkleJob.join()
}

private suspend fun playCuriousPeek(
    setPose: (MascotPose) -> Unit,
    jumpDp: Animatable<Float, *>,
    swayDp: Animatable<Float, *>,
    tiltDeg: Animatable<Float, *>,
) = coroutineScope {
    coroutineScope {
        launch { swayDp.animateTo(-3.5f, tween(280, easing = FastOutSlowInEasing)) }
        launch { tiltDeg.animateTo(-9f, tween(280, easing = FastOutSlowInEasing)) }
        launch { jumpDp.animateTo(2.5f, tween(280)) }
    }
    delay(260)
    setPose(MascotPose.BLINK)
    delay(120)
    setPose(MascotPose.IDLE)
    delay(110)
    setPose(MascotPose.BLINK)
    delay(120)
    setPose(MascotPose.IDLE)
    coroutineScope {
        launch { swayDp.animateTo(3.5f, tween(340, easing = FastOutSlowInEasing)) }
        launch { tiltDeg.animateTo(8f, tween(340, easing = FastOutSlowInEasing)) }
    }
    delay(260)
    coroutineScope {
        launch { swayDp.animateTo(0f, tween(260)) }
        launch { tiltDeg.animateTo(0f, tween(260)) }
        launch { jumpDp.animateTo(0f, tween(260)) }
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
    val baseKey = if (prompt.key.startsWith("checkin_")) {
        prompt.key.substringBeforeLast('_')
    } else {
        prompt.key
    }
    return when (baseKey) {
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
        "checkin_bought" -> stringResource(R.string.assistant_mascot_checkin_bought_title) to
            stringResource(R.string.assistant_mascot_checkin_bought_action)
        "checkin_wallet_ok" -> stringResource(R.string.assistant_mascot_checkin_wallet_ok_title) to
            stringResource(R.string.assistant_mascot_checkin_wallet_ok_action)
        "checkin_meal" -> stringResource(R.string.assistant_mascot_checkin_meal_title) to
            stringResource(R.string.assistant_mascot_checkin_meal_action)
        "checkin_streak" -> stringResource(R.string.assistant_mascot_checkin_streak_title) to
            stringResource(R.string.assistant_mascot_checkin_streak_action)
        "checkin_plan" -> stringResource(R.string.assistant_mascot_checkin_plan_title) to
            stringResource(R.string.assistant_mascot_checkin_plan_action)
        "checkin_meal_now" -> stringResource(R.string.assistant_mascot_checkin_meal_now_title) to
            stringResource(R.string.assistant_mascot_checkin_meal_now_action)
        "checkin_bought_meal" -> stringResource(R.string.assistant_mascot_checkin_bought_meal_title) to
            stringResource(R.string.assistant_mascot_checkin_bought_meal_action)
        "checkin_wallet_meal" -> stringResource(R.string.assistant_mascot_checkin_wallet_meal_title) to
            stringResource(R.string.assistant_mascot_checkin_wallet_meal_action)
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

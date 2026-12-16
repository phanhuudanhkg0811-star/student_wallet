package com.example.student_wallet.feature.assistant.ui

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.student_wallet.feature.assistant.ui.components.AssistantMascot
import com.example.student_wallet.feature.assistant.ui.components.MascotPose
import com.example.student_wallet.feature.assistant.ui.components.rememberAssistantMotionEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private const val BUDGET_ALERT_CHANNEL = "budget_threshold_alerts"
private data class BudgetNotice(val key: String, val message: String)
private data class LauncherBubble(val key: String, val title: String, val action: String)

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
    val notifications = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var inForeground by remember { mutableStateOf(false) }
    var session by remember { mutableIntStateOf(0) }
    var greetedSession by remember { mutableIntStateOf(-1) }
    var greeting by remember { mutableStateOf(false) }
    var latestNotice by remember { mutableStateOf<BudgetNotice?>(null) }
    var openedNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var nudgedNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var wavedSession by remember { mutableIntStateOf(-1) }
    val motionEnabled = rememberAssistantMotionEnabled(inForeground && visible)

    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        session++
        inForeground = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { inForeground = false }

    LaunchedEffect(inForeground, visible, isHome, session) {
        if (inForeground && visible && isHome && greetedSession != session) {
            greetedSession = session
            greeting = true
            try {
                delay(4_000)
            } finally {
                greeting = false
            }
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
                        BudgetNotice("${entry.key}/${entry.postTime}", message ?: "Có cảnh báo ngân sách")
                    }
            }
            delay(4_000)
        }
    }

    if (!visible) return

    val notice = latestNotice?.takeIf { inForeground && !isBudgetOpen && it.key != openedNotice }
    val welcome = greeting && isHome && inForeground
    var pose by remember { mutableStateOf(MascotPose.IDLE) }
    val breath = remember { Animatable(0f) }
    val nudge = remember { Animatable(0f) }

    LaunchedEffect(motionEnabled, welcome, notice?.key, session) {
        pose = MascotPose.IDLE
        breath.snapTo(0f)
        nudge.snapTo(0f)
        if (!motionEnabled) return@LaunchedEffect
        if (notice != null) {
            if (notice.key != nudgedNotice) {
                nudgedNotice = notice.key
                nudge.animateTo(0f, keyframes {
                    durationMillis = 420
                    0.7f at 135
                })
            }
            return@LaunchedEffect
        }
        if (welcome && wavedSession != session) {
            wavedSession = session
            pose = MascotPose.WAVE
            nudge.animateTo(0f, keyframes {
                durationMillis = 620
                1f at 155
                -0.25f at 310
                0.35f at 455
            })
            pose = MascotPose.IDLE
        }
        if (welcome) return@LaunchedEffect
        delay(1_200)
        repeat(3) {
            breath.animateTo(1f, tween(1_100, easing = FastOutSlowInEasing))
            breath.animateTo(0f, tween(1_500, easing = FastOutSlowInEasing))
            pose = MascotPose.BLINK
            delay(125)
            pose = MascotPose.IDLE
            delay(1_500)
        }
    }

    val bubble = when {
        notice != null -> LauncherBubble(notice.key, notice.message, "Xem ngân sách")
        welcome -> LauncherBubble(
            "greeting",
            if (isFirstWalletVisit && session == 1) "Chào bạn!" else "Mừng bạn quay lại!",
            "Hôm nay mình ăn gì?",
        )
        else -> null
    }
    val openBubble = {
        if (notice != null && openedNotice != notice.key) {
            openedNotice = notice.key
            onOpenBudget()
        } else if (notice == null && greeting) {
            greeting = false
            onOpenMealSuggestions()
        }
    }
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (motionEnabled || bubble != null) {
            Box(Modifier.weight(1f, fill = false)) {
                if (motionEnabled) {
                    AnimatedContent(
                        targetState = bubble,
                        contentKey = { it?.key },
                        contentAlignment = Alignment.BottomEnd,
                        transitionSpec = {
                            val origin = TransformOrigin(1f, 1f)
                            val enter = fadeIn(tween(180)) + scaleIn(tween(210), 0.92f, origin)
                            val exit = fadeOut(tween(145)) + scaleOut(tween(145), 0.94f, origin)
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
        Surface(
            onClick = onOpenAssistant,
            modifier = Modifier
                .size(62.dp)
                .semantics {
                    contentDescription = "Trợ lý AI"
                    role = Role.Button
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            shadowElevation = 3.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                AssistantMascot(
                    modifier = Modifier.size(58.dp).graphicsLayer {
                        val inhale = if (motionEnabled) breath.value else 0f
                        val movement = if (motionEnabled) nudge.value else 0f
                        translationY = -(movement * 4f + inhale) * 1.dp.toPx()
                        rotationZ = movement * 7f
                        scaleX = 1f + inhale * 0.025f
                        scaleY = scaleX
                    },
                    pose = if (motionEnabled) pose else MascotPose.IDLE,
                )
            }
        }
    }
}

@Composable
private fun LauncherHint(bubble: LauncherBubble, active: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = active,
        modifier = Modifier.widthIn(max = 242.dp).semantics {
            if (active) liveRegion = LiveRegionMode.Polite
            else hideFromAccessibility()
        },
        shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 3.dp,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(bubble.title, style = MaterialTheme.typography.titleSmall)
            Text(bubble.action, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

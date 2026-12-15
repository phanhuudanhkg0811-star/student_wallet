package com.example.student_wallet.feature.assistant.ui

import android.animation.ValueAnimator
import android.app.NotificationManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.student_wallet.feature.assistant.ui.components.AssistantMascot
import com.example.student_wallet.feature.assistant.ui.components.MascotPose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private const val BUDGET_ALERT_CHANNEL = "budget_threshold_alerts"

@Composable
fun AssistantLauncher(
    visible: Boolean,
    isHome: Boolean,
    isBudgetOpen: Boolean,
    isFirstWalletVisit: Boolean,
    onOpenAssistant: () -> Unit,
    onOpenBudget: () -> Unit,
) {
    val context = LocalContext.current
    val notifications = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var inForeground by remember { mutableStateOf(false) }
    var session by remember { mutableIntStateOf(0) }
    var greetedSession by remember { mutableIntStateOf(-1) }
    var greeting by remember { mutableStateOf(false) }
    var latestNotice by remember { mutableStateOf<String?>(null) }
    var openedNotice by rememberSaveable { mutableStateOf<String?>(null) }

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
                delay(6_000)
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
                    ?.let { "${it.key}/${it.postTime}" }
            }
            delay(4_000)
        }
    }

    if (!visible) return

    val notice = latestNotice?.takeIf { inForeground && !isBudgetOpen && it != openedNotice }
    val welcome = greeting && isHome && inForeground
    val basePose = if (welcome && notice == null) MascotPose.WAVE else MascotPose.IDLE
    var blinking by remember { mutableStateOf(false) }
    val nudge = remember { Animatable(0f) }

    LaunchedEffect(welcome, notice, inForeground) {
        blinking = false
        nudge.snapTo(0f)
        if (!inForeground || !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        if (welcome || notice != null) {
            nudge.animateTo(0f, keyframes {
                durationMillis = 550
                -1f at 130
                0.35f at 285
            })
        } else {
            while (isActive) {
                delay(4_700)
                blinking = true
                delay(140)
                blinking = false
            }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (notice != null || welcome) {
            Surface(
                onClick = {
                    if (notice == null) {
                        onOpenAssistant()
                    } else {
                        openedNotice = notice
                        onOpenBudget()
                    }
                },
                modifier = Modifier.widthIn(max = 242.dp).semantics { liveRegion = LiveRegionMode.Polite },
                shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 3.dp,
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        when {
                            notice != null -> "Có cảnh báo ngân sách"
                            isFirstWalletVisit && session == 1 -> "Chào bạn!"
                            else -> "Mừng bạn quay lại!"
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        if (notice == null) "Hôm nay mình ăn gì?" else "Xem ngân sách",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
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
                }
                .graphicsLayer {
                    translationY = nudge.value * 6.dp.toPx()
                    rotationZ = nudge.value * 7f
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            shadowElevation = 3.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                AssistantMascot(
                    modifier = Modifier.size(58.dp),
                    pose = if (blinking) MascotPose.BLINK else basePose,
                )
            }
        }
    }
}

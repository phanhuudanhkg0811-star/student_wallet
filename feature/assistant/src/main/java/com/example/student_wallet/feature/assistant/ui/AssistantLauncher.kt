package com.example.student_wallet.feature.assistant.ui

import android.animation.ValueAnimator
import android.app.Notification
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
private data class BudgetNotice(val key: String, val message: String)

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
    var latestNotice by remember { mutableStateOf<BudgetNotice?>(null) }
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
    var waving by remember { mutableStateOf(false) }
    var wavedSession by remember { mutableIntStateOf(-1) }
    var blinking by remember { mutableStateOf(false) }
    val nudge = remember { Animatable(0f) }

    LaunchedEffect(welcome, notice, inForeground) {
        blinking = false
        waving = false
        nudge.snapTo(0f)
        if (!inForeground || !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        val waveNow = welcome && notice == null && wavedSession != session
        if (notice != null || waveNow) {
            if (waveNow) wavedSession = session
            waving = waveNow
            try {
                nudge.animateTo(0f, keyframes {
                    durationMillis = 650
                    -1f at 130
                    0.35f at 285
                })
            } finally {
                waving = false
            }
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
                        openedNotice = notice.key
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
                            notice != null -> notice.message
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
                    pose = when {
                        waving -> MascotPose.WAVE
                        blinking -> MascotPose.BLINK
                        else -> MascotPose.IDLE
                    },
                )
            }
        }
    }
}

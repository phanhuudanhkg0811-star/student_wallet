package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.answer.PartKind
import com.example.student_wallet.feature.assistant.ui.AssistantMood
import com.example.student_wallet.feature.assistant.ui.ChatMessage
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.example.student_wallet.feature.assistant.ui.ChatRole
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatBubble(
    message: ChatMessage,
    currency: CurrencyOption,
    onOpenDraft: (Transaction) -> Unit,
    onStartExpense: (String?) -> Unit,
    onReport: () -> Unit,
    modifier: Modifier = Modifier,
    draftActionModifier: Modifier = Modifier,
    busy: Boolean = false,
    motion: Boolean = true,
    mood: AssistantMood = AssistantMood.IDLE,
    send: (com.example.student_wallet.feature.assistant.ui.AssistantUiIntent) -> Unit = {},
    /** How many questions Gemini can still take today, on the one reply that offers to ask it. Null offers nothing. */
    geminiLeft: Int? = null,
) {
    val isUser = message.role == ChatRole.USER
    var menuOpen by remember { mutableStateOf(false) }
    val canReport = !isUser && message.source != null
    val avatarSpace = if (isUser) 0.dp else 40.dp

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!isUser) {
                MoodMascot(mood, motion, Modifier.size(36.dp))
            }
            Box(Modifier.weight(1f, fill = false)) {
                Surface(
                    shape = RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (isUser) 18.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 18.dp,
                    ),
                    color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .widthIn(max = 300.dp)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = if (canReport) ({ menuOpen = true }) else null,
                        ),
                ) {
                    Text(
                        // What the user reads first is how much.
                        text = if (isUser) AnnotatedString(message.text) else remember(message.text) { withAmounts(message.text) },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.assistant_message_report)) },
                        leadingIcon = { Icon(Icons.Outlined.Flag, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onReport()
                        },
                    )
                }
            }
            if (canReport) {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.assistant_message_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (message.cards.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .padding(top = 6.dp, start = avatarSpace)
                    .widthIn(max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                message.cards.forEach { card ->
                    AnswerCardView(
                        messageId = message.id,
                        send = send,
                        busy = busy,
                        motion = motion,
                        card = card,
                        currency = currency,
                        secondary = message.parts.any { it.kind == PartKind.ADVICE },
                        onOpenDraft = onOpenDraft,
                        onStartExpense = onStartExpense,
                        draftActionModifier = draftActionModifier,
                    )
                }
            }
        }

        message.source?.let { SourceBadge(it, Modifier.padding(start = avatarSpace + 4.dp), message.routingDetail) }
        if (geminiLeft != null) OutlinedButton(
            onClick = { send(com.example.student_wallet.feature.assistant.ui.AssistantUiIntent.AskGemini(message.id)) },
            enabled = !busy && geminiLeft > 0,
            modifier = Modifier.padding(start = avatarSpace),
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(if (geminiLeft > 0) stringResource(R.string.assistant_ask_gemini, geminiLeft) else stringResource(R.string.assistant_ask_gemini_used_up), Modifier.padding(start = 8.dp))
        }
    }
}

/** Amounts in bold and never split between two lines: "300.000 đ", "+12 $". */
internal fun withAmounts(text: String): AnnotatedString = buildAnnotatedString {
    append(AMOUNT.replace(text) { it.value.replace(' ', '\u00A0') })
    for (hit in AMOUNT.findAll(text)) addStyle(SpanStyle(fontWeight = FontWeight.Bold), hit.range.first, hit.range.last + 1)
}

private val AMOUNT = Regex("""[-−+]?[$€₫]?\d[\d.,]*\s?(?:đ(?!\p{L})|₫|\$|€)|[$€₫]\d[\d.,]*""")

@Composable
fun SourceBadge(source: IntentSource, modifier: Modifier = Modifier, detail: String? = null) {
    var showDetail by remember { mutableStateOf(false) }
    val (label, icon) = when (source) {
        IntentSource.ON_DEVICE -> stringResource(R.string.assistant_source_on_device) to Icons.Outlined.PhoneAndroid
        IntentSource.CLOUD -> stringResource(R.string.assistant_source_cloud) to Icons.Filled.AutoAwesome
        IntentSource.CLOUD_SAVED -> stringResource(R.string.assistant_source_cloud_saved) to Icons.Outlined.History
        IntentSource.CLOUD_AND_LEDGER -> stringResource(R.string.assistant_source_cloud_and_ledger) to Icons.Filled.AutoAwesome
    }
    val detailClickLabel = stringResource(R.string.assistant_source_detail_action)
    Surface(
        shape = RoundedCornerShape(50),
        color = if (source != IntentSource.ON_DEVICE) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (source != IntentSource.ON_DEVICE) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
        modifier = modifier.clickable(onClickLabel = detailClickLabel) { showDetail = true }.padding(vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp))
            Text(text = "$label  ⓘ", style = MaterialTheme.typography.labelMedium)
        }
    }
    if (showDetail) {
        AlertDialog(
            onDismissRequest = { showDetail = false },
            title = { Text(label) },
            text = { Text(detail ?: stringResource(R.string.assistant_source_on_device_default_detail)) },
            confirmButton = {
                TextButton(onClick = { showDetail = false }) {
                    Text(stringResource(R.string.assistant_action_understood))
                }
            },
        )
    }
}

@Composable
internal fun ThinkingBubble(motionEnabled: Boolean, modifier: Modifier = Modifier, cloud: Boolean = false) {
    val pulse = if (motionEnabled) {
        rememberInfiniteTransition(label = "assistantThinking").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_600, easing = LinearEasing)),
            label = "pulse",
        )
    } else null
    val dotColor = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AssistantMascot(
            modifier = Modifier.size(36.dp).graphicsLayer {
                rotationZ = pulse?.let { sin(it.value * 2 * PI).toFloat() * 4f } ?: 0f
            },
            pose = MascotPose.BLINK,
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (cloud) {
                        stringResource(R.string.assistant_thinking_cloud)
                    } else {
                        stringResource(R.string.assistant_thinking_local)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Canvas(Modifier.size(width = 20.dp, height = 14.dp)) {
                    repeat(3) { index ->
                        val lift = pulse?.let {
                            sin((it.value - index * 0.16f) * 2 * PI).toFloat().coerceAtLeast(0f)
                        } ?: 0f
                        drawCircle(
                            color = dotColor,
                            alpha = 0.55f + lift * 0.45f,
                            radius = 2.dp.toPx(),
                            center = Offset(
                                x = size.width * (index + 1) / 4f,
                                y = center.y - lift * 2.dp.toPx(),
                            ),
                        )
                    }
                }
            }
        }
    }
}

package com.example.student_wallet.feature.group.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.motion.rememberReducedMotionEnabled
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.core.ui.theme.financeColors
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import java.text.BreakIterator
import java.util.Locale

@Composable
fun MemberAvatar(
    member: GroupMember,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    borderColor: Color = MaterialTheme.colorScheme.surface,
    showBorder: Boolean = false,
    borderWidth: Dp = 2.dp,
) {
    val bgColor = Color(member.avatarColorHex)
    val initial = memberInitials(member.displayName)
    val baseModifier = modifier
        .size(size)
        .clip(CircleShape)
        .background(bgColor)
        .let { m ->
            if (showBorder) m.border(borderWidth, borderColor, CircleShape) else m
        }

    Box(
        modifier = baseModifier,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            color = Color.White,
            style = if (size >= 40.dp) {
                MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    letterSpacing = (-0.2).sp,
                )
            },
            maxLines = 1,
        )
    }
}

@Composable
fun MemberAvatarStack(
    members: List<GroupMember>,
    modifier: Modifier = Modifier,
    maxVisible: Int = 4,
    avatarSize: Dp = 34.dp,
) {
    val visible = members.take(maxVisible)
    val overflow = (members.size - visible.size).coerceAtLeast(0)
    val step = avatarSize * 0.74f
    val totalCount = visible.size + if (overflow > 0) 1 else 0
    val totalWidth = if (totalCount <= 1) avatarSize else avatarSize + step * (totalCount - 1)
    val ringColor = MaterialTheme.colorScheme.surface
    val currentUserDotColor = MaterialTheme.financeColors.income

    val membersCd = stringResource(R.string.group_balance_count, members.size)
    Box(
        modifier = modifier
            .width(totalWidth)
            .height(avatarSize)
            .clearAndSetSemantics {
                contentDescription = membersCd
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        visible.forEachIndexed { index, member ->
            Box(
                modifier = Modifier
                    .offset(x = step * index)
                    .size(avatarSize),
            ) {
                MemberAvatar(
                    member = member,
                    size = avatarSize,
                    borderColor = ringColor,
                    showBorder = true,
                    borderWidth = 2.dp,
                )
            }
        }
        visible.forEachIndexed { index, member ->
            if (member.isCurrentUser) {
                Box(
                    modifier = Modifier
                        .offset(x = step * index)
                        .size(avatarSize),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(currentUserDotColor)
                            .border(1.5.dp, ringColor, CircleShape),
                    )
                }
            }
        }
        if (overflow > 0) {
            Box(
                modifier = Modifier
                    .offset(x = step * visible.size)
                    .size(avatarSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(2.dp, ringColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+$overflow",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        letterSpacing = (-0.2).sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun GroupShimmerCard(modifier: Modifier = Modifier) {
    val reducedMotion = rememberReducedMotionEnabled()
    val shift = if (reducedMotion) {
        0f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "groupShimmer")
        val animatedShift by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 900f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "shimmerShift",
        )
        animatedShift
    }
    val base = MaterialTheme.colorScheme.surfaceVariant
    val highlight = MaterialTheme.colorScheme.surface
    val brush = Brush.linearGradient(
        colors = listOf(base.copy(alpha = 0.7f), highlight.copy(alpha = 0.9f), base.copy(alpha = 0.7f)),
        start = Offset(shift - 300f, 0f),
        end = Offset(shift, 220f),
    )

    FinoraCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .width(150.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(brush),
                )
                Box(
                    modifier = Modifier
                        .width(96.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(brush),
                )
            }
            Box(
                modifier = Modifier
                    .width(84.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(brush),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(brush),
        )
    }
}

@Composable
fun GroupEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Groups,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.financeColors.cardBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun GroupErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(
                    text = stringResource(R.string.group_error_retry),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

internal fun memberInitials(displayName: String): String {
    val words = displayName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    fun graphemes(value: String): List<String> {
        val iterator = BreakIterator.getCharacterInstance(Locale.getDefault())
        iterator.setText(value)
        val result = mutableListOf<String>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            result += value.substring(start, end)
            start = end
            end = iterator.next()
        }
        return result
    }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> graphemes(words.first()).take(2).joinToString("").uppercase()
        else -> "${graphemes(words.first()).firstOrNull().orEmpty()}${graphemes(words.last()).firstOrNull().orEmpty()}".uppercase()
    }
}

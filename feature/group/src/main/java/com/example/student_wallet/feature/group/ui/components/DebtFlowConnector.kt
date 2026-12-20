package com.example.student_wallet.feature.group.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.R

/**
 * Custom Compose Canvas directional debt connector (`Debtor ──[amount]──▶ Creditor`)
 * with role-tinted avatar halos, prominent tabular amount pill, and isolated flowing chevrons.
 */
@Composable
fun DebtFlowConnector(
    fromMember: GroupMember,
    toMember: GroupMember,
    amount: Long,
    currency: CurrencyOption,
    modifier: Modifier = Modifier,
) {
    val finColors = MaterialTheme.financeColors
    val reducedMotion = rememberReducedMotionEnabled()

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RoleHaloAvatar(
            member = fromMember,
            haloColor = finColors.expense,
        )

        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = formatNonBreakingMoney(amount, currency),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                )
            }

            DebtFlowLaneCanvas(
                debtColor = finColors.expense,
                creditColor = finColors.income,
                reducedMotion = reducedMotion,
            )
        }

        RoleHaloAvatar(
            member = toMember,
            haloColor = finColors.income,
        )
    }
}

@Composable
private fun RoleHaloAvatar(
    member: GroupMember,
    haloColor: Color,
) {
    Column(
        modifier = Modifier.widthIn(min = 54.dp, max = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(haloColor.copy(alpha = 0.14f))
                .border(1.5.dp, haloColor.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            MemberAvatar(member = member, size = 38.dp)
        }
        Text(
            text = if (member.isCurrentUser) {
                stringResource(R.string.group_member_current_user_format, member.displayName)
            } else {
                member.displayName
            },
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DebtFlowLaneCanvas(
    debtColor: Color,
    creditColor: Color,
    reducedMotion: Boolean,
) {
    val flowPhase: Float = if (reducedMotion) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "debtFlowChevrons")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1700, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "flowPhase",
        )
        animated
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp),
    ) {
        val midY = size.height / 2f
        val startX = 4.dp.toPx()
        val endX = (size.width - 8.dp.toPx()).coerceAtLeast(startX + 16f)
        val laneWidth = (endX - startX).coerceAtLeast(16f)

        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(debtColor.copy(alpha = 0.45f), creditColor.copy(alpha = 0.72f)),
            ),
            start = Offset(startX, midY),
            end = Offset(endX, midY),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f),
        )

        val chevronCount = 3
        val chevronRadius = 3.5.dp.toPx()
        for (i in 0 until chevronCount) {
            val t = if (reducedMotion) {
                0.28f + i * 0.22f
            } else {
                (flowPhase + i / chevronCount.toFloat()) % 1f
            }
            val cx = startX + laneWidth * (0.08f + t * 0.80f)
            val edgeAlpha = if (reducedMotion) {
                0.78f
            } else {
                val fadeInOut = kotlin.math.sin(t * kotlin.math.PI).toFloat().coerceIn(0f, 1f)
                0.25f + 0.70f * fadeInOut
            }
            val chevron = Path().apply {
                moveTo(cx - chevronRadius * 0.6f, midY - chevronRadius)
                lineTo(cx + chevronRadius * 0.55f, midY)
                lineTo(cx - chevronRadius * 0.6f, midY + chevronRadius)
            }
            drawPath(
                path = chevron,
                color = creditColor.copy(alpha = edgeAlpha),
                style = Stroke(
                    width = 1.9.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }

        val arrowSize = 5.dp.toPx()
        val arrowPath = Path().apply {
            moveTo(endX + arrowSize, midY)
            lineTo(endX - arrowSize * 0.5f, midY - arrowSize * 0.8f)
            lineTo(endX - arrowSize * 0.5f, midY + arrowSize * 0.8f)
            close()
        }
        drawPath(path = arrowPath, color = creditColor)
    }
}

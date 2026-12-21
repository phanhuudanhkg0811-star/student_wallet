package com.example.student_wallet.feature.group.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberBalanceSummary
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.rememberReducedMotionEnabled as rememberCoreReducedMotionEnabled
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.GroupDetailTab
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.TimelineTypeFilter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared bottom list clearance so final titles, cards, and action buttons scroll above
 * the floating bottom navigation capsule in `:app`.
 */
val GROUP_SCROLL_BOTTOM_CLEARANCE: Dp = 112.dp

/**
 * Formats money using a non-breaking space so the currency symbol (`đ`) never wraps onto an orphan line.
 */
fun formatNonBreakingMoney(
    amount: Long,
    currency: CurrencyOption,
): String = MoneyFormatter.formatNonBreaking(amount, currency)

/** Canonical member-balance ordering shared by Overview and Settle: creditors -> debtors -> settled. */
internal fun List<MemberBalanceSummary>.sortedByBalancePosition(): List<MemberBalanceSummary> {
    val creditors = filter { it.netBalance > 0L }.sortedByDescending { it.netBalance }
    val debtors = filter { it.netBalance < 0L }.sortedBy { it.netBalance }
    val settled = filter { it.netBalance == 0L }.sortedBy { it.member.displayName.lowercase() }
    return creditors + debtors + settled
}

/** Reactive shared reduced-motion hook retained for Group component callers. */
@Composable
fun rememberReducedMotionEnabled(): Boolean = rememberCoreReducedMotionEnabled()

/**
 * Subtle bottom fade scrim anchored above the floating bottom navigation bar.
 */
@Composable
fun GroupBottomFadeScrim(modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.background
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .background(
                Brush.verticalGradient(
                    colors = listOf(bg.copy(alpha = 0f), bg.copy(alpha = 0.92f), bg),
                ),
            ),
    )
}

/**
 * Unified spring-sliding pill capsule shared by Hub filters, Detail tabs, and Expense Composer split modes.
 * Keeps every touch slot >= 48.dp and falls back to instant snap under reduced-motion settings.
 */
@Composable
fun <T> SlidingSegmentedPill(
    items: List<T>,
    selectedItem: T,
    labelProvider: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    badgeDotProvider: (T) -> Boolean = { false },
) {
    if (items.isEmpty()) return
    val reducedMotion = rememberReducedMotionEnabled()
    val finColors = MaterialTheme.financeColors
    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)
    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (reducedMotion) snap() else WalletMotion.SnappySpring,
        label = "segmentedPillIndex",
    )
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val useAdaptiveGrid = items.size >= 4 && (maxWidth <= 360.dp || density.fontScale >= 1.3f)
        if (useAdaptiveGrid) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { item ->
                            val isSelected = item == selectedItem
                            val label = labelProvider(item)
                            val showDot = badgeDotProvider(item)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.surface
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else finColors.cardBorder,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .semantics {
                                        role = Role.Tab
                                        selected = isSelected
                                    }
                                    .clickable { onSelect(item) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (showDot) {
                                        Spacer(Modifier.width(4.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(finColors.budgetWarn),
                                        )
                                    }
                                }
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                ) {
                    val slotWidth = maxWidth / items.size
                    val slotWidthPx = with(density) { slotWidth.toPx() }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(slotWidth)
                                .fillMaxHeight()
                                .graphicsLayer { translationX = slotWidthPx * animatedIndex }
                                .shadow(elevation = 1.dp, shape = RoundedCornerShape(14.dp), clip = false)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surface),
                        )

                        Row(modifier = Modifier.fillMaxWidth()) {
                            items.forEach { item ->
                                val isSelected = item == selectedItem
                                val interactionSource = remember { MutableInteractionSource() }
                                val isPressed by interactionSource.collectIsPressedAsState()
                                val pressScale by animateFloatAsState(
                                    targetValue = if (isPressed && !reducedMotion) 0.97f else 1f,
                                    animationSpec = if (reducedMotion) snap() else WalletMotion.SnappySpring,
                                    label = "segmentedPillPress",
                                )
                                val label = labelProvider(item)
                                val showDot = badgeDotProvider(item)

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .semantics {
                                            role = Role.Tab
                                            selected = isSelected
                                        }
                                        .graphicsLayer {
                                            scaleX = pressScale
                                            scaleY = pressScale
                                        }
                                        .clickable(
                                            interactionSource = interactionSource,
                                            indication = null,
                                            onClick = { onSelect(item) },
                                        )
                                        .padding(horizontal = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            ),
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (showDot) {
                                            Spacer(Modifier.width(4.dp))
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(finColors.budgetWarn),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Crisp rounded progress bar free of Material 3's default stop-indicator trailing dot artifact.
 */
@Composable
fun CleanProgressTrack(
    progress: Float,
    barColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val reducedMotion = rememberReducedMotionEnabled()
    val animatedFill by animateFloatAsState(
        targetValue = clamped,
        animationSpec = if (reducedMotion) snap() else WalletMotion.SmoothSpring,
        label = "cleanProgressFill",
    )

    Box(
        modifier = modifier
            .height(7.dp)
            .clip(CircleShape)
            .background(trackColor),
    ) {
        if (animatedFill > 0.004f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedFill)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(barColor, barColor.copy(alpha = 0.84f)),
                        ),
                    ),
            )
        }
    }
}

/**
 * Detail hero settlement gauge featuring 24 radial dial ticks, gradient arc sweep,
 * luminous tip accent, and tabular numeral percentage readout.
 */
@Composable
fun GroupSettlementDial(
    progress: Float,
    displayPercent: Int,
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
    strokeWidth: Dp = 7.5.dp,
    activeColor: Color = MaterialTheme.financeColors.heroGlow,
    trackColor: Color = Color.White.copy(alpha = 0.18f),
    textColor: Color = Color.White,
    subtitle: String = stringResource(R.string.group_dial_subtitle_settled),
) {
    val reducedMotion = rememberReducedMotionEnabled()
    var revealed by remember { mutableStateOf(reducedMotion) }
    LaunchedEffect(Unit) { revealed = true }

    val targetProgress = if (revealed) progress.coerceIn(0f, 1f) else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = WalletMotion.DURATION_LONG + 180, easing = FastOutSlowInEasing)
        },
        label = "dialSweep",
    )
    val animatedValue by animateIntAsState(
        targetValue = if (revealed) displayPercent else 0,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(durationMillis = WalletMotion.DURATION_LONG + 120, easing = FastOutSlowInEasing)
        },
        label = "dialPercentCounter",
    )

    val dialCd = stringResource(R.string.group_dial_settled_cd, displayPercent)
    Box(
        modifier = modifier
            .size(size)
            .clearAndSetSemantics {
                contentDescription = dialCd
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f + 3.dp.toPx()
            val radius = (this.size.minDimension / 2f) - inset
            val center = Offset(this.size.width / 2f, this.size.height / 2f)

            // 24 subtle radial dial ticks
            val tickCount = 24
            val tickOuter = radius + strokePx * 0.48f
            val tickInner = tickOuter - 3.dp.toPx()
            for (i in 0 until tickCount) {
                val angleRad = ((-90.0 + i * (360.0 / tickCount)) * PI / 180.0).toFloat()
                val start = Offset(
                    x = center.x + tickInner * cos(angleRad),
                    y = center.y + tickInner * sin(angleRad),
                )
                val end = Offset(
                    x = center.x + tickOuter * cos(angleRad),
                    y = center.y + tickOuter * sin(angleRad),
                )
                drawLine(
                    color = Color.White.copy(alpha = if (i % 6 == 0) 0.34f else 0.16f),
                    start = start,
                    end = end,
                    strokeWidth = if (i % 6 == 0) 1.5.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            val arcStroke = Stroke(width = strokePx, cap = StrokeCap.Round)
            drawCircle(
                color = trackColor,
                radius = radius,
                center = center,
                style = arcStroke,
            )

            if (animatedProgress > 0.004f) {
                val sweep = 360f * animatedProgress
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(activeColor.copy(alpha = 0.85f), activeColor, activeColor.copy(alpha = 0.85f)),
                    ),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                    style = arcStroke,
                )

                val tipAngleRad = ((-90f + sweep) * PI / 180.0).toFloat()
                val tipOffset = Offset(
                    x = center.x + radius * cos(tipAngleRad),
                    y = center.y + radius * sin(tipAngleRad),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.45f),
                    radius = strokePx * 0.68f,
                    center = tipOffset,
                )
                drawCircle(
                    color = Color.White,
                    radius = strokePx * 0.34f,
                    center = tipOffset,
                )
            }
        }

        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(
                density = density.density,
                fontScale = density.fontScale.coerceAtMost(1f),
            ),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${animatedValue.coerceIn(0, 100)}%",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

@Composable
internal fun GroupType.localizedLabel(): String = when (this) {
    GroupType.ROOMMATE -> stringResource(R.string.group_type_roommate)
    GroupType.TRAVEL -> stringResource(R.string.group_type_travel)
    GroupType.CUSTOM -> stringResource(R.string.group_type_custom)
}

@Composable
internal fun SplitMode.localizedLabel(): String = when (this) {
    SplitMode.EQUAL -> stringResource(R.string.group_split_equal)
    SplitMode.PERCENTAGE -> stringResource(R.string.group_split_percentage)
    SplitMode.FIXED -> stringResource(R.string.group_split_fixed_short)
    SplitMode.BY_ITEM -> stringResource(R.string.group_split_by_item)
}

@Composable
internal fun GroupDetailTab.localizedLabel(): String = when (this) {
    GroupDetailTab.OVERVIEW -> stringResource(R.string.group_tab_overview)
    GroupDetailTab.SETTLE -> stringResource(R.string.group_tab_settle)
    GroupDetailTab.TIMELINE -> stringResource(R.string.group_tab_timeline)
    GroupDetailTab.MEMBERS -> stringResource(R.string.group_tab_members)
}

@Composable
internal fun TimelineTypeFilter.localizedLabel(): String = when (this) {
    TimelineTypeFilter.ALL -> stringResource(R.string.group_timeline_filter_all)
    TimelineTypeFilter.EXPENSE -> stringResource(R.string.group_timeline_filter_expense)
    TimelineTypeFilter.SETTLEMENT -> stringResource(R.string.group_timeline_filter_settlement)
    TimelineTypeFilter.REVERT -> stringResource(R.string.group_timeline_filter_revert)
}

@Composable
internal fun formatMemberDisplayName(
    displayName: String,
    isCurrentUser: Boolean,
): String = if (isCurrentUser) {
    stringResource(R.string.group_member_current_user_format, displayName)
} else {
    displayName
}

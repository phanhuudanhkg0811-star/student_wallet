package com.example.student_wallet.core.ui.motion

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Standardized physics & duration tokens for Finora-style fintech interactions. */
object WalletMotion {
    const val DURATION_SHORT = 180
    const val DURATION_MEDIUM = 320
    const val DURATION_LONG = 620

    val SnappySpring: SpringSpec<Float> = spring(
        dampingRatio = 0.70f,
        stiffness = 520f,
    )

    val SmoothSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.84f,
        stiffness = Spring.StiffnessMediumLow,
    )

    val GentleSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.80f,
        stiffness = 210f,
    )

    fun rollingNumberTransition(): ContentTransform =
        (fadeIn(tween(DURATION_SHORT)) + slideInVertically(tween(DURATION_SHORT)) { it / 3 })
            .togetherWith(
                fadeOut(tween(DURATION_SHORT / 2)) + slideOutVertically(tween(DURATION_SHORT)) { -it / 3 },
            )
}

/**
 * Observes Android's animator duration scale while the composable is alive.
 * A system reduced-motion change therefore takes effect without recreating the screen.
 */
@Composable
fun rememberReducedMotionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var reducedMotion by remember(resolver) {
        mutableStateOf(
            runCatching {
                Settings.Global.getFloat(
                    resolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) == 0f
            }.getOrDefault(false),
        )
    }
    DisposableEffect(resolver) {
        fun updateScale() {
            reducedMotion = runCatching {
                Settings.Global.getFloat(
                    resolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) == 0f
            }.getOrDefault(false)
        }

        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = updateScale()
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        updateScale()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reducedMotion
}

/**
 * Tactile spring scale press feedback + optional subtle haptic tick.
 * Works cleanly with Material ripple (`LocalIndication.current`).
 */
@Composable
fun Modifier.pressScaleClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.965f,
    hapticFeedback: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotionEnabled()
    val scale by animateFloatAsState(
        targetValue = if (reducedMotion) 1f else if (isPressed && enabled) pressedScale else 1f,
        animationSpec = if (reducedMotion) snap() else WalletMotion.SnappySpring,
        label = "pressScale",
    )
    val haptic = LocalHapticFeedback.current
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = {
                if (hapticFeedback) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
        )
}

/**
 * Runs a damped horizontal shake + error haptic pulse whenever [trigger] increments (> 0).
 */
@Composable
fun Modifier.shakeOnTrigger(
    trigger: Int,
    amplitudeDp: Dp = 10.dp,
): Modifier {
    val offset = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    val amplitudePx = with(LocalDensity.current) { amplitudeDp.toPx() }
    val reducedMotion = rememberReducedMotionEnabled()

    LaunchedEffect(trigger, reducedMotion) {
        if (trigger <= 0) return@LaunchedEffect
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (reducedMotion) {
            offset.snapTo(0f)
            return@LaunchedEffect
        }
        val keyframes = listOf(1f, -1f, 0.72f, -0.72f, 0.42f, -0.24f, 0f)
        for (target in keyframes) {
            offset.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = 44, easing = FastOutSlowInEasing),
            )
        }
    }

    return this.graphicsLayer {
        translationX = offset.value * amplitudePx
    }
}

/**
 * Subtle staggered fade + upward glide when sections first appear on screen.
 */
@Composable
fun AnimatedEntrance(
    modifier: Modifier = Modifier,
    index: Int = 0,
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
    content: @Composable () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    val slideOffsetPx = with(LocalDensity.current) { 16.dp.toPx() }

    LaunchedEffect(Unit) {
        if (reducedMotion) {
            visible = true
            return@LaunchedEffect
        }
        val staggerDelay = (index.coerceAtMost(7) * 38L)
        if (staggerDelay > 0L) delay(staggerDelay)
        visible = true
    }

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(
            durationMillis = WalletMotion.DURATION_MEDIUM,
            easing = FastOutSlowInEasing,
        ),
        label = "entranceAlpha",
    )
    val translationY by animateFloatAsState(
        targetValue = if (visible) 0f else slideOffsetPx,
        animationSpec = if (reducedMotion) snap() else WalletMotion.SmoothSpring,
        label = "entranceSlideY",
    )

    Box(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            this.translationY = translationY
        },
    ) {
        content()
    }
}

/**
 * Animated text switcher for balance figures, privacy mask toggles, or live period totals.
 */
@Composable
fun AnimatedMetricText(
    text: String,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (fadeIn(tween(200)) + scaleIn(initialScale = 0.96f, animationSpec = tween(200)))
                .togetherWith(fadeOut(tween(140)))
        },
        label = "animatedMetricText",
        modifier = modifier,
    ) { current ->
        Text(
            text = current,
            color = color,
            style = style,
            maxLines = maxLines,
        )
    }
}

/**
 * Finora-style circular score/goal progress ring with smooth sweep & animated integer readout.
 */
@Composable
fun AnimatedCircularScoreRing(
    progress: Float,
    displayValue: Int,
    modifier: Modifier = Modifier,
    size: Dp = 66.dp,
    strokeWidth: Dp = 7.dp,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    activeAccentColor: Color = activeColor,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    suffix: String = "%",
    subtitle: String? = null,
    subtitleColor: Color = textColor.copy(alpha = 0.72f),
    valueTextStyle: TextStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
    startAngle: Float = -90f,
    maxSweepAngle: Float = 360f,
) {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }

    val targetProgress = if (revealed) progress.coerceIn(0f, 1f) else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = WalletMotion.DURATION_LONG + 180, easing = FastOutSlowInEasing),
        label = "scoreRingSweep",
    )
    val animatedValue by animateIntAsState(
        targetValue = if (revealed) displayValue else 0,
        animationSpec = tween(durationMillis = WalletMotion.DURATION_LONG + 120, easing = FastOutSlowInEasing),
        label = "scoreRingCounter",
    )

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = trackColor,
                startAngle = startAngle,
                sweepAngle = maxSweepAngle,
                useCenter = false,
                style = stroke,
            )
            if (animatedProgress > 0.002f) {
                val arcBrush = Brush.sweepGradient(
                    colors = listOf(activeColor, activeAccentColor, activeColor),
                )
                drawArc(
                    brush = arcBrush,
                    startAngle = startAngle,
                    sweepAngle = maxSweepAngle * animatedProgress,
                    useCenter = false,
                    style = stroke,
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$animatedValue$suffix",
                style = valueTextStyle,
                color = textColor,
                maxLines = 1,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = subtitleColor,
                    maxLines = 1,
                )
            }
        }
    }
}

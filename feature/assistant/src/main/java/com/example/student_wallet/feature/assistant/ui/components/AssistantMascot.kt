package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.student_wallet.feature.assistant.ui.AssistantMood
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.assistant.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class MascotPose { IDLE, BLINK, WAVE }

@Composable
internal fun rememberAssistantMotionEnabled(inForeground: Boolean): Boolean {
    val resolver = LocalContext.current.contentResolver
    val setting = Settings.Global.ANIMATOR_DURATION_SCALE
    var scaleEnabled by remember(resolver, inForeground) {
        mutableStateOf(inForeground && Settings.Global.getFloat(resolver, setting, 1f) > 0f)
    }
    DisposableEffect(resolver, inForeground) {
        if (!inForeground) return@DisposableEffect onDispose {}
        fun updateScale() {
            scaleEnabled = Settings.Global.getFloat(resolver, setting, 1f) > 0f
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = updateScale()
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(setting), false, observer)
        updateScale()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return inForeground && scaleEnabled
}

@Composable
internal fun CelebratingMascot(motionEnabled: Boolean, modifier: Modifier = Modifier) {
    var pose by remember { mutableStateOf(MascotPose.IDLE) }
    val lift = remember { Animatable(0f) }
    val tilt = remember { Animatable(0f) }
    val squash = remember { Animatable(0f) }

    LaunchedEffect(motionEnabled) {
        pose = MascotPose.IDLE
        lift.snapTo(0f)
        tilt.snapTo(0f)
        squash.snapTo(0f)
        if (!motionEnabled) return@LaunchedEffect

        // Cheerful entry double-hop + wave
        pose = MascotPose.WAVE
        squash.animateTo(1f, tween(90))
        squash.animateTo(-0.7f, tween(110))
        lift.animateTo(0f, keyframes {
            durationMillis = 620
            1f at 160
            0.05f at 320
            0.55f at 460
        })
        squash.animateTo(0f, tween(140))
        pose = MascotPose.IDLE

        // A few more signs of life, then rest.
        repeat(3) {
            delay(1_800)
            tilt.animateTo(5f, tween(340, easing = FastOutSlowInEasing))
            pose = MascotPose.BLINK
            delay(150)
            pose = MascotPose.IDLE
            tilt.animateTo(-4f, tween(360, easing = FastOutSlowInEasing))
            tilt.animateTo(0f, tween(280, easing = FastOutSlowInEasing))
        }
    }

    AssistantMascot(
        modifier = modifier.graphicsLayer {
            val movement = if (motionEnabled) lift.value else 0f
            val squeeze = if (motionEnabled) squash.value else 0f
            transformOrigin = TransformOrigin(0.5f, 0.88f)
            translationY = -movement * 6.dp.toPx()
            rotationZ = if (motionEnabled) movement * 8f + tilt.value else 0f
            scaleX = 1f + squeeze * 0.08f
            scaleY = 1f - squeeze * 0.08f
        },
        pose = if (motionEnabled) pose else MascotPose.IDLE,
    )
}

/**
 * The robot in one [mood]: a short movement when the mood changes and a small mark that says the same without motion. Only
 * THINKING keeps moving, for as long as there is something to wait for.
 */
@Composable
internal fun MoodMascot(mood: AssistantMood, motionEnabled: Boolean, modifier: Modifier = Modifier) {
    val turn = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    var pose by remember { mutableStateOf(MascotPose.IDLE) }
    LaunchedEffect(mood, motionEnabled) {
        turn.snapTo(0f)
        lift.snapTo(0f)
        pose = when (mood) {
            AssistantMood.GREETING, AssistantMood.SUCCESS -> MascotPose.WAVE
            AssistantMood.THINKING -> MascotPose.BLINK
            else -> MascotPose.IDLE
        }
        if (!motionEnabled) return@LaunchedEffect
        when (mood) {
            AssistantMood.GREETING, AssistantMood.SUCCESS -> {
                lift.animateTo(1f, tween(170, easing = FastOutSlowInEasing))
                lift.animateTo(0f, tween(190, easing = FastOutSlowInEasing))
                delay(900)
                pose = MascotPose.IDLE
            }
            AssistantMood.NEED_CLARIFICATION, AssistantMood.LISTENING -> turn.animateTo(-8f, tween(220))
            AssistantMood.WARNING, AssistantMood.ERROR -> for (angle in listOf(5f, -5f, 0f)) turn.animateTo(angle, tween(90))
            AssistantMood.THINKING -> while (isActive) {
                turn.animateTo(4f, tween(620, easing = FastOutSlowInEasing))
                turn.animateTo(-4f, tween(620, easing = FastOutSlowInEasing))
            }
            AssistantMood.IDLE -> Unit
        }
    }
    Box(modifier) {
        AssistantMascot(
            Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 0.88f)
                rotationZ = turn.value
                translationY = -lift.value * 5.dp.toPx()
            },
            pose,
        )
        val colors = MaterialTheme.colorScheme
        val mark: Pair<ImageVector, Color>? = when (mood) {
            AssistantMood.SUCCESS -> Icons.Filled.CheckCircle to colors.primary
            AssistantMood.NEED_CLARIFICATION -> Icons.AutoMirrored.Filled.Help to colors.primary
            AssistantMood.WARNING -> Icons.Filled.Info to colors.tertiary
            AssistantMood.ERROR -> Icons.Filled.Error to colors.error
            AssistantMood.LISTENING -> Icons.Filled.Mic to colors.primary
            else -> null
        }
        if (mark != null) {
            Icon(mark.first, contentDescription = null, tint = mark.second,
                modifier = Modifier.align(Alignment.BottomEnd).size(14.dp).background(colors.surface, CircleShape))
        }
    }
}

/**
 * Free-floating companion mascot stage with reactive ground shadow, soft aura glow,
 * playful dancing sparkles, and cartoon squash-and-stretch transform pivoted at the feet.
 */
@Composable
internal fun FloatingDancingMascot(
    pose: MascotPose,
    jumpDp: Float,
    swayDp: Float,
    tiltDeg: Float,
    squashFactor: Float,
    sparkleProgress: Float,
    pressed: Boolean,
    modifier: Modifier = Modifier,
    spriteSize: Dp = 66.dp,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val glowColor = if (isDark) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    }
    val sparkleGold = Color(0xFFFACC15)
    val sparkleMint = if (isDark) Color(0xFF6EE7B7) else Color(0xFF10B981)
    val shadowColor = if (isDark) Color.Black else Color(0xFF064E35)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Aura glow + reactive ground shadow + celebratory dance sparkles
        Canvas(modifier = Modifier.fillMaxSize()) {
            val liftRatio = (jumpDp / 14f).coerceIn(0f, 1f)
            val centerX = size.width * 0.5f + swayDp.dp.toPx()

            // Soft floating aura so the dark-outlined mascot reads crisply in both Light & Dark themes
            val auraRadius = size.minDimension * 0.44f
            val auraCenter = Offset(centerX, size.height * 0.52f - jumpDp.dp.toPx() * 0.65f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowColor.copy(alpha = (if (isDark) 0.28f else 0.16f) + sparkleProgress * 0.10f),
                        Color.Transparent,
                    ),
                    center = auraCenter,
                    radius = auraRadius,
                ),
                radius = auraRadius,
                center = auraCenter,
            )

            // Reactive oval shadow under feet: shrinks & lightens when jumping, widens on squash
            val shadowWidth = size.width * (0.50f - liftRatio * 0.17f + squashFactor * 0.06f)
            val shadowHeight = size.height * (0.11f - liftRatio * 0.035f)
            val shadowAlpha = ((if (isDark) 0.46f else 0.22f) * (1f - liftRatio * 0.52f)).coerceIn(0.05f, 0.5f)
            drawOval(
                color = shadowColor.copy(alpha = shadowAlpha),
                topLeft = Offset(centerX - shadowWidth / 2f, size.height - shadowHeight - 2.dp.toPx()),
                size = Size(shadowWidth, shadowHeight),
            )

            // Playful sparkles & micro-stars popping around head when dancing/hopping
            if (sparkleProgress > 0.02f) {
                val fade = sin(sparkleProgress.coerceIn(0f, 1f) * PI).toFloat()
                val rise = sparkleProgress * 12.dp.toPx()

                drawFourPointStar(
                    center = Offset(size.width * 0.16f - sparkleProgress * 3.dp.toPx(), size.height * 0.26f - rise),
                    radius = (3.4f + fade * 2.2f).dp.toPx(),
                    color = sparkleGold.copy(alpha = fade * 0.92f),
                )
                drawFourPointStar(
                    center = Offset(size.width * 0.86f + sparkleProgress * 3.dp.toPx(), size.height * 0.22f - rise * 0.85f),
                    radius = (2.8f + fade * 1.9f).dp.toPx(),
                    color = sparkleMint.copy(alpha = fade * 0.90f),
                )
                drawCircle(
                    color = sparkleGold.copy(alpha = fade * 0.80f),
                    radius = (1.6f + fade * 1.1f).dp.toPx(),
                    center = Offset(size.width * 0.78f, size.height * 0.10f - rise * 0.6f),
                )
            }
        }

        val pressSquashX = if (pressed) 1.09f else 1f
        val pressSquashY = if (pressed) 0.89f else 1f

        AssistantMascot(
            modifier = Modifier
                .size(spriteSize)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0.88f)
                    translationX = swayDp.dp.toPx()
                    translationY = -(jumpDp + 4f).dp.toPx()
                    rotationZ = tiltDeg
                    scaleX = (1f + squashFactor * 0.12f) * pressSquashX
                    scaleY = (1f - squashFactor * 0.11f) * pressSquashY
                },
            pose = pose,
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFourPointStar(
    center: Offset,
    radius: Float,
    color: Color,
) {
    val inner = radius * 0.34f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    drawPath(path = path, color = color)
}

@Composable
internal fun AssistantMascot(modifier: Modifier = Modifier, pose: MascotPose = MascotPose.IDLE) {
    val sheet = ImageBitmap.imageResource(R.drawable.assistant_mascot)
    val frameSize = sheet.height
    Canvas(modifier) {
        val edge = size.minDimension.roundToInt()
        drawImage(
            image = sheet,
            srcOffset = IntOffset(pose.ordinal * frameSize, 0),
            srcSize = IntSize(frameSize, frameSize),
            dstOffset = IntOffset(((size.width - edge) / 2).roundToInt(), ((size.height - edge) / 2).roundToInt()),
            dstSize = IntSize(edge, edge),
        )
    }
}

package com.example.student_wallet.feature.assistant.ui.components

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.assistant.R
import kotlin.math.roundToInt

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
    var played by remember { mutableStateOf(false) }
    var waving by remember { mutableStateOf(false) }
    val lift = remember { Animatable(0f) }
    LaunchedEffect(motionEnabled) {
        if (played) return@LaunchedEffect
        played = true
        if (!motionEnabled) return@LaunchedEffect
        waving = true
        try {
            lift.animateTo(0f, keyframes {
                durationMillis = 500
                1f at 145
                0.2f at 290
                0.35f at 360
            })
        } finally {
            waving = false
        }
    }
    AssistantMascot(
        modifier = modifier.graphicsLayer {
            val movement = if (motionEnabled && waving) lift.value else 0f
            translationY = -movement * 4.dp.toPx()
            rotationZ = movement * 7f
            scaleX = 1f + movement * 0.06f
            scaleY = scaleX
        },
        pose = if (motionEnabled && waving) MascotPose.WAVE else MascotPose.IDLE,
    )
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

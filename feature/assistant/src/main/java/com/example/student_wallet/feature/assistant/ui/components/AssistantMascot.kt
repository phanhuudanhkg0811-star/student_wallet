package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.student_wallet.feature.assistant.R
import kotlin.math.roundToInt

internal enum class MascotPose { IDLE, BLINK, WAVE }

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

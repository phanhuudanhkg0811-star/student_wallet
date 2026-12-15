package com.example.student_wallet.feature.scanner.common.camera

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp

/** The receipt analyzer samples the center of the preview. */
@Composable
internal fun ScanFrame(qr: Boolean, sharp: Boolean = false, blurry: Boolean = false) {
    val mint = Color(0xFF65EDBA)
    val color by animateColorAsState(if (sharp) mint else if (blurry) Color(0xFFFFCA70) else Color.White, label = "Frame")
    val sweep = if (qr) {
        rememberInfiniteTransition(label = "Scan").animateFloat(
            initialValue = 0.08f,
            targetValue = 0.92f,
            animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "Scan line",
        )
    } else null
    Canvas(Modifier.fillMaxSize()) {
        val ratio = if (qr) 1f else 0.71f
        val w = minOf(size.width * 0.77f, size.height * 0.78f * ratio, 340.dp.toPx())
        val h = w / ratio
        val left = center.x - w / 2
        val top = center.y - h / 2
        val radius = minOf(w / 8, 16.dp.toPx())
        val arm = radius * 2
        val shade = Color.Black.copy(alpha = 0.32f)
        drawRect(shade, size = Size(size.width, top))
        drawRect(shade, Offset(0f, top + h), Size(size.width, top))
        drawRect(shade, Offset(0f, top), Size(left, h))
        drawRect(shade, Offset(left + w, top), Size(left, h))
        val corner = Path().apply {
            moveTo(-arm, 0f)
            lineTo(-radius, 0f)
            arcTo(Rect(-2 * radius, 0f, 0f, 2 * radius), -90f, 90f, false)
            lineTo(0f, arm)
        }
        for (index in 0..3) {
            val pivot = Offset(if (index < 2) left + w else left, if (index == 0 || index == 3) top else top + h)
            translate(left = pivot.x, top = pivot.y) {
                rotate(index * 90f, Offset.Zero) {
                    drawPath(corner, Color.Black.copy(alpha = 0.35f), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(corner, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
        sweep?.let {
            val y = top + h * it.value
            drawLine(mint, Offset(left + radius, y), Offset(left + w - radius, y), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

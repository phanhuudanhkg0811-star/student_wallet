package com.example.student_wallet.ui.welcome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.student_wallet.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val ornamentMint = Color(0xFFCEF2DC)
private val ornamentGold = Color(0xFFFFDB8F)

@Composable
internal fun WelcomeBackdrop(progress: State<Float>, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val reveal = welcomeProgress(progress.value, 0f, 0.48f)
        val line = ink.copy(alpha = 0.14f * reveal)
        repeat(3) { index ->
            val step = 15.dp.toPx() * index
            drawOval(
                color = line,
                topLeft = Offset(size.width * 0.60f - step, -size.width * 0.32f - step),
                size = Size(size.width * 0.56f + step * 2, size.width * 0.68f + step * 2),
                style = Stroke(1.dp.toPx()),
            )
            drawOval(
                color = line,
                topLeft = Offset(-size.width * 0.35f - step, size.height * 0.82f - step),
                size = Size(size.width * 0.58f + step * 2, size.width * 0.61f + step * 2),
                style = Stroke(1.dp.toPx()),
            )
        }
        repeat(5) { column ->
            repeat(6) { row ->
                val opacity = 0.18f * reveal * (1f - (column + row) * 0.055f)
                drawCircle(
                    color = ink.copy(alpha = opacity),
                    radius = 1.dp.toPx(),
                    center = Offset(size.width - (13 + column * 8).dp.toPx(), size.height * 0.69f + row * 8.dp.toPx()),
                )
            }
        }
    }
}

@Composable
internal fun WelcomeArtwork(height: Dp, progress: State<Float>) {
    val frame = RoundedCornerShape(30.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .welcomeReveal(progress, start = 0.05f, end = 0.54f)
            .shadow(14.dp, frame)
            .clip(frame)
            .background(Brush.linearGradient(listOf(Color(0xFFC5EBD2), Color(0xFF427F65), Color(0xFF07533D))))
            .padding(3.dp),
    ) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(27.dp))) {
            Image(
                painter = painterResource(R.drawable.welcome_city),
                contentDescription = stringResource(R.string.welcome_art_description),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val settles = welcomeProgress(progress.value, 0.07f, 0.86f)
                    scaleX = 1.11f - 0.105f * settles
                    scaleY = scaleX
                    translationY = 9.dp.toPx() * (1f - settles)
                },
            )
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to Color(0xFF052F27).copy(alpha = 0.36f),
                        0.29f to Color.Transparent,
                        0.62f to Color.Transparent,
                        1f to Color(0xFF052F27).copy(alpha = 0.38f),
                    ),
                ),
            )
            Canvas(Modifier.matchParentSize()) {
                val reveal = welcomeProgress(progress.value, 0.16f, 0.66f)
                val trail = ornamentMint.copy(alpha = 0.56f * reveal)
                val inset = 9.dp.toPx()
                drawRoundRect(
                    color = trail,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = CornerRadius(20.dp.toPx()),
                    style = Stroke(0.8.dp.toPx()),
                )
                drawArtworkOrbit(progress.value, reveal)

                val glint = welcomeProgress(progress.value, 0.36f, 0.81f)
                val twinkle = (0.70 + 0.30 * cos((glint - 0.65) * PI)).toFloat()
                val right = Offset(size.width * 0.86f, size.height * 0.16f)
                drawWelcomeSparkle(right, 11.dp.toPx() * twinkle, ornamentGold.copy(alpha = 0.94f * glint))
                drawWelcomeSparkle(right + Offset(-17.dp.toPx(), 15.dp.toPx()), 5.dp.toPx(), ornamentMint.copy(alpha = glint))
                drawCircle(ornamentGold.copy(alpha = glint * 0.86f), 1.6.dp.toPx(), right + Offset(11.dp.toPx(), 16.dp.toPx()))
                val lower = Offset(size.width * 0.13f, size.height * 0.84f)
                drawWelcomeSparkle(lower, 8.dp.toPx(), ornamentMint.copy(alpha = 0.87f * glint))
                drawWelcomeSparkle(lower + Offset(16.dp.toPx(), -9.dp.toPx()), 4.dp.toPx(), ornamentGold.copy(alpha = glint))
            }
        }
    }
}

private fun DrawScope.drawArtworkOrbit(progress: Float, reveal: Float) {
    val orbitSize = size.width * 0.72f
    val origin = Offset(size.width * 0.58f, size.height - orbitSize * 0.53f)
    val angle = 174f + 78f * welcomeProgress(progress, 0.27f, 0.89f)
    repeat(3) { index ->
        val shift = index * 11.dp.toPx()
        drawArc(
            color = ornamentMint.copy(alpha = (0.42f - index * 0.09f) * reveal),
            startAngle = 165f,
            sweepAngle = (135f - 12f * index) * reveal,
            useCenter = false,
            topLeft = origin + Offset(shift, shift),
            size = Size(orbitSize - shift * 2, orbitSize - shift * 2),
            style = Stroke(0.9.dp.toPx()),
        )
    }
    val radians = angle * PI / 180
    val radius = orbitSize / 2f
    val point = origin + Offset(
        radius * (1f + cos(radians).toFloat()),
        radius * (1f + sin(radians).toFloat()),
    )
    drawCircle(ornamentGold.copy(alpha = 0.93f * reveal), 2.6.dp.toPx(), point)
}

internal fun DrawScope.drawWelcomeSparkle(center: Offset, radius: Float, color: Color) {
    val sparkle = Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x + radius * 0.15f, center.y - radius * 0.15f, center.x + radius, center.y)
        quadraticTo(center.x + radius * 0.15f, center.y + radius * 0.15f, center.x, center.y + radius)
        quadraticTo(center.x - radius * 0.15f, center.y + radius * 0.15f, center.x - radius, center.y)
        quadraticTo(center.x - radius * 0.15f, center.y - radius * 0.15f, center.x, center.y - radius)
        close()
    }
    drawPath(sparkle, color)
}

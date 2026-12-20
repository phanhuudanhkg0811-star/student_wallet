package com.example.student_wallet.feature.scanner

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction

@Composable
internal fun CaptureHero(onCapture: () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val height = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val compact = height / density.density < 740f || density.fontScale > 1.15f
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(22.dp), color = colors.primaryContainer) {
        Column(Modifier.padding(if (compact) 12.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.scanner_hero_title), style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold, color = colors.onPrimaryContainer)
                    if (!compact) Text(stringResource(R.string.scanner_hero_subtitle), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onPrimaryContainer)
                }
                ReceiptIllustration(compact)
            }
            ScannerAction(stringResource(R.string.scanner_capture_title), onClick = onCapture)
        }
    }
}

@Composable
private fun ReceiptIllustration(compact: Boolean) {
    var played by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (played) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!played) {
            played = true
            progress.animateTo(1f, tween(1200, easing = LinearEasing))
        }
    }
    val ink = Color(0xFF085C44)
    val accent = Color(0xFF00A975)
    Canvas(Modifier.size(if (compact) 76.dp else 112.dp)) {
        val t = progress.value
        val scan = ((t - .16f) / .54f).coerceIn(0f, 1f)
        val done = ((t - .7f) / .3f).coerceIn(0f, 1f)
        scale(size.width / 112f, pivot = Offset.Zero) {
            drawCircle(accent.copy(.12f), 47f, Offset(57f, 55f))
            rotate(-11f, Offset(56f, 56f)) {
                drawRoundRect(ink, Offset(21f, 17f), Size(65f, 79f), CornerRadius(9f))
            }
            translate(0f, -14f * (1f - t).coerceAtLeast(0f) + 4f * scan) {
                val paper = Path().apply {
                    moveTo(29f, 9f)
                    lineTo(89f, 9f)
                    lineTo(89f, 88f)
                    for (i in 1..10) lineTo(89f - i * 6, if (i % 2 == 0) 88f else 83f)
                    close()
                }
                drawPath(paper, Color.White)
                drawPath(paper, ink, style = Stroke(1.4f))
                drawRoundRect(ink, Offset(38f, 19f), Size(28f, 5f), CornerRadius(2f))
                for (i in 0..2) {
                    val y = 33f + i * 9f
                    drawLine(Color(0xFFBED9CF), Offset(38f, y), Offset(54f + 5f * i, y), 3f, StrokeCap.Round)
                    drawLine(ink, Offset(72f, y), Offset(79f, y), 3f, StrokeCap.Round)
                }
                drawRoundRect(Color(0xFFD4F6E8), Offset(36f, 59f), Size(46f, 16f), CornerRadius(4f))
                drawLine(accent, Offset(41f, 67f), Offset(72f, 67f), 4f, StrokeCap.Round)
            }
            for (i in 0..3) {
                rotate(i * 90f, Offset(56f, 54f)) {
                    val a = Offset(12f, 10f)
                    drawLine(accent, a, Offset(24f, 10f), 3f, StrokeCap.Round)
                    drawLine(accent, a, Offset(12f, 22f), 3f, StrokeCap.Round)
                }
            }
            val y = 14f + 76f * scan
            drawLine(accent.copy(alpha = 1f - done), Offset(9f, y), Offset(103f, y), 3f, StrokeCap.Round)
            if (done > 0f) scale(1f - (1f - done) * (1f - done), pivot = Offset(88f, 84f)) {
                drawCircle(Color.White, 20f, Offset(88f, 84f))
                drawCircle(accent, 17f, Offset(88f, 84f))
                drawLine(Color.White, Offset(80f, 84f), Offset(86f, 90f), 3.5f, StrokeCap.Round)
                drawLine(Color.White, Offset(86f, 90f), Offset(96f, 78f), 3.5f, StrokeCap.Round)
            }
        }
    }
}

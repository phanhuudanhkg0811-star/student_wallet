package com.example.student_wallet.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.theme.financeColors

@Composable
fun WalletOrnaments(
    tint: Color,
    modifier: Modifier = Modifier,
    highlight: Color = tint,
    animate: Boolean = false,
) {
    val entrance = remember(animate) { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(entrance) {
        if (animate) entrance.animateTo(1f, tween(740, easing = FastOutSlowInEasing))
    }

    Canvas(modifier) {
        val reveal = entrance.value
        val center = Offset(size.width - 14.dp.toPx(), size.height * 0.18f)
        repeat(3) { index ->
            drawCircle(
                color = tint.copy(alpha = tint.alpha * reveal * (1f - index * 0.22f)),
                radius = size.minDimension * (0.43f + index * 0.17f),
                center = center,
                style = Stroke(1.dp.toPx()),
            )
        }
        val sparkle = Offset(size.width - 32.dp.toPx(), size.height * 0.70f)
        drawWalletSparkle(sparkle, 7.dp.toPx() * reveal, highlight.copy(alpha = highlight.alpha * reveal))
        drawWalletSparkle(
            sparkle - Offset(15.dp.toPx(), 12.dp.toPx()),
            3.dp.toPx(),
            highlight.copy(alpha = highlight.alpha * reveal * 0.55f),
        )
        repeat(3) { column ->
            repeat(3) { row ->
                drawCircle(
                    color = tint.copy(alpha = tint.alpha * reveal * 0.7f),
                    radius = 1.dp.toPx(),
                    center = Offset(size.width - (16 + column * 6).dp.toPx(), size.height - (10 + row * 6).dp.toPx()),
                )
            }
        }
    }
}

fun DrawScope.drawWalletSparkle(center: Offset, radius: Float, color: Color) {
    val sparkle = Path().apply {
        val inset = radius * 0.15f
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x + inset, center.y - inset, center.x + radius, center.y)
        quadraticTo(center.x + inset, center.y + inset, center.x, center.y + radius)
        quadraticTo(center.x - inset, center.y + inset, center.x - radius, center.y)
        quadraticTo(center.x - inset, center.y - inset, center.x, center.y - radius)
        close()
    }
    drawPath(sparkle, color)
}

@Composable
fun WalletScreenHeading(title: String, subtitle: String, trailing: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(23.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(colors.primaryContainer, colors.surface)))
            .border(1.dp, MaterialTheme.financeColors.cardBorder, shape),
    ) {
        WalletOrnaments(
            tint = colors.primary.copy(alpha = 0.14f),
            highlight = colors.primary.copy(alpha = 0.31f),
            modifier = Modifier.matchParentSize(),
            animate = true,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.onSurface,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(subtitle, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            trailing()
        }
    }
}

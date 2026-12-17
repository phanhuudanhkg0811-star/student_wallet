package com.example.student_wallet.feature.transaction.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.components.drawWalletSparkle
import com.example.student_wallet.feature.transaction.R
import kotlin.math.cos
import kotlin.math.sin

internal data class LedgerNotice(
    override val message: String,
    val saved: Boolean,
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

@Composable
internal fun LedgerSnackbar(data: SnackbarData) {
    if ((data.visuals as? LedgerNotice)?.saved != true) {
        Snackbar(snackbarData = data)
        return
    }
    val progress = remember(data) { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(880)) }
    Snackbar(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.small, containerColor = LedgerColors.Ink, contentColor = Color.White,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val t = progress.value
                    repeat(8) { i ->
                        val angle = i * Math.PI / 4
                        val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                        val tint = if (i % 2 == 0) LedgerColors.Apricot else LedgerColors.Mint
                        drawWalletSparkle(center + direction * (12 + 13 * t).dp.toPx(),
                            (3.5f * sin(Math.PI * t)).toFloat().dp.toPx(), tint)
                    }
                }
                Icon(Icons.Filled.Check, null, Modifier.size(26.dp).graphicsLayer {
                    val scale = (progress.value * 4f).coerceAtMost(1f)
                    scaleX = scale
                    scaleY = scale
                    rotationZ = -35f * (1 - scale)
                }.background(LedgerColors.Mint, CircleShape).padding(4.dp), tint = LedgerColors.Ink)
            }
            Text(data.visuals.message, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
internal fun LoadingRows() {
    val loading = stringResource(R.string.transaction_loading)
    val transition = rememberInfiniteTransition(label = "loading")
    val opacity by transition.animateFloat(.45f, 1f,
        infiniteRepeatable(tween(680), RepeatMode.Reverse), label = "skeleton")
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().semantics { contentDescription = loading }
        .graphicsLayer { alpha = opacity }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { index ->
            Row(Modifier.fillMaxWidth().background(colors.surface, MaterialTheme.shapes.small).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.size(38.dp).background(colors.secondaryContainer, MaterialTheme.shapes.extraSmall))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Spacer(Modifier.fillMaxWidth(.62f + .12f * index).height(12.dp).background(colors.surfaceVariant, CircleShape))
                    Spacer(Modifier.fillMaxWidth(.5f).height(8.dp).background(colors.surfaceVariant, CircleShape))
                }
                Spacer(Modifier.width(66.dp).height(14.dp).background(colors.surfaceVariant, CircleShape))
            }
        }
    }
}

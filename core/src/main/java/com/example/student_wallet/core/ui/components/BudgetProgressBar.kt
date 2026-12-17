package com.example.student_wallet.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.budget.BudgetLevel
import com.example.student_wallet.core.domain.budget.budgetLevel
import com.example.student_wallet.core.domain.budget.budgetProgress
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import kotlin.math.roundToInt

@Composable
fun BudgetProgressBar(
    title: String,
    spentLabel: String,
    spent: Long,
    limit: Long,
    modifier: Modifier = Modifier,
    categoryColor: Color? = null,
) {
    val progress = budgetProgress(spent, limit)
    val level = budgetLevel(spent, limit)
    val finance = MaterialTheme.financeColors

    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }

    val animatedProgress by animateFloatAsState(
        targetValue = if (revealed) progress else 0f,
        animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
        label = "budgetBarProgress",
    )

    val targetColor = when (level) {
        BudgetLevel.OK -> finance.budgetOk
        BudgetLevel.WARN -> finance.budgetWarn
        BudgetLevel.BAD -> finance.budgetBad
    }
    val barColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 400),
        label = "budgetBarColor",
    )

    val alpha = if (level == BudgetLevel.BAD) {
        val transition = rememberInfiniteTransition(label = "budgetPulse")
        val animatedAlpha by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.56f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 720),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "budgetPulseAlpha",
        )
        animatedAlpha
    } else {
        1f
    }

    val rawPercent = if (limit > 0L) ((spent.toDouble() / limit.toDouble()) * 100.0).roundToInt() else 0

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                categoryColor?.let { Box(Modifier.size(8.dp).background(it, CircleShape)) }
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = spentLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(barColor.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "$rawPercent%",
                        style = MaterialTheme.typography.labelMedium,
                        color = barColor,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (animatedProgress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = animatedProgress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .alpha(alpha)
                        .clip(RoundedCornerShape(99.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(barColor.copy(alpha = 0.85f), barColor),
                            ),
                        ),
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BudgetProgressBarPreview() {
    Student_walletTheme {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BudgetProgressBar("🍜 Ăn uống", "1.100k / 2.000k", 1_100_000L, 2_000_000L)
            BudgetProgressBar("🏠 Tiền trọ & điện nước", "1.150k / 1.500k", 1_150_000L, 1_500_000L)
            BudgetProgressBar("🎮 Giải trí", "420k / 400k", 420_000L, 400_000L)
        }
    }
}

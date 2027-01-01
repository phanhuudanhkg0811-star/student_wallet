package com.example.student_wallet.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.student_wallet.core.R
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import kotlin.math.roundToInt

private const val MASKED_BALANCE = "••••••••"

@Composable
fun BalanceCard(
    balance: Long,
    monthlyIncome: Long,
    monthlyExpense: Long,
    periodLabel: String,
    modifier: Modifier = Modifier,
    currency: CurrencyOption = CurrencyOption.VND,
    initialHidden: Boolean = false,
    trendLabel: String? = null,
    onHiddenChange: (Boolean) -> Unit = {},
) {
    val finance = MaterialTheme.financeColors
    var isHidden by rememberSaveable { mutableStateOf(initialHidden) }

    val shimmerTransition = rememberInfiniteTransition(label = "balanceCardSheen")
    val sheenProgress by shimmerTransition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "balanceCardSheenOffset",
    )

    val netMonthly = monthlyIncome - monthlyExpense
    val computedTrend = trendLabel ?: when {
        monthlyIncome > 0L && netMonthly >= 0L -> {
            val savedPct = ((netMonthly.toDouble() / monthlyIncome.toDouble()) * 100.0).roundToInt()
            stringResource(R.string.core_balance_trend_saved, MoneyFormatter.format(netMonthly, currency), savedPct)
        }
        monthlyIncome > 0L -> {
            stringResource(R.string.core_balance_trend_deficit, MoneyFormatter.format(-netMonthly, currency))
        }
        monthlyExpense > 0L -> {
            stringResource(R.string.core_balance_trend_spent, MoneyFormatter.format(monthlyExpense, currency))
        }
        else -> null
    }
    val isPositiveTrend = netMonthly >= 0L

    val shape = RoundedCornerShape(26.dp)
    val gradient = Brush.linearGradient(
        colors = listOf(
            finance.balanceGradientStart,
            finance.balanceGradientMid,
            finance.balanceGradientEnd,
        ),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(gradient)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.24f),
                        Color.White.copy(alpha = 0.06f),
                    ),
                ),
                shape = shape,
            ),
    ) {
        WalletOrnaments(
            tint = Color.White.copy(alpha = 0.20f),
            highlight = Color(0xFFFFDB8F).copy(alpha = 0.82f),
            modifier = Modifier.matchParentSize(),
            animate = true,
        )
        // Ambient Finora glows + soft sweeping sheen
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        finance.heroGlow.copy(alpha = 0.24f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.14f),
                    radius = size.width * 0.48f,
                ),
                radius = size.width * 0.48f,
                center = Offset(size.width * 0.88f, size.height * 0.14f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.06f),
                radius = 78.dp.toPx(),
                center = Offset(size.width - 56.dp.toPx(), size.height + 16.dp.toPx()),
            )

            val sheenX = size.width * sheenProgress
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                    start = Offset(sheenX - size.width * 0.22f, 0f),
                    end = Offset(sheenX + size.width * 0.22f, size.height),
                ),
            )
        }

        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountBalanceWallet,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = periodLabel,
                        color = Color.White.copy(alpha = 0.86f),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(finance.heroPillBackground)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = currency.name,
                        color = Color.White.copy(alpha = 0.92f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AnimatedMetricText(
                    text = if (isHidden) MASKED_BALANCE else MoneyFormatter.format(balance, currency),
                    color = Color.White,
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.weight(1f, fill = false),
                )

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                        .pressScaleClickable(pressedScale = 0.88f) { isHidden = !isHidden; onHiddenChange(isHidden) },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = isHidden,
                        transitionSpec = {
                            (fadeIn(tween(180)) + scaleIn(initialScale = 0.82f))
                                .togetherWith(fadeOut(tween(120)))
                        },
                        label = "privacyEyeIcon",
                    ) { hidden ->
                        Icon(
                            imageVector = if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = stringResource(
                                if (hidden) R.string.core_balance_show else R.string.core_balance_hide,
                            ),
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (computedTrend != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = if (isPositiveTrend) {
                            Icons.AutoMirrored.Filled.TrendingUp
                        } else {
                            Icons.AutoMirrored.Filled.TrendingDown
                        },
                        contentDescription = null,
                        tint = if (isPositiveTrend) Color(0xFF86EFAC) else Color(0xFFFCA5A5),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (isHidden) stringResource(R.string.core_balance_hidden_trend) else computedTrend,
                        color = Color.White.copy(alpha = 0.92f),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BalanceStatPill(
                    icon = Icons.Filled.ArrowDownward,
                    iconTint = Color(0xFF6EE7B7),
                    label = stringResource(R.string.core_balance_income),
                    value = if (isHidden) "••••••" else MoneyFormatter.format(monthlyIncome, currency),
                    modifier = Modifier.weight(1f),
                )
                BalanceStatPill(
                    icon = Icons.Filled.ArrowUpward,
                    iconTint = Color(0xFFFCA5A5),
                    label = stringResource(R.string.core_balance_expense),
                    value = if (isHidden) "••••••" else MoneyFormatter.format(monthlyExpense, currency),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun BalanceStatPill(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.13f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(15.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.80f),
                fontSize = 11.sp,
                maxLines = 1,
            )
            AnimatedMetricText(
                text = value,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BalanceCardPreview() {
    Student_walletTheme {
        BalanceCard(
            balance = 2_450_000L,
            monthlyIncome = 5_000_000L,
            monthlyExpense = 2_550_000L,
            periodLabel = "Tổng số dư · Tháng 12",
            modifier = Modifier.padding(16.dp),
        )
    }
}

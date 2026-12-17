package com.example.student_wallet.feature.transaction.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.feature.transaction.R

private val mint = Color(0xFFA5F8D9)
private val apricot = Color(0xFFFFD2A4)

@Composable
internal fun LedgerTotals(
    rows: List<Transaction>, currency: CurrencyOption, filtered: Boolean, unavailable: Boolean,
    totals: Pair<Long, Long>? = null,
) {
    val (income, expense) = totals ?: remember(rows) {
        rows.sumOf { if (it.type == TransactionType.INCOME) it.amount else 0L } to
            rows.sumOf { if (it.type == TransactionType.EXPENSE) it.amount else 0L }
    }
    val credit = if (unavailable) "—" else MoneyFormatter.formatSigned(income, true, currency)
    val debit = if (unavailable) "—" else MoneyFormatter.formatSigned(expense, false, currency)
    val style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold)
    val measurer = rememberTextMeasurer()
    val widest = maxOf(measurer.measure(credit, style).size.width, measurer.measure(debit, style).size.width)
    LedgerHero {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val split = density.fontScale <= 1.2f && widest <= (constraints.maxWidth - with(density) { 26.dp.roundToPx() }) / 2
            val metric: @Composable (Boolean, Modifier) -> Unit = { isIncome, modifier ->
                val tone = if (isIncome) mint else apricot
                Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(if (isIncome) Icons.Rounded.SouthWest else Icons.Rounded.NorthEast,
                            null, Modifier.size(21.dp).background(tone.copy(alpha = .16f), CircleShape).padding(3.dp), tint = tone)
                        Text(stringResource(when {
                            isIncome && filtered -> R.string.transaction_matched_income
                            isIncome -> R.string.transaction_total_income
                            filtered -> R.string.transaction_matched_expense
                            else -> R.string.transaction_total_expense
                        }), style = MaterialTheme.typography.labelMedium)
                    }
                    AnimatedContent(if (isIncome) credit else debit,
                        transitionSpec = { WalletMotion.rollingNumberTransition() }, label = "signedTotal") { value ->
                        Text(value, Modifier.horizontalScroll(rememberScrollState()), maxLines = 1,
                            softWrap = false, style = style, color = if (isIncome) mint else Color.White)
                    }
                }
            }
            if (split) {
                Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    metric(true, Modifier.weight(1f))
                    metric(false, Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    metric(true, Modifier.fillMaxWidth())
                    metric(false, Modifier.fillMaxWidth())
                }
            }
        }
        val sum = income.toDouble() + expense
        val preview = LocalInspectionMode.current
        var ready by remember { mutableStateOf(preview) }
        LaunchedEffect(Unit) { ready = true }
        val fill by animateFloatAsState(if (ready && sum > 0 && !unavailable) 1f else 0f, tween(480), label = "rail")
        val share by animateFloatAsState(if (sum > 0) (income / sum).toFloat() else 0f, tween(420), label = "incomeShare")
        Spacer(Modifier.height(2.dp))
        Canvas(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f))) {
            val width = size.width * fill
            val boundary = width * share
            val gap = if (share > 0f && share < 1f) 2.dp.toPx() else 0f
            drawRect(mint, size = Size(boundary, size.height))
            drawRect(apricot, Offset(boundary + gap, 0f), Size((width - boundary - gap).coerceAtLeast(0f), size.height))
        }
    }
}

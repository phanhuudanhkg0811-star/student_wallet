package com.example.student_wallet.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.R
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.budget.budgetProgress
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.core.ui.motion.AnimatedCircularScoreRing
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.financeColors
import kotlin.math.roundToInt

internal data class HomeColors(
    val background: Color,
    val surface: Color,
    val soft: Color,
    val edge: Color,
    val ink: Color,
    val muted: Color,
    val primary: Color,
    val income: Color,
    val coffee: Color,
)

@Composable
internal fun homeColors(): HomeColors =
    HomeColors(
        background = MaterialTheme.colorScheme.background,
        surface = MaterialTheme.colorScheme.surface,
        soft = MaterialTheme.financeColors.surfaceSubtle,
        edge = MaterialTheme.colorScheme.outlineVariant,
        ink = MaterialTheme.colorScheme.onSurface,
        muted = MaterialTheme.colorScheme.onSurfaceVariant,
        primary = MaterialTheme.colorScheme.primary,
        income = MaterialTheme.financeColors.income,
        coffee = MaterialTheme.financeColors.budgetWarn,
    )

internal data class HomeTxItem(
    val id: Long,
    val category: String,
    val title: String,
    val timeLabel: String,
    val amount: Long,
    val isIncome: Boolean,
    val categoryColorHex: Long?,
)

private data class HomeShortcut(val label: String, @DrawableRes val icon: Int, val onClick: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeShortcuts(
    colors: HomeColors,
    onOpenScanner: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenGroup: () -> Unit,
    onOpenSavings: () -> Unit,
) {
    val shortcuts = listOf(
        HomeShortcut(stringResource(R.string.home_shortcut_scan_receipt), R.drawable.ic_home_scan, onOpenScanner),
        HomeShortcut(stringResource(R.string.home_shortcut_scan_qr), R.drawable.ic_home_qr, onOpenQrScanner),
        HomeShortcut(stringResource(R.string.home_shortcut_split_group), R.drawable.ic_nav_group, onOpenGroup),
        HomeShortcut(stringResource(R.string.home_shortcut_savings), R.drawable.ic_home_savings, onOpenSavings),
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 285.dp || LocalDensity.current.fontScale >= 1.45f) 2 else 4
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            shortcuts.forEach { shortcut ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 48.dp)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .pressScaleClickable(pressedScale = 0.95f, onClick = shortcut.onClick)
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            contentDescription = shortcut.label
                        }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier.size(42.dp).clip(RoundedCornerShape(6.dp)).background(colors.soft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(shortcut.icon), null,
                            tint = colors.primary, modifier = Modifier.size(23.dp),
                        )
                    }
                    Text(
                        shortcut.label,
                        color = colors.ink,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
internal fun HomeSectionLabel(title: String, action: String, colors: HomeColors, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f).semantics { heading() },
            color = colors.ink,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 38.dp)
                .padding(start = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(action, color = colors.primary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
internal fun HomeRecentTransactions(
    items: List<HomeTxItem>,
    currency: CurrencyOption,
    colors: HomeColors,
    onOpenTransaction: () -> Unit,
    onOpenTransactionDetail: (Long) -> Unit = { onOpenTransaction() },
) {
    HomePanel(colors) {
        Column {
            if (items.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_no_transactions),
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    color = colors.muted,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            items.forEachIndexed { index, transaction ->
                if (index > 0) HorizontalDivider(color = colors.edge)
                HomeTransactionRow(transaction, currency, colors) {
                    onOpenTransactionDetail(transaction.id)
                }
            }
        }
    }
}

@Composable
private fun HomeTransactionRow(
    item: HomeTxItem,
    currency: CurrencyOption,
    colors: HomeColors,
    onClick: () -> Unit,
) {
    val storedTint = item.categoryColorHex?.let { Color(it) }
    val tint = when {
        storedTint != null && colors.surface.luminance() < 0.5f -> lerp(storedTint, Color.White, 0.36f)
        storedTint != null -> storedTint
        item.category == "Cà phê" -> colors.coffee
        else -> colors.primary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(tint.copy(alpha = 0.14f).compositeOver(colors.surface)),
            contentAlignment = Alignment.Center,
        ) {
            val icon = when {
                item.isIncome -> painterResource(R.drawable.ic_nav_wallet)
                item.category == "Ăn uống" -> painterResource(R.drawable.ic_home_food)
                item.category == "Cà phê" -> painterResource(R.drawable.ic_home_coffee)
                else -> rememberVectorPainter(Icons.AutoMirrored.Outlined.ReceiptLong)
            }
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val localizedCat = localizedCategoryName(item.category)
            val displayTitle = if (item.title == item.category) localizedCat else item.title
            Text(
                displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "$localizedCat · ${item.timeLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            MoneyFormatter.formatSigned(item.amount, item.isIncome, currency),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = if (item.isIncome) colors.income else colors.ink,
        )
    }
}

@Composable
internal fun HomeBudgetPanel(
    spent: Long,
    limit: Long,
    isReferenceBudget: Boolean,
    spending: List<HomeSpendingCategory>,
    categoryColors: Map<Long, Long>,
    currency: CurrencyOption,
    colors: HomeColors,
) {
    val progress = budgetProgress(spent, limit)
    val remaining = limit - spent
    val remainingLabel = if (remaining >= 0L) {
        stringResource(R.string.home_budget_remaining)
    } else {
        stringResource(R.string.home_budget_exceeded)
    }
    val limitLabel = if (isReferenceBudget) {
        stringResource(R.string.home_budget_reference_limit)
    } else {
        stringResource(R.string.home_budget_monthly_limit)
    }
    val percent = if (limit > 0L) (spent.toDouble() * 100 / limit).roundToInt() else 0
    val accent = if (remaining < 0L) MaterialTheme.colorScheme.error else colors.primary
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val fraction by animateFloatAsState(
        if (appeared) progress else 0f,
        animationSpec = tween(durationMillis = 450),
        label = "homeBudgetProgress",
    )
    val barShape = RoundedCornerShape(4.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.edge),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(remainingLabel, color = colors.muted, style = MaterialTheme.typography.labelMedium)
                        Text(
                            MoneyFormatter.format(kotlin.math.abs(remaining), currency),
                            color = accent,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Text(
                        stringResource(R.string.home_budget_percent_used, percent),
                        modifier = Modifier.background(accent.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        color = accent,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    Modifier.fillMaxWidth().height(7.dp).progressSemantics(progress)
                        .clip(barShape).background(colors.soft),
                ) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(barShape).background(accent))
                }
                Row(
                    Modifier.fillMaxWidth().background(colors.soft, RoundedCornerShape(9.dp)).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HomeAmountColumn(stringResource(R.string.home_budget_spent), spent, currency, colors.muted, colors.ink, Modifier.weight(1f))
                    HomeAmountColumn(limitLabel, limit, currency, colors.muted, colors.ink, Modifier.weight(1f))
                }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 15.dp), color = colors.edge)
            HomeBudgetBreakdown(spending, categoryColors, currency, colors)
        }
    }
}

@Composable
private fun HomeBudgetBreakdown(
    spending: List<HomeSpendingCategory>,
    categoryColors: Map<Long, Long>,
    currency: CurrencyOption,
    colors: HomeColors,
) {
    val dark = colors.surface.luminance() < 0.5f
    val tints = spending.map { category ->
        val stored = categoryColors[category.id]?.let { Color(it) }
        if (stored == null) colors.muted else if (dark) lerp(stored, Color.White, 0.36f) else stored
    }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.home_spending_by_category), color = colors.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (spending.isEmpty()) {
            Text(stringResource(R.string.home_no_monthly_expenses), color = colors.muted, style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            spending.forEachIndexed { index, category ->
                Box(Modifier.weight(category.amount.toFloat()).fillMaxHeight().background(tints[index]))
            }
        }
        spending.forEachIndexed { index, category ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(tints[index]))
                Text(localizedCategoryName(category.label), modifier = Modifier.weight(1f), color = colors.ink, style = MaterialTheme.typography.bodySmall)
                Text(MoneyFormatter.format(category.amount, currency), color = colors.ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun HomeAmountColumn(
    label: String,
    amount: Long,
    currency: CurrencyOption,
    labelColor: Color,
    amountColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = labelColor, style = MaterialTheme.typography.labelSmall)
        Text(MoneyFormatter.format(amount, currency), color = amountColor, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun HomeSavingsGoal(
    goal: WalletSavingGoal?,
    currency: CurrencyOption,
    colors: HomeColors,
    onOpenBudget: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column {
        HomeSectionLabel(
            stringResource(R.string.home_savings_goal),
            stringResource(R.string.home_manage),
            colors,
            onOpenBudget,
        )
        if (goal == null) {
            HomePanel(colors) {
                Text(stringResource(R.string.home_no_savings_goal), Modifier.padding(15.dp), color = colors.muted)
            }
            return@Column
        }
        val savedAmount = goal.saved
        val goalAmount = goal.target
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            border = BorderStroke(1.dp, colors.edge),
            color = colors.surface,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(Brush.linearGradient(listOf(colors.soft, colors.surface)))
                    .pressScaleClickable(pressedScale = 0.98f, onClick = onOpenBudget)
                    .padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Laptop, null, tint = colors.primary, modifier = Modifier.size(16.dp))
                            Text(stringResource(R.string.home_goal_progress), color = colors.muted, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(goal.name, color = colors.ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        Text(
                            if (savedAmount >= goalAmount) stringResource(R.string.home_goal_reached) else
                                stringResource(R.string.home_goal_remaining, MoneyFormatter.format(goalAmount - savedAmount, currency)),
                            color = colors.muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    AnimatedCircularScoreRing(
                        progress = savedAmount.toFloat() / goalAmount,
                        displayValue = (savedAmount * 100 / goalAmount).toInt(),
                        size = 64.dp,
                        strokeWidth = 5.dp,
                        activeColor = colors.primary,
                        activeAccentColor = MaterialTheme.financeColors.budgetOk,
                        trackColor = colors.edge,
                        textColor = colors.primary,
                        valueTextStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                    )
                }
                HorizontalDivider(color = colors.edge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeAmountColumn(stringResource(R.string.home_goal_saved), savedAmount, currency, colors.muted, colors.primary, Modifier.weight(1f))
                    HomeAmountColumn(stringResource(R.string.home_goal_target), goalAmount, currency, colors.muted, colors.ink, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HomePanel(colors: HomeColors, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(9.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.edge),
        content = content,
    )
}

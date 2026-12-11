package com.example.student_wallet.feature.security.audit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.components.SectionHeader
import com.example.student_wallet.core.ui.motion.AnimatedCircularScoreRing
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import org.koin.compose.viewmodel.koinViewModel
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val dayAxisLabels = listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")
private val fullDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@Composable
fun AuditJournalScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AuditJournalViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    AuditJournalContent(
        uiState = uiState,
        onBack = onBack,
        onPreviousMonth = viewModel::previousMonth,
        onNextMonth = viewModel::nextMonth,
        onToggleSampleData = viewModel::toggleSampleData,
        onSelectCell = viewModel::selectCell,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuditJournalContent(
    uiState: AuditJournalUiState,
    onBack: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToggleSampleData: (Boolean) -> Unit,
    onSelectCell: (DailyAuditCell) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Nhật ký kỷ luật tài chính", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                        )
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                AnimatedEntrance(index = 0) {
                    MonthSelectorCard(
                        month = uiState.selectedMonth,
                        canGoNext = uiState.canGoNextMonth,
                        useSampleData = uiState.useSampleData,
                        onPreviousMonth = onPreviousMonth,
                        onNextMonth = onNextMonth,
                        onToggleSampleData = onToggleSampleData,
                    )
                }
            }

            item {
                AnimatedEntrance(index = 1) {
                    FinancialScoreCard(summary = uiState.summary)
                }
            }

            item {
                AnimatedEntrance(index = 2) {
                    HeatmapCalendarCard(
                        summary = uiState.summary,
                        currency = uiState.currency,
                        selectedCell = uiState.selectedCell,
                        onSelectCell = onSelectCell,
                    )
                }
            }

            item {
                AnimatedEntrance(index = 3) {
                    MonthlyMetricsCard(
                        summary = uiState.summary,
                        currency = uiState.currency,
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthSelectorCard(
    month: YearMonth,
    canGoNext: Boolean,
    useSampleData: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToggleSampleData: (Boolean) -> Unit,
) {
    FinoraCard(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPreviousMonth) {
                Icon(imageVector = Icons.Filled.ChevronLeft, contentDescription = "Tháng trước")
            }
            AnimatedContent(
                targetState = month,
                transitionSpec = {
                    val forward = targetState.isAfter(initialState)
                    val offsetSign = if (forward) 1 else -1
                    (slideInHorizontally(tween(220)) { offsetSign * it / 2 } + fadeIn(tween(200)))
                        .togetherWith(
                            slideOutHorizontally(tween(180)) { -offsetSign * it / 2 } + fadeOut(tween(140)),
                        )
                },
                label = "auditMonthLabel",
            ) { targetMonth ->
                Text(
                    text = "Tháng ${targetMonth.monthValue.toString().padStart(2, '0')}/${targetMonth.year}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onNextMonth, enabled = canGoNext) {
                Icon(imageVector = Icons.Filled.ChevronRight, contentDescription = "Tháng sau")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Xem dữ liệu mẫu minh họa",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Switch(checked = useSampleData, onCheckedChange = onToggleSampleData)
        }
    }
}

@Composable
private fun FinancialScoreCard(summary: MonthlyAuditSummary) {
    val finance = MaterialTheme.financeColors
    val scoreColor = when (summary.grade) {
        AuditGrade.EXCELLENT, AuditGrade.GOOD -> finance.budgetOk
        AuditGrade.FAIR -> finance.budgetWarn
        AuditGrade.NEEDS_IMPROVEMENT -> finance.budgetBad
        AuditGrade.NO_DATA -> MaterialTheme.colorScheme.outline
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = "Điểm kỷ luật tài chính")
        FinoraCard(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedCircularScoreRing(
                    progress = (summary.score / 100f).coerceIn(0f, 1f),
                    displayValue = summary.score,
                    size = 96.dp,
                    strokeWidth = 10.dp,
                    activeColor = scoreColor,
                    activeAccentColor = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    textColor = scoreColor,
                    suffix = "",
                    subtitle = "/ 100",
                    subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    valueTextStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                    startAngle = 135f,
                    maxSweepAngle = 270f,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = scoreColor.copy(alpha = 0.14f),
                    ) {
                        Text(
                            text = summary.grade.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = scoreColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        text = summary.insightText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                BreakdownRow("Cân đối Thu - Chi", summary.breakdown.savingsScore, 40, scoreColor)
                BreakdownRow("Ghi chép đều đặn", summary.breakdown.consistencyScore, 30, scoreColor)
                BreakdownRow("Chi tiêu ổn định", summary.breakdown.stabilityScore, 20, scoreColor)
                BreakdownRow("Chuỗi ngày liên tiếp", summary.breakdown.streakScore, 10, scoreColor)
            }
        }
    }
}

@Composable
private fun BreakdownRow(
    label: String,
    points: Int,
    maxPoints: Int,
    barColor: Color,
) {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }

    val targetFraction = (points.toFloat() / maxPoints.toFloat()).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = if (revealed) targetFraction else 0f,
        animationSpec = tween(durationMillis = 640, easing = FastOutSlowInEasing),
        label = "breakdown_$label",
    )

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "$points / $maxPoints đ",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { animatedFraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(99.dp)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

@Composable
private fun HeatmapCalendarCard(
    summary: MonthlyAuditSummary,
    currency: CurrencyOption,
    selectedCell: DailyAuditCell?,
    onSelectCell: (DailyAuditCell) -> Unit,
) {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = "Heatmap kỷ luật chi tiêu (12 tuần)")
        FinoraCard(
            modifier = Modifier.animateContentSize(animationSpec = tween(260)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left weekday axis (T2..CN)
                Column(
                    modifier = Modifier.width(22.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    dayAxisLabels.forEach { dayLabel ->
                        Box(
                            modifier = Modifier.height(18.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                text = dayLabel,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                summary.heatmapWeeks.forEach { weekColumn ->
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        weekColumn.forEach { cell ->
                            if (cell == null) {
                                Spacer(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f),
                                )
                            } else {
                                val isSelected = selectedCell?.date == cell.date
                                val cellScale by animateFloatAsState(
                                    targetValue = if (isSelected) 1.22f else 1f,
                                    animationSpec = WalletMotion.SnappySpring,
                                    label = "heatCellScale_${cell.date}",
                                )
                                val fillColor = heatCellColor(cell.level, darkTheme)
                                val border = if (isSelected) {
                                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface)
                                } else {
                                    null
                                }
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = fillColor,
                                    border = border,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .graphicsLayer {
                                            scaleX = cellScale
                                            scaleY = cellScale
                                        }
                                        .alpha(if (cell.isInTargetMonth) 1f else 0.45f)
                                        .clip(RoundedCornerShape(4.dp))
                                        .pressScaleClickable(
                                            pressedScale = 0.86f,
                                            onClick = { onSelectCell(cell) },
                                        ),
                                ) {}
                            }
                        }
                    }
                }
            }

            // Legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeatLevel.entries.forEach { level ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(heatCellColor(level, darkTheme)),
                        )
                        Text(
                            text = level.label,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = selectedCell,
                transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(140))) },
                label = "selectedHeatmapDay",
            ) { currentCell ->
                if (currentCell != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.financeColors.surfaceSubtle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.financeColors.cardBorder,
                                shape = RoundedCornerShape(14.dp),
                            ),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Ngày ${currentCell.date.format(fullDateFormatter)} · ${currentCell.level.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Chi: ${MoneyFormatter.format(currentCell.expenseAmount, currency)} · Thu: ${MoneyFormatter.format(currentCell.incomeAmount, currency)} (${currentCell.transactionCount} GD)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Chạm vào bất kỳ ô ngày nào trên biểu đồ để xem chi tiết Thu/Chi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthlyMetricsCard(
    summary: MonthlyAuditSummary,
    currency: CurrencyOption,
) {
    val finance = MaterialTheme.financeColors

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = "Thống kê kỷ luật trong tháng")
        FinoraCard(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricBox(
                    label = "Tổng thu",
                    value = MoneyFormatter.format(summary.totalIncome, currency),
                    valueColor = finance.income,
                    modifier = Modifier.weight(1f),
                )
                MetricBox(
                    label = "Tổng chi",
                    value = MoneyFormatter.format(summary.totalExpense, currency),
                    valueColor = finance.expense,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricBox(
                    label = "Ngày không chi (No-Spend)",
                    value = "${summary.noSpendDaysCount} ngày",
                    valueColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                MetricBox(
                    label = "Chuỗi ghi chép dài nhất",
                    value = "${summary.longestLoggingStreak} ngày",
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricBox(
                    label = "Tỷ lệ tiết kiệm",
                    value = "${summary.savingsRatePercent}%",
                    valueColor = if (summary.savingsRatePercent >= 20) finance.income else finance.budgetWarn,
                    modifier = Modifier.weight(1f),
                )
                MetricBox(
                    label = "TB ngày có chi",
                    value = MoneyFormatter.format(summary.averageActiveDayExpense, currency),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MetricBox(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.financeColors.surfaceSubtle,
        border = BorderStroke(1.dp, MaterialTheme.financeColors.cardBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AnimatedMetricText(
                text = value,
                color = valueColor,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
            )
        }
    }
}

@Composable
private fun heatCellColor(level: HeatLevel, darkTheme: Boolean): Color = when (level) {
    HeatLevel.NONE -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    HeatLevel.LOW -> if (darkTheme) Color(0xFF145340) else Color(0xFF9BF2D2)
    HeatLevel.MEDIUM -> if (darkTheme) Color(0xFF0E805E) else Color(0xFF28B886)
    HeatLevel.HIGH -> MaterialTheme.financeColors.budgetWarn
    HeatLevel.PEAK -> MaterialTheme.financeColors.budgetBad
}

@Preview(showBackground = true)
@Composable
private fun AuditJournalPreview() {
    val month = YearMonth.of(2026, 11)
    val sample = AuditJournalAnalyzer.sampleTransactionsForMonth(month)
    Student_walletTheme {
        AuditJournalContent(
            uiState = AuditJournalUiState(
                selectedMonth = month,
                useSampleData = true,
                summary = AuditJournalAnalyzer.analyzeMonth(sample, month),
            ),
            onBack = {},
            onPreviousMonth = {},
            onNextMonth = {},
            onToggleSampleData = {},
            onSelectCell = {},
        )
    }
}

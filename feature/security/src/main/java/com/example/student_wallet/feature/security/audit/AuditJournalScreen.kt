package com.example.student_wallet.feature.security.audit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.motion.AnimatedCircularScoreRing
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.security.R
import com.example.student_wallet.feature.security.ui.WalletFeatureHero
import com.example.student_wallet.feature.security.ui.WalletHeroMint
import com.example.student_wallet.feature.security.ui.WalletPageHeader
import com.example.student_wallet.feature.security.ui.WalletSettingsCard
import com.example.student_wallet.feature.security.ui.WalletSettingsControlShape
import com.example.student_wallet.feature.security.ui.WalletSettingsIconButton
import com.example.student_wallet.feature.security.ui.WalletSettingsPagePadding
import com.example.student_wallet.feature.security.ui.WalletSettingsSpacing
import com.example.student_wallet.feature.security.ui.WalletSettingsSwitch
import org.koin.compose.viewmodel.koinViewModel
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val dayAxisLabelRes = listOf(
    R.string.security_audit_day_mon,
    R.string.security_audit_day_tue,
    R.string.security_audit_day_wed,
    R.string.security_audit_day_thu,
    R.string.security_audit_day_fri,
    R.string.security_audit_day_sat,
    R.string.security_audit_day_sun,
)
private val fullDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private const val WEEK_REVEAL_DELAY_MS = 34
private const val WEEK_REVEAL_DURATION_MS = 290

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
        topBar = { WalletPageHeader(stringResource(R.string.security_menu_audit_title), onBack) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = WalletSettingsPagePadding,
            verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing),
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
                        useSampleData = uiState.useSampleData,
                        selectedCell = uiState.selectedCell,
                        onSelectCell = onSelectCell,
                    )
                }
            }

            item {
                AnimatedEntrance(index = 3) {
                    ScoreBreakdownCard(summary = uiState.summary)
                }
            }

            item {
                AnimatedEntrance(index = 4) {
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
    WalletSettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WalletSettingsIconButton(Icons.Filled.ChevronLeft, stringResource(R.string.security_audit_prev_month), onClick = onPreviousMonth)
            AnimatedContent(
                targetState = month,
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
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
                    text = stringResource(
                        R.string.security_audit_month_format,
                        targetMonth.monthValue.toString().padStart(2, '0'),
                        targetMonth.year,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
            WalletSettingsIconButton(
                Icons.Filled.ChevronRight,
                stringResource(R.string.security_audit_next_month),
                onClick = onNextMonth,
                enabled = canGoNext,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.security_audit_sample_toggle),
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WalletSettingsSwitch(checked = useSampleData, onCheckedChange = onToggleSampleData)
        }
    }
}

@Composable
private fun FinancialScoreCard(summary: MonthlyAuditSummary) {
    WalletFeatureHero(
        label = stringResource(R.string.security_audit_score_label),
        title = localizedAuditGrade(summary.grade),
        description = summary.insightText,
        emphasized = true,
    ) {
        AnimatedCircularScoreRing(
            progress = (summary.score / 100f).coerceIn(0f, 1f),
            displayValue = summary.score,
            size = 68.dp,
            strokeWidth = 6.dp,
            activeColor = WalletHeroMint,
            activeAccentColor = Color.White,
            trackColor = Color.White.copy(alpha = 0.22f),
            textColor = Color.White,
            suffix = "",
            subtitle = "/ 100",
            subtitleColor = WalletHeroMint,
        )
    }
}

@Composable
private fun ScoreBreakdownCard(summary: MonthlyAuditSummary) {
    val finance = MaterialTheme.financeColors
    val scoreColor = when (summary.grade) {
        AuditGrade.EXCELLENT, AuditGrade.GOOD -> finance.budgetOk
        AuditGrade.FAIR -> finance.budgetWarn
        AuditGrade.NEEDS_IMPROVEMENT -> finance.budgetBad
        AuditGrade.NO_DATA -> MaterialTheme.colorScheme.outline
    }

    WalletSettingsCard {
        Text(stringResource(R.string.security_audit_breakdown_title), style = MaterialTheme.typography.titleMedium)
        BreakdownRow(stringResource(R.string.security_audit_score_savings), summary.breakdown.savingsScore, 40, scoreColor)
        BreakdownRow(stringResource(R.string.security_audit_score_consistency), summary.breakdown.consistencyScore, 30, scoreColor)
        BreakdownRow(stringResource(R.string.security_audit_score_stability), summary.breakdown.stabilityScore, 20, scoreColor)
        BreakdownRow(stringResource(R.string.security_audit_score_streak), summary.breakdown.streakScore, 10, scoreColor)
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
                text = stringResource(R.string.security_audit_points_format, points, maxPoints),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeatmapCalendarCard(
    summary: MonthlyAuditSummary,
    currency: CurrencyOption,
    useSampleData: Boolean,
    selectedCell: DailyAuditCell?,
    onSelectCell: (DailyAuditCell) -> Unit,
) {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    WalletSettingsCard(modifier = Modifier.animateContentSize(animationSpec = tween(260))) {
        Text(stringResource(R.string.security_audit_heatmap_title), style = MaterialTheme.typography.titleMedium)
        key(summary.month, useSampleData) {
            HeatmapGrid(summary.heatmapWeeks, selectedCell, darkTheme, onSelectCell)
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                        text = localizedHeatLevel(level),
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
                    shape = WalletSettingsControlShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.security_audit_day_detail_header,
                                currentCell.date.format(fullDateFormatter),
                                localizedHeatLevel(currentCell.level),
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(
                                R.string.security_audit_day_detail_body,
                                MoneyFormatter.format(currentCell.expenseAmount, currency),
                                MoneyFormatter.format(currentCell.incomeAmount, currency),
                                currentCell.transactionCount,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.security_audit_day_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HeatmapGrid(
    weeks: List<List<DailyAuditCell?>>,
    selectedCell: DailyAuditCell?,
    darkTheme: Boolean,
    onSelectCell: (DailyAuditCell) -> Unit,
) {
    val clock = remember { Animatable(0f) }
    val duration = WEEK_REVEAL_DURATION_MS + (weeks.size - 1).coerceAtLeast(0) * WEEK_REVEAL_DELAY_MS
    LaunchedEffect(duration) {
        clock.animateTo(duration.toFloat(), tween(durationMillis = duration, easing = LinearEasing))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            dayAxisLabelRes.forEach { dayRes ->
                Box(Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
                    Text(stringResource(dayRes), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        weeks.forEachIndexed { index, days ->
            val reveal = remember(clock, index) {
                derivedStateOf {
                    val elapsed = clock.value - index * WEEK_REVEAL_DELAY_MS
                    FastOutSlowInEasing.transform((elapsed / WEEK_REVEAL_DURATION_MS).coerceIn(0f, 1f))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEach { cell ->
                    if (cell == null) {
                        Spacer(Modifier.fillMaxWidth().height(18.dp))
                    } else {
                        HeatmapCell(
                            cell = cell,
                            selected = selectedCell?.date == cell.date,
                            reveal = reveal,
                            darkTheme = darkTheme,
                            onClick = { onSelectCell(cell) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatmapCell(
    cell: DailyAuditCell,
    selected: Boolean,
    reveal: State<Float>,
    darkTheme: Boolean,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.22f else 1f,
        animationSpec = WalletMotion.SnappySpring,
        label = "heatmapCellSelection",
    )
    val restingColor = heatCellColor(HeatLevel.NONE, darkTheme)
    val levelColor = heatCellColor(cell.level, darkTheme)
    val shape = RoundedCornerShape(4.dp)
    val selectedBorder = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface) else null

    val levelText = localizedHeatLevel(cell.level)
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = selectedBorder,
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp)
            .semantics {
                contentDescription = "${cell.date.format(fullDateFormatter)}, $levelText"
                this.selected = selected
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = 3.dp.toPx() * (1f - reveal.value)
            }
            .alpha(if (cell.isInTargetMonth) 1f else 0.45f)
            .clip(shape)
            .drawBehind { drawRect(lerp(restingColor, levelColor, reveal.value)) }
            .pressScaleClickable(pressedScale = 0.86f, onClick = onClick),
    ) {}
}

@Composable
private fun MonthlyMetricsCard(
    summary: MonthlyAuditSummary,
    currency: CurrencyOption,
) {
    val finance = MaterialTheme.financeColors

    WalletSettingsCard {
        Text(stringResource(R.string.security_audit_metrics_title), style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricBox(
                label = stringResource(R.string.security_export_stat_income),
                value = MoneyFormatter.format(summary.totalIncome, currency),
                valueColor = finance.income,
                modifier = Modifier.weight(1f),
            )
            MetricBox(
                label = stringResource(R.string.security_export_stat_expense),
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
                label = stringResource(R.string.security_audit_no_spend_days),
                value = stringResource(R.string.security_audit_days_count, summary.noSpendDaysCount),
                valueColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            MetricBox(
                label = stringResource(R.string.security_audit_longest_streak),
                value = stringResource(R.string.security_audit_days_count, summary.longestLoggingStreak),
                valueColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricBox(
                label = stringResource(R.string.security_audit_savings_rate),
                value = "${summary.savingsRatePercent}%",
                valueColor = if (summary.savingsRatePercent >= 20) finance.income else finance.budgetWarn,
                modifier = Modifier.weight(1f),
            )
            MetricBox(
                label = stringResource(R.string.security_audit_avg_active_day),
                value = MoneyFormatter.format(summary.averageActiveDayExpense, currency),
                valueColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun localizedHeatLevel(level: HeatLevel): String = when (level) {
    HeatLevel.NONE -> stringResource(R.string.security_audit_heat_none)
    HeatLevel.LOW -> stringResource(R.string.security_audit_heat_low)
    HeatLevel.MEDIUM -> stringResource(R.string.security_audit_heat_medium)
    HeatLevel.HIGH -> stringResource(R.string.security_audit_heat_high)
    HeatLevel.PEAK -> stringResource(R.string.security_audit_heat_peak)
}

@Composable
private fun localizedAuditGrade(grade: AuditGrade): String = when (grade) {
    AuditGrade.NO_DATA -> stringResource(R.string.security_audit_grade_no_data)
    AuditGrade.EXCELLENT -> stringResource(R.string.security_audit_grade_excellent)
    AuditGrade.GOOD -> stringResource(R.string.security_audit_grade_good)
    AuditGrade.FAIR -> stringResource(R.string.security_audit_grade_fair)
    AuditGrade.NEEDS_IMPROVEMENT -> stringResource(R.string.security_audit_grade_needs_improvement)
}

@Composable
private fun MetricBox(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = WalletSettingsControlShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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

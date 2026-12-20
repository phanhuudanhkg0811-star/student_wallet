package com.example.student_wallet.feature.assistant.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.RestaurantMenu
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.ui.QuickStatsSection
import com.example.student_wallet.feature.assistant.ui.QuickStatsShortcut

private data class AnalysisShortcut(val query: String, @StringRes val labelRes: Int)

private val shortcutsBySection = QuickStatsShortcut.entries.groupBy(QuickStatsShortcut::section)
private val analysisShortcuts = listOf(
    AnalysisShortcut("Dòng tiền ròng tháng này", R.string.assistant_quick_stats_net_cashflow),
    AnalysisShortcut("Phân tích chi tiêu cùng kỳ", R.string.assistant_quick_stats_period_analysis),
    AnalysisShortcut("Khoản chi bất thường", R.string.assistant_quick_stats_unusual_spending),
    AnalysisShortcut("Dự báo cuối tháng", R.string.assistant_quick_stats_month_forecast),
    AnalysisShortcut("Khoản chi định kỳ", R.string.assistant_quick_stats_recurring_spending),
    AnalysisShortcut("Nếu giảm 20% tiền ăn tháng này?", R.string.assistant_quick_stats_cut_food_20),
    AnalysisShortcut("Lập kế hoạch tháng tới", R.string.assistant_quick_stats_plan_next_month),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickStatsSheet(
    cloudCallsToday: Int?,
    tokens: Long?,
    consent: Boolean?,
    shareLabel: Boolean,
    onShare: (Boolean) -> Unit,
    setConsent: (Boolean) -> Unit,
    dailyCloudLimit: Int,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.assistant_quick_stats_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    stringResource(R.string.assistant_quick_stats_subtitle),
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            for ((section, shortcuts) in shortcutsBySection) {
                item(key = section.name) {
                    Text(
                        localizedSectionTitle(section),
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp).semantics { heading() },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(shortcuts, key = { it.name }) { shortcut ->
                    QuickStatsRow(shortcut, onClick = { onSelect(shortcut.question) })
                }
            }
            item {
                Text(
                    stringResource(R.string.assistant_quick_stats_section_analysis_plan),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
            items(analysisShortcuts, key = { it.query }) { shortcut ->
                Text(
                    stringResource(shortcut.labelRes),
                    modifier = Modifier.fillMaxWidth().clickable { onSelect(shortcut.query) }.padding(vertical = 15.dp),
                )
            }
            if (cloudCallsToday != null) {
                item {
                    HorizontalDivider(modifier = Modifier.padding(top = 12.dp))
                    Text(
                        stringResource(R.string.assistant_quick_stats_cloud_usage, cloudCallsToday, dailyCloudLimit),
                        modifier = Modifier.padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(
                            R.string.assistant_quick_stats_cloud_remaining,
                            (dailyCloudLimit - cloudCallsToday).coerceAtLeast(0),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        tokens?.let { stringResource(R.string.assistant_quick_stats_tokens_recorded, it) }
                            ?: stringResource(R.string.assistant_quick_stats_tokens_none),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (consent != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.assistant_quick_stats_use_cloud_toggle),
                                modifier = Modifier.weight(1f),
                            )
                            androidx.compose.material3.Switch(checked = consent, onCheckedChange = setConsent)
                        }
                        if (consent) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.assistant_quick_stats_share_label_toggle),
                                    modifier = Modifier.weight(1f),
                                )
                                androidx.compose.material3.Switch(checked = shareLabel, onCheckedChange = onShare)
                            }
                            Text(
                                stringResource(R.string.assistant_quick_stats_share_label_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            stringResource(R.string.assistant_quick_stats_use_cloud_desc),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickStatsRow(shortcut: QuickStatsShortcut, onClick: () -> Unit) {
    val icon = when (shortcut) {
        QuickStatsShortcut.TODAY_SPENDING -> Icons.Outlined.Today
        QuickStatsShortcut.MONTHLY_INCOME -> Icons.Outlined.AccountBalanceWallet
        QuickStatsShortcut.MONTHLY_FOOD_SPENDING -> Icons.Outlined.RestaurantMenu
        QuickStatsShortcut.TOP_CATEGORIES -> Icons.Outlined.PieChart
        QuickStatsShortcut.MONTH_COMPARISON -> Icons.Outlined.CompareArrows
        QuickStatsShortcut.RECENT_TRANSACTIONS -> Icons.Outlined.History
        QuickStatsShortcut.WEEK_SPENDING -> Icons.Outlined.DateRange
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Text(localizedShortcutLabel(shortcut), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun localizedSectionTitle(section: QuickStatsSection): String = when (section) {
    QuickStatsSection.STATISTICS -> stringResource(R.string.assistant_quick_stats_section_statistics)
    QuickStatsSection.COMPARISON -> stringResource(R.string.assistant_quick_stats_section_comparison)
    QuickStatsSection.HISTORY -> stringResource(R.string.assistant_quick_stats_section_history)
}

@Composable
private fun localizedShortcutLabel(shortcut: QuickStatsShortcut): String = when (shortcut) {
    QuickStatsShortcut.TODAY_SPENDING -> stringResource(R.string.assistant_quick_stats_today_spending)
    QuickStatsShortcut.MONTHLY_INCOME -> stringResource(R.string.assistant_quick_stats_monthly_income)
    QuickStatsShortcut.MONTHLY_FOOD_SPENDING -> stringResource(R.string.assistant_quick_stats_monthly_food_spending)
    QuickStatsShortcut.TOP_CATEGORIES -> stringResource(R.string.assistant_quick_stats_top_categories)
    QuickStatsShortcut.MONTH_COMPARISON -> stringResource(R.string.assistant_quick_stats_month_comparison)
    QuickStatsShortcut.RECENT_TRANSACTIONS -> stringResource(R.string.assistant_quick_stats_recent_transactions)
    QuickStatsShortcut.WEEK_SPENDING -> stringResource(R.string.assistant_quick_stats_week_spending)
}

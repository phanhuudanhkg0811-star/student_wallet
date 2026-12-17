package com.example.student_wallet.feature.assistant.ui.components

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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.assistant.ui.QuickStatsShortcut

private val shortcutsBySection = QuickStatsShortcut.entries.groupBy(QuickStatsShortcut::section)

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
                    "Thống kê nhanh",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    "Tính từ giao dịch trong sổ trên máy",
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            for ((section, shortcuts) in shortcutsBySection) {
                item(key = section.name) {
                    Text(
                        section.title,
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
                Text("Phân tích & kế hoạch", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp))
            }
            items(listOf("Dòng tiền ròng tháng này", "Phân tích chi tiêu cùng kỳ", "Khoản chi bất thường",
                "Dự báo cuối tháng", "Khoản chi định kỳ", "Nếu giảm 20% tiền ăn tháng này?", "Lập kế hoạch tháng tới")) { question ->
                Text(question, modifier = Modifier.fillMaxWidth().clickable { onSelect(question) }.padding(vertical = 15.dp))
            }
            if (cloudCallsToday != null) {
                item {
                    HorizontalDivider(modifier = Modifier.padding(top = 12.dp))
                    Text(
                        "Gemini hôm nay · $cloudCallsToday/$dailyCloudLimit lượt",
                        modifier = Modifier.padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text("Còn ${(dailyCloudLimit - cloudCallsToday).coerceAtLeast(0)} lượt trên máy · Gồm cả lượt lỗi",
                        style = MaterialTheme.typography.bodySmall)
                    Text(tokens?.let { "Đã ghi nhận $it token hôm nay" } ?: "Chưa có số liệu token hôm nay",
                        style = MaterialTheme.typography.bodySmall)
                    if (consent != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Dùng Gemini cho câu khó", modifier = Modifier.weight(1f))
                            androidx.compose.material3.Switch(checked = consent, onCheckedChange = setConsent)
                        }
                        if (consent) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Gửi nhãn tác vụ trước trong phiên này", modifier = Modifier.weight(1f))
                                androidx.compose.material3.Switch(checked = shareLabel, onCheckedChange = onShare)
                            }
                            Text("Tùy chọn này chỉ bổ sung nhãn như “chi tiêu” hoặc “lập ngân sách”. Không gửi lại tin nhắn cũ hay số liệu trong sổ.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("Khi bật, câu hỏi khó được gửi đến Gemini để phân loại. Hãy bỏ thông tin riêng tư trước khi gửi.",
                            style = MaterialTheme.typography.bodySmall)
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
        Text(shortcut.question, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

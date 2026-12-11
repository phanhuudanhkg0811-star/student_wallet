package com.example.student_wallet.feature.security.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption

internal enum class WalletSettingsPage(val title: String) {
    OVERVIEW("Cài đặt"),
    CATEGORY_COLORS("Màu danh mục"),
    LOCK("Khóa ứng dụng"),
    BACKUP("Sao lưu & khôi phục"),
    WIDGET("Widget & nhập nhanh"),
    APPEARANCE("Tùy chọn giao diện"),
    EXPORT("Xuất báo cáo"),
}

@Composable
internal fun WalletSettingsMenu(
    darkTheme: Boolean,
    currency: CurrencyOption,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectCurrency: (CurrencyOption) -> Unit,
    onOpenAuditJournal: () -> Unit,
    onOpen: (WalletSettingsPage) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
        WalletSettingsTitle(
            title = WalletSettingsPage.OVERVIEW.title,
            modifier = Modifier.padding(bottom = 3.dp),
        )

        WalletSettingsPanel {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(44.dp).background(colors.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("V", fontWeight = FontWeight.ExtraBold, color = colors.onPrimaryContainer)
                }
                SettingsLabels("Ví cá nhân", "Lưu trên thiết bị", prominent = true)
            }
        }

        WalletSettingsPanel {
            Column {
                SettingsRow(
                    WalletSettingsPage.CATEGORY_COLORS.title,
                    "Chọn từ bốn màu có sẵn",
                    Icons.Outlined.FilterList,
                ) { onOpen(WalletSettingsPage.CATEGORY_COLORS) }
                SettingsDivider()
                SettingsRow(
                    WalletSettingsPage.LOCK.title,
                    "PIN 6 số và sinh trắc học",
                    Icons.Outlined.Shield,
                ) { onOpen(WalletSettingsPage.LOCK) }
                SettingsDivider()
                SettingsRow(
                    "Nhật ký tài chính",
                    "Điểm kỷ luật và hoạt động",
                    Icons.Outlined.CalendarMonth,
                    onClick = onOpenAuditJournal,
                )
                SettingsDivider()
                SettingsRow(
                    WalletSettingsPage.BACKUP.title,
                    "Tệp ví được mã hóa",
                    Icons.Outlined.FileDownload,
                ) { onOpen(WalletSettingsPage.BACKUP) }
                SettingsDivider()
                SettingsRow(
                    WalletSettingsPage.WIDGET.title,
                    "Số dư trên màn hình chính",
                    Icons.Outlined.GridView,
                ) { onOpen(WalletSettingsPage.WIDGET) }
            }
        }

        WalletSettingsPanel {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(value = darkTheme, role = Role.Switch, onValueChange = onToggleDarkTheme)
                    .heightIn(min = 66.dp)
                    .padding(horizontal = 13.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsIcon(Icons.Outlined.DarkMode, size = 40.dp)
                SettingsLabels(
                    "Chế độ tối",
                    "Áp dụng cho toàn ứng dụng",
                    modifier = Modifier.weight(1f),
                    prominent = true,
                )
                WalletSettingsSwitchThumb(checked = darkTheme)
            }
        }

        CurrencyPanel(currency = currency, onSelectCurrency = onSelectCurrency)

        WalletSettingsPanel {
            Box(
                modifier = Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { onOpen(WalletSettingsPage.EXPORT) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.FileDownload, null, modifier = Modifier.size(18.dp))
                    Text(WalletSettingsPage.EXPORT.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }

        WalletSettingsPanel {
            SettingsRow(
                WalletSettingsPage.APPEARANCE.title,
                "Theo máy và màu hệ thống",
                Icons.Outlined.DarkMode,
            ) { onOpen(WalletSettingsPage.APPEARANCE) }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 55.dp)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIcon(icon)
        SettingsLabels(title, subtitle, modifier = Modifier.weight(1f))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsIcon(icon: ImageVector, size: Dp = 35.dp) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.size(size).background(colors.surfaceVariant, WalletSettingsControlShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, modifier = Modifier.size(size * 0.52f), tint = colors.primary)
    }
}

@Composable
private fun SettingsLabels(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = if (prominent) 16.sp else 14.sp,
            lineHeight = if (prominent) 21.sp else 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            fontSize = if (prominent) 12.sp else 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CurrencyPanel(currency: CurrencyOption, onSelectCurrency: (CurrencyOption) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    WalletSettingsPanel {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Đơn vị hiển thị số dư",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            Box(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(WalletSettingsControlShape)
                        .border(1.dp, colors.outlineVariant, WalletSettingsControlShape)
                        .clickable(role = Role.Button, onClickLabel = "Chọn đơn vị hiển thị số dư") {
                            expanded = true
                        }
                        .heightIn(min = 46.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(currency.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Icon(Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    CurrencyOption.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.name) },
                            onClick = {
                                expanded = false
                                onSelectCurrency(option)
                            },
                        )
                    }
                }
            }
            Text(
                text = "Ví dụ: ${MoneyFormatter.format(45_000L, currency)}",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

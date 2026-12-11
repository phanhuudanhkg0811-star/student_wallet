package com.example.student_wallet.feature.security.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.components.WalletLogo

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
    Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
        WalletSettingsTitle(title = WalletSettingsPage.OVERVIEW.title)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(Brush.horizontalGradient(listOf(colors.primaryContainer, colors.surfaceVariant)))
                    .padding(horizontal = 15.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WalletLogo(Modifier.size(42.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Ví cá nhân", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Lưu trên thiết bị", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        SettingsGroup("Giao diện") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(value = darkTheme, role = Role.Switch, onValueChange = onToggleDarkTheme)
                    .heightIn(min = 55.dp)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsIcon(Icons.Outlined.DarkMode)
                SettingsLabels("Chế độ tối", "Áp dụng cho toàn ứng dụng", modifier = Modifier.weight(1f))
                WalletSettingsSwitchThumb(checked = darkTheme)
            }
            SettingsDivider()
            SettingsRow(
                WalletSettingsPage.APPEARANCE.title,
                "Theo máy và màu hệ thống",
                Icons.Outlined.Palette,
            ) { onOpen(WalletSettingsPage.APPEARANCE) }
            SettingsDivider()
            SettingsRow(
                WalletSettingsPage.CATEGORY_COLORS.title,
                "Chọn từ bốn màu có sẵn",
                Icons.Outlined.FilterList,
            ) { onOpen(WalletSettingsPage.CATEGORY_COLORS) }
        }

        SettingsGroup("Tài chính") {
            SettingsRow(
                WalletSettingsPage.EXPORT.title,
                "Tải xuống báo cáo giao dịch",
                Icons.Outlined.FileDownload,
            ) { onOpen(WalletSettingsPage.EXPORT) }
            SettingsDivider()
            CurrencySettingsRow(currency, onSelectCurrency)
            SettingsDivider()
            SettingsRow(
                "Nhật ký tài chính",
                "Điểm kỷ luật và hoạt động",
                Icons.Outlined.CalendarMonth,
                onClick = onOpenAuditJournal,
            )
        }

        SettingsGroup("Bảo mật & tiện ích") {
            SettingsRow(
                WalletSettingsPage.LOCK.title,
                "PIN 6 số và sinh trắc học",
                Icons.Outlined.Shield,
            ) { onOpen(WalletSettingsPage.LOCK) }
            SettingsDivider()
            SettingsRow(
                WalletSettingsPage.BACKUP.title,
                "Tệp ví được mã hóa",
                Icons.Outlined.FolderOpen,
            ) { onOpen(WalletSettingsPage.BACKUP) }
            SettingsDivider()
            SettingsRow(
                WalletSettingsPage.WIDGET.title,
                "Số dư trên màn hình chính",
                Icons.Outlined.GridView,
            ) { onOpen(WalletSettingsPage.WIDGET) }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            modifier = Modifier.padding(start = 3.dp).semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        WalletSettingsPanel { Column(content = content) }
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
    val colors = MaterialTheme.colorScheme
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
            tint = colors.onSurfaceVariant,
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
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CurrencySettingsRow(currency: CurrencyOption, onSelectCurrency: (CurrencyOption) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "Chọn đơn vị hiển thị số dư") { expanded = true }
                .heightIn(min = 55.dp)
                .padding(horizontal = 11.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIcon(Icons.Outlined.Payments)
            SettingsLabels(
                "Đơn vị hiển thị số dư",
                "Ví dụ: ${MoneyFormatter.format(45_000L, currency)}",
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier.background(colors.surfaceVariant, WalletSettingsControlShape)
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(currency.name, color = colors.primary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Icon(Icons.Filled.ExpandMore, null, tint = colors.primary, modifier = Modifier.size(15.dp))
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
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
}

package com.example.student_wallet.feature.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold

@Composable
fun ScannerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCapture: (() -> Unit)? = null,
    onOpenQr: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null,
    onOpenDebt: (() -> Unit)? = null,
) {
    ScannerScaffold(title = "Quét hóa đơn & QR", onBack = onBack, modifier = modifier) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onOpenCapture != null) {
                ScannerEntry(
                    icon = Icons.Filled.DocumentScanner,
                    title = "Chụp hóa đơn",
                    description = "Tự chụp khi ảnh đủ nét, đọc tên cửa hàng, ngày và tổng tiền.",
                    container = MaterialTheme.colorScheme.primaryContainer,
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = onOpenCapture,
                )
            }
            if (onOpenQr != null) {
                ScannerEntry(
                    icon = Icons.Filled.QrCodeScanner,
                    title = "Quét QR thanh toán",
                    description = "Đọc mã VietQR hoặc MoMo rồi ghi lại khoản chi.",
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = onOpenQr,
                )
            }
            if (onOpenLibrary != null) {
                ScannerEntry(
                    icon = Icons.Filled.PhotoLibrary,
                    title = "Thư viện ảnh hóa đơn",
                    description = "Xem, phóng to, xoay và xóa ảnh để giải phóng bộ nhớ.",
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = onOpenLibrary,
                )
            }
            if (onOpenDebt != null) {
                ScannerEntry(
                    icon = Icons.Filled.QrCode2,
                    title = "Nhận tiền trả nợ",
                    description = "Tạo mã VietQR của bạn, đánh dấu đã trả và lưu ảnh biên lai.",
                    container = MaterialTheme.colorScheme.surfaceVariant,
                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onOpenDebt,
                )
            }
        }
    }
}

@Composable
private fun ScannerEntry(
    icon: ImageVector,
    title: String,
    description: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = content)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ScannerScreenPreview() {
    Student_walletTheme {
        ScannerScreen(onBack = {}, onOpenCapture = {}, onOpenQr = {}, onOpenLibrary = {}, onOpenDebt = {})
    }
}

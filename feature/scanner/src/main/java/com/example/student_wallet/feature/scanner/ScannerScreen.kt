package com.example.student_wallet.feature.scanner

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold

@Composable
fun ScannerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    receiptCount: Int? = null,
    onOpenCapture: (() -> Unit)? = null,
    onOpenQr: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null,
    onOpenDebt: (() -> Unit)? = null,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    ScannerScaffold(
        title = stringResource(R.string.scanner_hub_title),
        onBack = onBack,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onOpenCapture != null) {
                CaptureHero(onOpenCapture)
            }
            if (onOpenQr != null) {
                ScannerEntry(
                    icon = Icons.Filled.QrCodeScanner,
                    title = stringResource(R.string.scanner_qr_title),
                    description = stringResource(R.string.scanner_hub_qr_desc),
                    onClick = onOpenQr,
                )
            }
            if (onOpenLibrary != null) {
                ScannerEntry(
                    icon = Icons.Filled.PhotoLibrary,
                    title = stringResource(R.string.scanner_library_title),
                    description = receiptCount?.let {
                        stringResource(R.string.scanner_hub_library_count, it)
                    } ?: stringResource(R.string.scanner_hub_library_desc),
                    onClick = onOpenLibrary,
                )
            }
            if (onOpenDebt != null) {
                ScannerEntry(
                    icon = Icons.Filled.QrCode2,
                    title = stringResource(R.string.scanner_debt_title),
                    description = stringResource(R.string.scanner_hub_debt_desc),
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
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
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

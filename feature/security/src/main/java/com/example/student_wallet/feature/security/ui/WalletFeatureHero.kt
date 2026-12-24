package com.example.student_wallet.feature.security.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.security.R

internal val WalletHeroStart = Color(0xFF103D30)
internal val WalletHeroEnd = Color(0xFF00654C)
internal val WalletHeroMint = Color(0xFFBBF0D2)

@Composable
internal fun WalletPageHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WalletSettingsIconButton(
            Icons.AutoMirrored.Filled.ArrowBack,
            stringResource(R.string.security_back),
            onClick = onBack,
        )
        WalletSettingsTitle(title, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun WalletSettingsIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    OutlinedIconButton(
        onClick = onClick,
        enabled = enabled,
        shape = WalletSettingsControlShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun WalletFeatureHero(
    label: String,
    title: String,
    description: String,
    emphasized: Boolean = false,
    trailing: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val supportingColor = if (emphasized) WalletHeroMint else colors.onSurfaceVariant
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = WalletSettingsPanelShape,
        color = if (emphasized) WalletHeroEnd else colors.surface,
        contentColor = if (emphasized) Color.White else colors.onSurface,
        border = BorderStroke(1.dp, if (emphasized) WalletHeroEnd else colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    label,
                    color = if (emphasized) WalletHeroMint else colors.primary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(description, color = supportingColor, style = MaterialTheme.typography.bodyMedium)
            }
            trailing()
        }
    }
}

@Composable
internal fun WalletHeroIcon(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, WalletSettingsControlShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
    }
}

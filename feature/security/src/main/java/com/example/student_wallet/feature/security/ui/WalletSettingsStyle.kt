package com.example.student_wallet.feature.security.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val WalletSettingsPanelShape = RoundedCornerShape(11.dp)
internal val WalletSettingsControlShape = RoundedCornerShape(6.dp)
internal val WalletSettingsSheetShape = RoundedCornerShape(topStart = 11.dp, topEnd = 11.dp)
internal val WalletSettingsPagePadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
internal val WalletSettingsSpacing = 11.dp

@Composable
internal fun WalletSettingsTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineSmall.copy(
            fontSize = 26.sp,
            lineHeight = 31.sp,
            letterSpacing = (-0.7).sp,
        ),
        fontWeight = FontWeight.Bold,
    )
}

@Composable
internal fun WalletSettingsPanel(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = WalletSettingsPanelShape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        content = content,
    )
}

@Composable
internal fun WalletSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    WalletSettingsPanel(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
internal fun WalletSettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Box(
        modifier = Modifier.size(48.dp).toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
        contentAlignment = Alignment.Center,
    ) {
        WalletSettingsSwitchThumb(checked = checked, modifier = Modifier.alpha(if (enabled) 1f else 0.45f))
    }
}

@Composable
internal fun WalletSettingsSwitchThumb(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val thumbInset by animateDpAsState(if (checked) 17.dp else 3.dp, label = "settingsSwitchThumb")
    val thumbColor = when {
        checked -> colors.onPrimary
        colors.surface.luminance() < 0.5f -> colors.onSurfaceVariant
        else -> colors.surface
    }
    Box(
        modifier = modifier.size(width = 36.dp, height = 21.dp)
            .background(if (checked) colors.primary else colors.outlineVariant, CircleShape)
            .padding(start = thumbInset),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier.size(16.dp)
                .background(thumbColor, CircleShape),
        )
    }
}

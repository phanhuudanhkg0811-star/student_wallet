package com.example.student_wallet.feature.security.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.student_wallet.core.data.locale.AppLocaleManager
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.ui.locale.localizedLanguageName
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.feature.security.R

@Composable
internal fun LanguageSettingsPage(
    selectedLanguage: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val resolvedSystem = remember { AppLanguage.fromLocale(AppLocaleManager.systemLocale()) }

    Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
        WalletFeatureHero(
            label = stringResource(R.string.security_language_hero_label),
            title = stringResource(R.string.security_language_hero_title),
            description = stringResource(R.string.security_language_hero_description),
        ) {
            WalletHeroIcon(Icons.Outlined.Language)
        }

        // System default option
        LanguageOptionCard(
            flag = AppLanguage.SYSTEM.flag,
            primaryTitle = stringResource(com.example.student_wallet.core.R.string.core_lang_system),
            subtitle = stringResource(
                R.string.security_language_system_current,
                resolvedSystem.nativeName,
            ),
            selected = selectedLanguage == AppLanguage.SYSTEM,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelectLanguage(AppLanguage.SYSTEM)
            },
        )

        // All 10 supported languages
        Text(
            text = stringResource(R.string.security_language_list_header, AppLanguage.supportedLanguages.size),
            modifier = Modifier.padding(start = 3.dp, top = 2.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )

        WalletSettingsPanel {
            Column(modifier = Modifier.fillMaxWidth()) {
                AppLanguage.supportedLanguages.forEachIndexed { index, language ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    LanguageRowItem(
                        flag = language.flag,
                        nativeName = language.nativeName,
                        localizedName = localizedLanguageName(language),
                        selected = selectedLanguage == language,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectLanguage(language)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageOptionCard(
    flag: String,
    primaryTitle: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (selected) colors.primaryContainer.copy(alpha = 0.65f) else colors.surface,
        animationSpec = tween(220),
        label = "langSystemContainer",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.outlineVariant,
        animationSpec = tween(220),
        label = "langSystemBorder",
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(WalletSettingsPanelShape)
            .semantics {
                this.selected = selected
                this.role = Role.RadioButton
            }
            .pressScaleClickable(pressedScale = 0.98f, onClick = onClick),
        shape = WalletSettingsPanelShape,
        color = container,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
    ) {
        LanguageRowContent(
            flag = flag,
            title = primaryTitle,
            subtitle = subtitle,
            selected = selected,
        )
    }
}

@Composable
private fun LanguageRowItem(
    flag: String,
    nativeName: String,
    localizedName: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        targetValue = if (selected) colors.primaryContainer.copy(alpha = 0.45f) else colors.surface,
        animationSpec = tween(200),
        label = "langRowBg",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .semantics {
                this.selected = selected
                this.role = Role.RadioButton
            }
            .pressScaleClickable(pressedScale = 0.99f, onClick = onClick),
    ) {
        LanguageRowContent(
            flag = flag,
            title = nativeName,
            subtitle = localizedName,
            selected = selected,
        )
    }
}

@Composable
private fun LanguageRowContent(
    flag: String,
    title: String,
    subtitle: String,
    selected: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(WalletSettingsControlShape)
                .background(if (selected) colors.primary.copy(alpha = 0.14f) else colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = flag, fontSize = 19.sp)
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) colors.primary else colors.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = colors.onSurfaceVariant,
            )
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

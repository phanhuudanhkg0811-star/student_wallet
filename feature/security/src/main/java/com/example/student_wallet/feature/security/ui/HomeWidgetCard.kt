package com.example.student_wallet.feature.security.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.components.WalletOrnaments
import com.example.student_wallet.feature.security.R
import com.example.student_wallet.feature.security.widget.QuickAddWidgetActivity
import com.example.student_wallet.feature.security.widget.WalletWidgetReceiver

private enum class WidgetPreviewSize(val label: String) {
    COMPACT("2 × 2"),
    STRIP("4 × 1"),
    WIDE("4 × 2"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeWidgetCard(
    currency: CurrencyOption,
    onPinWidgetClick: () -> Unit,
    onQuickAddTestClick: () -> Unit,
) {
    var size by rememberSaveable { mutableStateOf(WidgetPreviewSize.COMPACT) }
    Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
        WalletFeatureHero(
            label = stringResource(R.string.security_widget_hero_label),
            title = stringResource(R.string.security_widget_hero_title),
            description = stringResource(R.string.security_widget_hero_desc),
        ) { WalletHeroIcon(Icons.Outlined.Widgets) }
        WalletSettingsCard {
            Text(stringResource(R.string.security_widget_preview_title), style = MaterialTheme.typography.titleMedium)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                WidgetPreviewSize.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = size == option,
                        onClick = { size = option },
                        shape = SegmentedButtonDefaults.itemShape(
                            index,
                            WidgetPreviewSize.entries.size,
                            baseShape = WalletSettingsControlShape,
                        ),
                        label = { Text(option.label) },
                    )
                }
            }
            AnimatedContent(
                targetState = size,
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    (scaleIn(tween(240), initialScale = 0.96f) + fadeIn(tween(240)))
                        .togetherWith(fadeOut(tween(150)))
                },
                label = "widgetPreviewSize",
            ) { previewSize ->
                Surface(
                    modifier = Modifier.fillMaxWidth(if (previewSize == WidgetPreviewSize.COMPACT) 0.76f else 1f),
                    shape = WalletSettingsPanelShape,
                    color = WalletHeroStart,
                    contentColor = Color.White,
                ) {
                    Box {
                        WalletOrnaments(
                            tint = WalletHeroMint.copy(alpha = 0.22f),
                            highlight = WalletHeroMint.copy(alpha = 0.55f),
                            modifier = Modifier.matchParentSize(),
                        )
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (previewSize == WidgetPreviewSize.STRIP) {
                                            stringResource(R.string.security_widget_balance_short)
                                        } else {
                                            "Student Wallet"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = WalletHeroMint,
                                    )
                                    Text(
                                        MoneyFormatter.format(2_450_000L, currency),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                }
                                FilledIconButton(
                                    onClick = onQuickAddTestClick,
                                    shape = WalletSettingsControlShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = WalletHeroMint,
                                        contentColor = WalletHeroStart,
                                    ),
                                ) {
                                    Icon(
                                        Icons.Filled.Add,
                                        contentDescription = stringResource(R.string.security_widget_quick_add_cd),
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                            if (previewSize != WidgetPreviewSize.STRIP) {
                                Text(
                                    stringResource(
                                        R.string.security_widget_spent_today_sample,
                                        MoneyFormatter.format(48_000L, currency),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WalletHeroMint,
                                )
                            }
                            if (previewSize == WidgetPreviewSize.WIDE) {
                                Text(
                                    stringResource(R.string.security_widget_monthly_budget_sample),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.security_widget_tap_plus_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = onPinWidgetClick,
            shape = WalletSettingsControlShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Outlined.Widgets, null, Modifier.size(20.dp))
            Box(Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.security_widget_pin_btn)) }
        }
    }
}

internal fun requestPinWalletWidget(context: Context): Boolean {
    val manager = AppWidgetManager.getInstance(context)
    if (!manager.isRequestPinAppWidgetSupported) return false
    val provider = ComponentName(context, WalletWidgetReceiver::class.java)
    return runCatching { manager.requestPinAppWidget(provider, null, null) }.getOrDefault(false)
}

internal fun launchQuickAddDialog(context: Context) {
    val intent = Intent(context, QuickAddWidgetActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
    context.startActivity(intent)
}
